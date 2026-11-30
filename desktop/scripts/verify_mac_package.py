#!/usr/bin/env python3
"""Mac 배포본 검사. Gloss.app 폴더(어느 OS에서나) 또는 dmg(macOS: hdiutil로 붙임)를 받는다.

    python3 desktop/scripts/verify_mac_package.py --arch arm64 desktop/build/mac-arm64/Gloss.app     # 조립만 한 것(Linux)
    python3 desktop/scripts/verify_mac_package.py --arch arm64 --signed --run desktop/dist/gloss-mac-arm64-v0.1.0.dmg

어디서나: Info.plist(실행 파일·식별자·버전·아이콘), 실행 파일·JRE·Codex의 CPU 종류, Codex 고정 해시(공식 또는 jar의
codex-pins.json), 백엔드 jar 내용, 앱 파일, dmg 체크섬 파일.
macOS에서 더: codesign 검증(--deep --strict), --signed면 Developer ID·hardened runtime·공증 staple·Gatekeeper(spctl),
jar 안 네이티브 서명. --run이면 동봉 java로 백엔드를 띄워 ready(Codex 사용 가능)까지 확인하고 codex --version을 돌린다.
"""
from __future__ import annotations

import argparse
import contextlib
import hashlib
import json
import os
import platform
import plistlib
import subprocess
import tempfile
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
import sys  # noqa: E402
sys.path.insert(0, str(HERE))
from package_mac import ARCHS, BUNDLE_ID, PINS_RESOURCE, jar_natives, macho_cpus  # noqa: E402
from verify_package import check_jar  # noqa: E402

# DesktopRuntime.PINNED와 같은 값(공식 tar.gz에서 꺼낸 그대로, OpenAI Developer ID 서명 포함).
CODEX = {
    "arm64": {"codex": "9248cfeebec9b4cc3034d5114caab10fbf426cbfa79dba410c5fa1b72762abd6",
              "codex-code-mode-host": "7007fd77fcc428d80542dc272013a187691f5aab3014b0c7a4f11fad3b47c40e"},
    "x64": {"codex": "7803e86b50e10c2c7d992c11aa6640e854ac57746274944a801528cbbfcf23dc",
            "codex-code-mode-host": "1711f3ed1f02f4d92782e8686d47d8f7f1692239e0f6a645f1bc07a1580f81a4"},
}
MAC = platform.system() == "Darwin"


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as s:
        for chunk in iter(lambda: s.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def head(path: Path) -> bytes:
    with path.open("rb") as s:
        return s.read(4096)


@contextlib.contextmanager
def mounted(dmg: Path):
    """dmg를 읽기 전용으로 붙이고 안의 Gloss.app을 돌려준다(macOS)."""
    with tempfile.TemporaryDirectory(prefix="gloss-verify-") as mount:
        subprocess.run(["hdiutil", "attach", "-readonly", "-nobrowse", "-noautoopen", "-mountpoint", mount, str(dmg)], check=True, stdout=subprocess.DEVNULL)
        try:
            assert (Path(mount) / "Applications").is_symlink(), "dmg에 Applications 바로가기가 없어요"
            yield Path(mount) / "Gloss.app"
        finally:
            subprocess.run(["hdiutil", "detach", mount, "-force"], check=False, stdout=subprocess.DEVNULL)


def codesign_info(path: Path) -> str:
    return subprocess.run(["codesign", "-dvvv", "--entitlements", ":-", str(path)], capture_output=True, text=True, check=True).stderr


def check_signature(path: Path, signed: bool, team: str | None = None) -> None:
    subprocess.run(["codesign", "--verify", "--strict", "--verbose=2", str(path)], check=True)
    if signed:
        info = codesign_info(path)
        assert "Authority=Developer ID Application" in info, f"Developer ID 서명이 아니에요: {path}"
        assert "Timestamp=" in info, f"보안 타임스탬프가 없어요: {path}"
        assert "runtime" in info.split("flags=", 1)[1].split("\n", 1)[0], f"hardened runtime이 아니에요: {path}"
        if team:
            assert f"TeamIdentifier={team}" in info, f"팀이 달라요({team}): {path}"


def run_backend(app: Path, arch: str) -> None:
    """동봉 java로 백엔드를 띄워 ready → app.state 응답을 받는다(SQLite·JNA 네이티브 로드, Codex 해시 확인 포함)."""
    resources = app / "Contents/Resources"
    java = resources / "jre/Contents/Home/bin/java"
    prefix = ["arch", "-x86_64"] if arch == "x64" and platform.machine() == "arm64" else []
    with tempfile.TemporaryDirectory(prefix="gloss-verify-data-") as data:
        cmd = prefix + [str(java), "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", f"-Dgloss.home={resources}", f"-Dgloss.data={data}",
                        "-cp", str(resources / "lib") + "/*", "io.github.manig235.gloss.desktop.BridgeMainKt"]
        result = subprocess.run(cmd, input='{"id":1,"action":"app.state"}\n', capture_output=True, text=True, timeout=120, cwd=resources)
        lines = [json.loads(line) for line in result.stdout.splitlines() if line.startswith("{")]
        ready = next((m for m in lines if m.get("type") == "ready"), None)
        reply = next((m for m in lines if m.get("type") == "reply" and m.get("id") == 1), None)
        assert ready, "백엔드가 ready를 보내지 않았어요:\n" + result.stdout + result.stderr[-4000:]
        assert reply and reply.get("ok"), "app.state 응답이 없어요:\n" + result.stdout
        state = reply["result"]
        assert state["platform"] == f"mac-{arch}", state["platform"]
        assert state["codex"]["available"], "Codex를 쓸 수 없다고 해요(해시·실행 권한 확인): " + json.dumps(state["codex"], ensure_ascii=False)
    version = subprocess.run(prefix + [str(resources / f"runtime/mac-{arch}/codex"), "--version"], capture_output=True, text=True, timeout=60, check=True)
    print("백엔드 실행 확인 · " + version.stdout.strip(), flush=True)


def verify_app(app: Path, arch: str, signed: bool, run: bool, team: str | None) -> str:
    cpu = ARCHS[arch][3]
    contents = app / "Contents"
    resources = contents / "Resources"
    info = plistlib.loads((contents / "Info.plist").read_bytes())
    shell = json.loads((resources / "app/package.json").read_text())
    ver = shell["version"]
    assert info["CFBundleExecutable"] == "Gloss" and (contents / "MacOS/Gloss").is_file()
    assert info["CFBundleIdentifier"] == BUNDLE_ID, info["CFBundleIdentifier"]
    assert info["CFBundleShortVersionString"] == ver and info["CFBundleVersion"] == ver, "번들 버전이 앱 버전과 달라요"
    assert head(resources / info["CFBundleIconFile"])[:4] == b"icns", "아이콘이 icns가 아니에요"
    assert not (resources / "default_app.asar").exists(), "Electron 기본 앱이 남아 있어요"
    assert cpu in macho_cpus(head(contents / "MacOS/Gloss")), f"Gloss 실행 파일이 {arch}가 아니에요"
    java = resources / "jre/Contents/Home/bin/java"
    assert java.is_file() and os.access(java, os.X_OK), "JRE java가 없거나 실행 권한이 없어요"
    assert cpu in macho_cpus(head(java)), f"JRE가 {arch}가 아니에요"
    for required in ("app/electron/main.cjs", "app/electron/preload.cjs", "app/electron/backend.cjs", "app/dist/index.html",
                     "BUILD.json", "LICENSE.txt", "licenses/README.txt"):
        assert (resources / required).is_file(), "없어요: " + required

    jar = check_jar((resources / f"lib/gloss-desktop-{ver}.jar").read_bytes())
    extra = json.loads(jar.read(PINS_RESOURCE)).get(f"mac-{arch}", {}) if PINS_RESOURCE in jar.namelist() else {}
    runtime = resources / f"runtime/mac-{arch}"
    for name, official in CODEX[arch].items():
        binary = runtime / name
        assert os.access(binary, os.X_OK), "Codex 실행 권한이 없어요: " + name
        assert cpu in macho_cpus(head(binary)), f"Codex가 {arch}가 아니에요: {name}"
        assert sha256(binary) in {official, extra.get(name)}, "Codex 해시가 공식 값·다시 서명한 값과 달라요: " + name
    natives = jar_natives(resources / "lib")
    assert natives, "jar 안 Mac 네이티브(JNA·sqlite)를 못 찾았어요"

    if MAC:
        subprocess.run(["codesign", "--verify", "--deep", "--strict", "--verbose=2", str(app)], check=True)
        if signed:
            check_signature(app, True, team)
            check_signature(java, True, team)
            for name in CODEX[arch]:
                check_signature(runtime / name, True)  # OpenAI 서명이거나(기본) 우리 서명(--resign-codex)
            with tempfile.TemporaryDirectory(prefix="gloss-native-") as temp:
                for path, names in natives.items():
                    with zipfile.ZipFile(path) as z:
                        for i, name in enumerate(names):
                            native = Path(temp) / f"{path.stem}-{i}"
                            native.write_bytes(z.read(name))
                            check_signature(native, True, team)
            subprocess.run(["xcrun", "stapler", "validate", str(app)], check=True)
            subprocess.run(["spctl", "--assess", "--type", "execute", "--verbose=2", str(app)], check=True)
        if run:
            run_backend(app, arch)
    elif signed or run:
        raise SystemExit("--signed·--run 검사는 macOS에서만 돼요")
    return ver


def verify(path: Path, arch: str, signed: bool, run: bool, team: str | None) -> None:
    if path.suffix == ".dmg":
        digest = path.with_name(path.name + ".sha256").read_text().split()[0]
        assert sha256(path) == digest, "dmg 체크섬이 달라요"
        if not MAC:
            raise SystemExit("dmg 안 검사는 macOS에서만 돼요(체크섬은 맞음)")
        with mounted(path) as app:
            ver = verify_app(app, arch, signed, run, team)
        assert path.name == f"gloss-mac-{arch}-v{ver}.dmg", "dmg 이름이 updates.cjs 규칙과 달라요"
        if signed:
            subprocess.run(["codesign", "--verify", "--verbose=2", str(path)], check=True)
            subprocess.run(["xcrun", "stapler", "validate", str(path)], check=True)
            subprocess.run(["spctl", "--assess", "--type", "open", "--context", "context:primary-signature", "--verbose=2", str(path)], check=True)
    else:
        ver = verify_app(path, arch, signed, run, team)
    print(f"PASS: {path.name} · Gloss {ver} · mac-{arch}" + (" · 서명·공증" if signed else "") + (" · 실행" if run else ""))


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("path", type=Path, help="Gloss.app 폴더 또는 .dmg")
    p.add_argument("--arch", choices=sorted(ARCHS), required=True)
    p.add_argument("--signed", action="store_true", help="Developer ID 서명·공증까지 확인(macOS)")
    p.add_argument("--team", help="기대하는 팀 ID(APPLE_TEAM_ID)")
    p.add_argument("--run", action="store_true", help="동봉 java로 백엔드를 띄워 본다(macOS)")
    a = p.parse_args()
    verify(a.path.resolve(), a.arch, a.signed, a.run, a.team)
