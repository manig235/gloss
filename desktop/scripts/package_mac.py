#!/usr/bin/env python3
"""Gloss PC(Mac) 앱 번들과 dmg를 만든다. arm64·x64를 따로 만든다(updates.cjs의 gloss-mac-<arch>-v<버전>.dmg).

먼저(package_windows.py와 같다):
    ./gradlew -p desktop test stageLib
    npm --prefix desktop/ui ci && npm --prefix desktop/ui run build
그다음:
    python3 desktop/scripts/package_mac.py --arch arm64        # Mac: 서명·(공증)·dmg까지
    python3 desktop/scripts/package_mac.py --arch x64
    python3 desktop/scripts/package_mac.py --arch arm64 --stage-only   # Linux 등: Gloss.app 조립만(서명·dmg 없음)
    python3 desktop/scripts/verify_mac_package.py --arch arm64 desktop/dist/gloss-mac-arm64-v<버전>.dmg

번들 안(Contents/Resources = Electron의 process.resourcesPath = backend.cjs의 앱 폴더):
    app/{electron,dist,package.json}  lib/*.jar  jre/Contents/Home(Temurin 17)  runtime/mac-<arch>/codex*  gloss.icns
내려받는 것(Electron·JRE·Codex)은 모두 SHA-256을 고정해 확인한다. 업로드·배포는 하지 않는다(GitHub Actions가 한다).

서명(macOS에서만, 환경 변수):
    MAC_SIGN_IDENTITY   "Developer ID Application: 이름 (팀ID)" 또는 그 SHA-1. 없으면 ad-hoc 서명(-)만 → 공증 안 함,
                        받은 사람은 Gatekeeper 우회가 필요(desktop/README.md).
    MAC_KEYCHAIN        (선택) 인증서를 넣은 키체인 경로(CI의 임시 키체인).
  공증(MAC_SIGN_IDENTITY가 있을 때, 둘 중 하나):
    APPLE_API_KEY_PATH + APPLE_API_KEY_ID + APPLE_API_ISSUER   App Store Connect API 키(.p8)
    APPLE_ID + APPLE_TEAM_ID + APPLE_APP_PASSWORD              Apple ID + 앱 암호
  --no-notarize로 공증만 건너뛸 수 있다(서명 확인용).

서명 순서(안쪽부터, --deep 쓰지 않음): jar 안 Mac 네이티브(JNA·sqlite) → JRE 실행 파일·dylib → Electron 프레임워크 안 파일 →
프레임워크 → Helper 앱 → Gloss.app. 모두 hardened runtime + 보안 타임스탬프. 권한은 scripts/mac/*.entitlements.
Codex는 OpenAI가 이미 Developer ID·hardened runtime·타임스탬프로 서명해 두어 그대로 둔다(→ DesktopRuntime.PINNED 그대로 통과).
--resign-codex면 공식 해시 확인 뒤 우리 인증서로 다시 서명하고, 새 해시를 jar 자원(codex-pins.json)에 넣는다.
"""
from __future__ import annotations

import argparse
import json
import os
import plistlib
import platform
import shutil
import stat
import subprocess
import sys
import tarfile
import tempfile
import time
import zipfile
from pathlib import Path, PurePosixPath

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import fetch_codex  # noqa: E402
from package_windows import ELECTRON_VERSION, ROOT, fetch, sha256, version, write_notices  # noqa: E402

BUNDLE_ID = "io.github.manig235.gloss"
ARCHS = {
    # arch → (Electron zip SHA-256, Temurin 이름, Temurin SHA-256, Mach-O CPU 종류)
    "arm64": ("00d345b061064de7e6e2c02bec7ffa1adb7ef488fe4b673bd8ad3e059a182245",
              "OpenJDK17U-jre_aarch64_mac_hotspot_17.0.21.1_2.tar.gz",
              "398046289ca1acef2d3800d74c55a31f08b2fee32a17ee7c1c4e4ad7489f8311", 0x0100000C),
    "x64": ("9ce4b0e25ce95e743b2d8f04ebfbfd76027060ff8b47829de22334fbdbdd4cc4",
            "OpenJDK17U-jre_x64_mac_hotspot_17.0.21.1_2.tar.gz",
            "5b92ba9954ca63470e896cb50acd17c94dc95d03208803617d04dc53ea2c845b", 0x01000007),
}
JRE_BASE = "https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/"
MIN_MACOS = "12.0"  # Electron 45가 지원하는 가장 낮은 macOS
ENTITLEMENTS = HERE / "mac"
PINS_RESOURCE = "io/github/manig235/gloss/desktop/codex-pins.json"  # DesktopRuntime.EXTRA_PINS


# ---------- Mach-O 찾기 ----------

def macho_kind(data: bytes) -> str | None:
    """앞 8바이트로 Mach-O인지 본다. 'thin'·'fat' 또는 None. (cafebabe는 Java 클래스와 같아서 fat 개수로 구분)"""
    if len(data) < 8:
        return None
    if data[:4] in (b"\xcf\xfa\xed\xfe", b"\xce\xfa\xed\xfe", b"\xfe\xed\xfa\xcf", b"\xfe\xed\xfa\xce"):
        return "thin"
    if data[:4] in (b"\xca\xfe\xba\xbe", b"\xca\xfe\xba\xbf") and 0 < int.from_bytes(data[4:8], "big") < 20:
        return "fat"
    return None


def is_macho(path: Path) -> bool:
    if path.is_symlink() or not path.is_file():
        return False
    with path.open("rb") as stream:
        return macho_kind(stream.read(8)) is not None


def macho_cpus(data: bytes) -> set[int]:
    """Mach-O의 CPU 종류들(fat이면 전부)."""
    kind = macho_kind(data)
    if kind == "thin":
        order = "little" if data[:4] in (b"\xcf\xfa\xed\xfe", b"\xce\xfa\xed\xfe") else "big"
        return {int.from_bytes(data[4:8], order)}
    if kind == "fat":
        wide = data[:4] == b"\xca\xfe\xba\xbf"
        count, step = int.from_bytes(data[4:8], "big"), (32 if wide else 20)
        return {int.from_bytes(data[8 + i * step: 12 + i * step], "big") for i in range(count)}
    return set()


# ---------- 압축 풀기(심볼릭 링크·실행 권한 유지, 밖으로 나가는 경로 거부) ----------

def _inside(root: Path, target: Path) -> bool:
    try:
        target.resolve().relative_to(root.resolve())
        return True
    except ValueError:
        return False


def extract_zip_with_links(archive: Path, destination: Path) -> None:
    """Electron Mac zip: 프레임워크의 Versions/Current 같은 심볼릭 링크와 실행 권한을 그대로 살린다."""
    destination.mkdir(parents=True, exist_ok=True)
    links: list[tuple[Path, str]] = []
    with zipfile.ZipFile(archive) as source:
        for entry in source.infolist():
            path = PurePosixPath(entry.filename)
            if path.is_absolute() or ".." in path.parts or "\\" in entry.filename:
                raise SystemExit("안전하지 않은 ZIP 항목: " + entry.filename)
            output = destination.joinpath(*path.parts)
            mode = entry.external_attr >> 16
            if entry.is_dir():
                output.mkdir(parents=True, exist_ok=True)
            elif stat.S_ISLNK(mode):
                links.append((output, source.read(entry).decode("utf-8")))
            else:
                output.parent.mkdir(parents=True, exist_ok=True)
                with source.open(entry) as stream, output.open("wb") as writer:
                    shutil.copyfileobj(stream, writer)
                output.chmod(0o755 if mode & 0o111 else 0o644)
    for output, target in links:
        if target.startswith("/") or not _inside(destination, output.parent / target):
            raise SystemExit(f"번들 밖을 가리키는 링크: {output} -> {target}")
        output.parent.mkdir(parents=True, exist_ok=True)
        output.symlink_to(target)


def extract_jre(archive: Path, destination: Path) -> None:
    """Temurin tar.gz의 맨 위 폴더(jdk-…-jre)를 떼고 destination(= jre)에 Contents/…를 푼다."""
    destination.mkdir(parents=True, exist_ok=True)
    with tarfile.open(archive, "r:gz") as source:
        members = []
        for member in source.getmembers():
            parts = PurePosixPath(member.name).parts
            if len(parts) < 2:
                continue
            member.name = str(PurePosixPath(*parts[1:]))
            if member.islnk():  # 하드 링크 대상도 압축 안 경로라 맨 위 폴더를 뗀다(심볼릭 링크는 상대 경로라 그대로)
                member.linkname = str(PurePosixPath(*PurePosixPath(member.linkname).parts[1:]))
            members.append(member)
        # data 필터: 절대 경로·밖을 가리키는 링크·장치 파일을 거부하고 실행 권한은 남긴다.
        source.extractall(destination, members=members, filter="data")


# ---------- 조립 ----------

def edit_plist(path: Path, changes: dict) -> None:
    with path.open("rb") as stream:
        data = plistlib.load(stream)
    data.update(changes)
    with path.open("wb") as stream:
        plistlib.dump(data, stream)


def assemble(arch: str, cache: Path, work: Path) -> tuple[Path, str]:
    ver = version()
    electron_hash, jre_name, jre_hash, cpu = ARCHS[arch]
    libs = ROOT / "build/stage/lib"
    dist_ui = ROOT / "ui/dist"
    if not (libs / f"gloss-desktop-{ver}.jar").is_file():
        raise SystemExit("먼저 ./gradlew -p desktop stageLib 를 실행해 주세요")
    if not (dist_ui / "index.html").is_file() or not (dist_ui / "gloss.icns").is_file():
        raise SystemExit("먼저 npm --prefix desktop/ui run build 를 실행해 주세요(dist/gloss.icns 필요)")
    if work.exists():
        shutil.rmtree(work)
    work.mkdir(parents=True)

    url = f"https://github.com/electron/electron/releases/download/v{ELECTRON_VERSION}/electron-v{ELECTRON_VERSION}-darwin-{arch}.zip"
    extract_zip_with_links(fetch(url, electron_hash, cache), work)
    (work / "Electron.app").rename(work / "Gloss.app")
    app = work / "Gloss.app"
    contents = app / "Contents"
    resources = contents / "Resources"
    (contents / "MacOS/Electron").rename(contents / "MacOS/Gloss")
    (resources / "default_app.asar").unlink(missing_ok=True)
    (resources / "electron.icns").unlink(missing_ok=True)
    shutil.copyfile(dist_ui / "gloss.icns", resources / "gloss.icns")
    edit_plist(contents / "Info.plist", {
        "CFBundleExecutable": "Gloss", "CFBundleName": "Gloss", "CFBundleDisplayName": "Gloss",
        "CFBundleIdentifier": BUNDLE_ID, "CFBundleIconFile": "gloss.icns",
        "CFBundleShortVersionString": ver, "CFBundleVersion": ver,
        "LSMinimumSystemVersion": MIN_MACOS, "LSApplicationCategoryType": "public.app-category.education",
        "NSHumanReadableCopyright": "Gloss",
        # gloss:// 링크(브라우저 확장 "Gloss로 분석"·"Gloss로 열기"). 앱은 open-url로 받아 확인 창을 띄운다.
        "CFBundleURLTypes": [{"CFBundleURLName": f"{BUNDLE_ID}.link", "CFBundleURLSchemes": ["gloss"]}],
    })
    # Helper 앱(Electron Helper*.app)은 이름을 그대로 둔다: Electron이 "Electron Helper"로 찾는다(이름을 바꾸면 실행 파일·plist를 모두 맞춰야 함).
    for helper in (contents / "Frameworks").glob("Electron Helper*.app"):
        suffix = helper.name.removeprefix("Electron Helper").removesuffix(".app").strip(" ()").lower()
        edit_plist(helper / "Contents/Info.plist", {"CFBundleIdentifier": f"{BUNDLE_ID}.helper" + (f".{suffix}" if suffix else "")})

    shell = resources / "app"
    shutil.copytree(ROOT / "ui/electron", shell / "electron")
    shutil.copytree(dist_ui, shell / "dist")
    (shell / "package.json").write_text(json.dumps({"name": "gloss", "productName": "Gloss", "version": ver, "main": "electron/main.cjs"}, ensure_ascii=False), encoding="utf-8")
    shutil.copytree(libs, resources / "lib")
    runtime = fetch_codex.install(f"mac-{arch}", cache, resources / "runtime")
    jre = resources / "jre"
    extract_jre(fetch(JRE_BASE + jre_name, jre_hash, cache), jre)
    java = jre / "Contents/Home/bin/java"
    assert java.is_file(), "JRE에 java가 없어요"
    assert cpu in macho_cpus(java.read_bytes()[:4096]), f"JRE가 {arch}가 아니에요"
    # Temurin 번들의 옛 서명 봉인: 안쪽 파일을 다시 서명하면 맞지 않게 되므로 지운다(jre는 Resources 안 일반 폴더로 둔다).
    shutil.rmtree(jre / "Contents/_CodeSignature", ignore_errors=True)
    assert cpu in macho_cpus((contents / "MacOS/Gloss").read_bytes()[:4096]), f"Electron이 {arch}가 아니에요"
    for binary in ("codex", "codex-code-mode-host"):
        assert cpu in macho_cpus((runtime / binary).read_bytes()[:4096]), f"Codex가 {arch}가 아니에요"

    write_notices(resources, jre_legal="Contents/Resources/jre/Contents/Home/legal", fonts="Contents/Resources/app/dist/fonts/OFL.txt")
    for notice in ("LICENSE", "LICENSES.chromium.html"):  # Electron zip에서 앱 번들 밖에 있던 라이선스
        if (work / notice).is_file():
            shutil.copyfile(work / notice, resources / "licenses" / ("electron-LICENSE.txt" if notice == "LICENSE" else notice))
    (resources / "BUILD.json").write_text(json.dumps({
        "gloss": ver, "arch": arch, "electron": ELECTRON_VERSION, "jre": "Temurin 17.0.21.1+2", "codex": fetch_codex.VERSION,
        "montage": "@montage-ui/core 4.4.0", "codexBinaries": json.loads((runtime / "receipt.json").read_text())["binaries"],
    }, indent=2) + "\n", encoding="utf-8")
    return app, ver


def jar_natives(lib: Path) -> dict[Path, list[str]]:
    """jar 안의 Mac 네이티브(JNA jnidispatch, sqlite-jdbc). 공증은 jar 안까지 열어 서명을 확인한다."""
    found: dict[Path, list[str]] = {}
    for jar in sorted(lib.glob("*.jar")):
        with zipfile.ZipFile(jar) as z:
            names = [e.filename for e in z.infolist()
                     if not e.is_dir() and not e.filename.endswith(".class") and macho_kind(z.open(e).read(8))]
        if names:
            found[jar] = names
    return found


def rewrite_jar(jar: Path, replace: dict[str, bytes]) -> None:
    """jar 항목을 바꾸거나 더한다(순서·압축 방식 유지, 새 항목은 끝에)."""
    temp = jar.with_name(jar.name + ".tmp")
    with zipfile.ZipFile(jar) as source, zipfile.ZipFile(temp, "w") as out:
        for entry in source.infolist():
            data = replace.get(entry.filename)
            out.writestr(entry, source.read(entry) if data is None else data, compress_type=entry.compress_type)
        existing = set(source.namelist())
        for name, data in replace.items():
            if name not in existing:
                out.writestr(name, data, compress_type=zipfile.ZIP_DEFLATED)
    temp.replace(jar)


# ---------- 서명·공증(macOS) ----------

class Signer:
    def __init__(self, identity: str | None, keychain: str | None):
        self.identity = identity or "-"
        self.adhoc = self.identity == "-"
        self.keychain = keychain

    def sign(self, path: Path, entitlements: str | None = None, identifier: str | None = None, code: bool = True) -> None:
        cmd = ["codesign", "--force", "--sign", self.identity]
        if not self.adhoc:
            # 공증 조건: hardened runtime + 보안 타임스탬프. ad-hoc은 둘 다 빼서(라이브러리 검증 문제 없이) 이 Mac에서만 돌게.
            cmd += ["--timestamp"] + (["--options", "runtime"] if code else [])
            if entitlements:
                cmd += ["--entitlements", str(ENTITLEMENTS / entitlements)]
        if identifier:
            cmd += ["--identifier", identifier]
        if self.keychain:
            cmd += ["--keychain", self.keychain]
        run(cmd + [str(path)])


DRY_RUN = False  # --plan: 명령을 찍기만 한다(Linux에서 서명 순서·대상 확인용)


def run(cmd: list[str], **kwargs) -> subprocess.CompletedProcess | None:
    shown = cmd if "--password" not in cmd else cmd[:cmd.index("--password") + 1] + ["***"]
    print(("(계획) " if DRY_RUN else "") + "$ " + " ".join(f'"{c}"' if " " in c else c for c in shown), flush=True)
    return None if DRY_RUN else subprocess.run(cmd, check=True, **kwargs)


def sign_jar_natives(app: Path, signer: Signer) -> None:
    for jar, names in jar_natives(app / "Contents/Resources/lib").items():
        with tempfile.TemporaryDirectory(prefix="gloss-jar-") as temp, zipfile.ZipFile(jar) as z:
            replaced = {}
            for i, name in enumerate(names):
                native = Path(temp) / f"{i}-{PurePosixPath(name).name}"
                native.write_bytes(z.read(name))
                signer.sign(native)
                replaced[name] = native.read_bytes()
        rewrite_jar(jar, replaced)
        print(f"서명: {jar.name} 안 {len(names)}개", flush=True)


def sign_app(app: Path, arch: str, signer: Signer, resign_codex: bool) -> None:
    contents = app / "Contents"
    resources = contents / "Resources"
    runtime = resources / f"runtime/mac-{arch}"
    sign_jar_natives(app, signer)

    # JRE: 실행 파일(bin/*, lib/jspawnhelper)은 JVM 권한, dylib은 권한 없이. 식별자는 우리 것으로(키체인 접근 목록이 서명 요건을 본다).
    for path in sorted(p for p in (resources / "jre").rglob("*") if is_macho(p)):
        executable = os.access(path, os.X_OK) and not path.name.endswith((".dylib", ".jnilib"))
        if executable:
            signer.sign(path, "jvm.entitlements", identifier=f"{BUNDLE_ID}.jre.{path.name}")
        else:
            signer.sign(path)

    # Codex: 기본은 OpenAI 서명 그대로. 다시 서명하면 새 해시를 jar 자원으로(DesktopRuntime이 공식 해시와 함께 받는다).
    if resign_codex:
        receipt = json.loads((runtime / "receipt.json").read_text())
        pins = {}
        for name in ("codex", "codex-code-mode-host"):
            if sha256(runtime / name) != receipt["binaries"][name]:
                raise SystemExit(f"서명 전 Codex 해시가 달라요: {name}")
            signer.sign(runtime / name, "codex.entitlements", identifier=f"{BUNDLE_ID}.{name}")
            pins[name] = sha256(runtime / name)
        jar = next((resources / "lib").glob("gloss-desktop-*.jar"))
        rewrite_jar(jar, {PINS_RESOURCE: json.dumps({f"mac-{arch}": pins}, indent=2).encode()})
        print(f"Codex 다시 서명, 해시를 {jar.name}:{PINS_RESOURCE}에 넣음", flush=True)

    # Electron: 프레임워크·Helper 안의 낱개 Mach-O(번들 본체 실행 파일 제외) → 프레임워크 → Helper 앱. 깊은 것부터.
    frameworks = contents / "Frameworks"
    bundles = sorted([p for p in frameworks.rglob("*") if p.is_dir() and not p.is_symlink() and p.suffix in (".framework", ".app")],
                     key=lambda p: -len(p.parts))
    mains = set()
    for bundle in bundles:
        if bundle.suffix == ".app":
            info = plistlib.loads((bundle / "Contents/Info.plist").read_bytes())
            mains.add((bundle / "Contents/MacOS" / info.get("CFBundleExecutable", bundle.stem)).resolve())  # Helper plist엔 없음 → 번들 이름
        else:
            mains.add((bundle / bundle.stem).resolve())
    loose = sorted((p for p in frameworks.rglob("*") if is_macho(p) and p.resolve() not in mains), key=lambda p: -len(p.parts))
    for path in loose:  # dylib·chrome_crashpad_handler·ShipIt: 따로 권한이 필요 없다
        signer.sign(path)
    for bundle in bundles:
        signer.sign(bundle, "electron.entitlements" if bundle.suffix == ".app" else None)
    signer.sign(app, "electron.entitlements")
    run(["codesign", "--verify", "--deep", "--strict", "--verbose=2", str(app)])
    for name in ("codex", "codex-code-mode-host"):
        run(["codesign", "--verify", "--strict", "--verbose=2", str(runtime / name)])


def notary_auth() -> list[str] | None:
    env = os.environ
    if env.get("APPLE_API_KEY_PATH") and env.get("APPLE_API_KEY_ID") and env.get("APPLE_API_ISSUER"):
        return ["--key", env["APPLE_API_KEY_PATH"], "--key-id", env["APPLE_API_KEY_ID"], "--issuer", env["APPLE_API_ISSUER"]]
    if env.get("APPLE_ID") and env.get("APPLE_TEAM_ID") and env.get("APPLE_APP_PASSWORD"):
        return ["--apple-id", env["APPLE_ID"], "--team-id", env["APPLE_TEAM_ID"], "--password", env["APPLE_APP_PASSWORD"]]
    return None


def notarize(path: Path, auth: list[str]) -> None:
    """notarytool로 제출하고 기다린다. 실패하면 Apple 로그를 찍고 멈춘다."""
    result = subprocess.run(["xcrun", "notarytool", "submit", str(path), "--wait", "--timeout", "45m", "--output-format", "json", *auth],
                            capture_output=True, text=True)
    print(result.stderr, end="", flush=True)
    try:
        info = json.loads(result.stdout)
    except json.JSONDecodeError:
        raise SystemExit("공증 응답을 읽지 못했어요:\n" + result.stdout)
    print(f"공증: {path.name} → {info.get('status')} ({info.get('id')})", flush=True)
    if info.get("status") != "Accepted":
        if info.get("id"):
            subprocess.run(["xcrun", "notarytool", "log", info["id"], *auth])
        raise SystemExit("공증에 실패했어요: " + path.name)


def staple(path: Path) -> None:
    for attempt in range(5):  # 공증 직후엔 티켓이 아직 안 퍼졌을 수 있다
        if subprocess.run(["xcrun", "stapler", "staple", str(path)]).returncode == 0:
            run(["xcrun", "stapler", "validate", str(path)])
            return
        time.sleep(20 * (attempt + 1))
    raise SystemExit("staple에 실패했어요: " + path.name)


def make_dmg(app: Path, output: Path) -> None:
    with tempfile.TemporaryDirectory(prefix="gloss-dmg-") as temp:
        staging = Path(temp) / "Gloss"
        staging.mkdir()
        run(["ditto", str(app), str(staging / "Gloss.app")])
        (staging / "Applications").symlink_to("/Applications")
        output.unlink(missing_ok=True)
        for attempt in range(4):  # hdiutil은 CI에서 가끔 "Resource busy"로 실패한다
            if subprocess.run(["hdiutil", "create", "-volname", "Gloss", "-srcfolder", str(staging), "-fs", "HFS+",
                               "-format", "UDZO", "-ov", str(output)]).returncode == 0:
                return
            time.sleep(10)
    raise SystemExit("dmg를 만들지 못했어요")


def package(arch: str, cache: Path, stage_only: bool, notarize_wanted: bool, resign_codex: bool, plan: bool = False) -> Path:
    global DRY_RUN
    work = ROOT / f"build/mac-{arch}"
    app, ver = assemble(arch, cache, work)
    natives = jar_natives(app / "Contents/Resources/lib")
    print("jar 안 Mac 네이티브: " + ", ".join(f"{j.name}({len(n)})" for j, n in natives.items()), flush=True)
    if plan:
        DRY_RUN = True
        sign_app(app, arch, Signer("Developer ID Application: PLAN (TEAMID0000)", None), resign_codex)
        print(f"서명 계획만 찍음(조립한 앱: {app})", flush=True)
        return app
    if stage_only:
        print(f"조립만 함(서명·dmg 없음): {app}", flush=True)
        return app
    if platform.system() != "Darwin":
        raise SystemExit("서명·dmg는 macOS에서만 돼요. 조립만 하려면 --stage-only")

    identity = os.environ.get("MAC_SIGN_IDENTITY") or None
    signer = Signer(identity, os.environ.get("MAC_KEYCHAIN") or None)
    if signer.adhoc and resign_codex:
        raise SystemExit("--resign-codex는 Developer ID 서명과 함께만 써요")
    auth = notary_auth() if notarize_wanted and not signer.adhoc else None
    if notarize_wanted and not signer.adhoc and auth is None:
        raise SystemExit("공증 정보가 없어요(APPLE_API_KEY_* 또는 APPLE_ID·APPLE_TEAM_ID·APPLE_APP_PASSWORD). 서명만 하려면 --no-notarize")
    print("서명: " + ("ad-hoc(공증 없음, Gatekeeper 우회 필요)" if signer.adhoc else "Developer ID"), flush=True)
    sign_app(app, arch, signer, resign_codex)

    if auth:
        # 앱을 먼저 공증·staple(dmg 밖으로 복사한 앱도 오프라인에서 통과), 그다음 dmg를 서명·공증·staple.
        with tempfile.TemporaryDirectory(prefix="gloss-notary-") as temp:
            archive = Path(temp) / "Gloss.zip"
            run(["ditto", "-c", "-k", "--keepParent", str(app), str(archive)])
            notarize(archive, auth)
        staple(app)

    out_dir = ROOT / "dist"
    out_dir.mkdir(exist_ok=True)
    output = out_dir / f"gloss-mac-{arch}-v{ver}.dmg"
    make_dmg(app, output)
    if not signer.adhoc:
        signer.sign(output, code=False)
    if auth:
        notarize(output, auth)
        staple(output)
    digest = sha256(output)
    output.with_name(output.name + ".sha256").write_text(f"{digest}  {output.name}\n", encoding="ascii")
    print(f"만듦: {output} ({output.stat().st_size / 1024 / 1024:.1f} MB)\nSHA-256 {digest}", flush=True)
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--arch", choices=sorted(ARCHS), required=True)
    parser.add_argument("--cache", type=Path, default=ROOT / "build/download-cache")
    parser.add_argument("--stage-only", action="store_true", help="Gloss.app 조립만(Linux에서도 됨)")
    parser.add_argument("--no-notarize", action="store_true", help="Developer ID로 서명만 하고 공증은 건너뜀")
    parser.add_argument("--resign-codex", action="store_true", help="Codex를 우리 인증서로 다시 서명(기본: OpenAI 서명 유지)")
    parser.add_argument("--plan", action="store_true", help="조립 + 서명 명령을 찍기만(어느 OS에서나)")
    a = parser.parse_args()
    package(a.arch, a.cache.expanduser().resolve(), a.stage_only, not a.no_notarize, a.resign_codex, a.plan)
