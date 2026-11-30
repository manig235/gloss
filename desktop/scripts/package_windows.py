#!/usr/bin/env python3
"""Gloss PC(Windows x64) 배포 ZIP을 만든다(영민이 package_windows.py와 같은 방식, 이 Linux에서도 만든다).

먼저:
    source desktop/scripts/env.sh
    ./gradlew -p desktop test stageLib
    npm --prefix desktop/ui ci && npm --prefix desktop/ui run build
그다음:
    python3 desktop/scripts/package_windows.py [--cache DIR]
    python3 desktop/scripts/verify_package.py desktop/dist/gloss-windows-x64-v<버전>.zip

내려받는 것(Electron·JRE·Codex)은 모두 SHA-256을 고정해 확인한다. 업로드·배포는 하지 않는다.
결과: desktop/dist/gloss-windows-x64-v<버전>.zip(+ .sha256). 압축을 풀고 Gloss\\Gloss.exe를 실행한다.
설치 프로그램(.exe)은 아직 없다(영민이 package_installer.py 방식을 다음 담당이 더할 수 있다; updates.cjs는 둘 다 받는다).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import struct
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parent
sys.path.insert(0, str(Path(__file__).resolve().parent))
import fetch_codex  # noqa: E402  같은 폴더의 Codex 받기(고정 해시)

ELECTRON_VERSION = "45.5.0"
ELECTRON_HASH = "20155c8b8aa5b1f575f3757bdf21490e0bac2f19a65a26ce9ba99bcf9f2c69bd"
JRE_NAME = "OpenJDK17U-jre_x64_windows_hotspot_17.0.21.1_2.zip"
JRE_URL = "https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/" + JRE_NAME
JRE_HASH = "739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795"


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch(url: str, expected: str, cache: Path) -> Path:
    target = cache / url.rsplit("/", 1)[-1]
    if target.is_file() and sha256(target) == expected:
        return target
    cache.mkdir(parents=True, exist_ok=True)
    partial = target.with_name(target.name + ".part")
    print("받는 중: " + target.name, flush=True)
    try:
        with urllib.request.urlopen(url, timeout=60) as response, partial.open("wb") as out:
            shutil.copyfileobj(response, out, 1024 * 1024)
        if sha256(partial) != expected:
            raise SystemExit("SHA-256 불일치: " + target.name)
        partial.replace(target)
    finally:
        partial.unlink(missing_ok=True)
    return target


def safe_extract_zip(archive: Path, destination: Path, strip_root: bool = False) -> None:
    with zipfile.ZipFile(archive) as source:
        for entry in source.infolist():
            path = PurePosixPath(entry.filename)
            if path.is_absolute() or ".." in path.parts or "\\" in entry.filename or ":" in entry.filename:
                raise SystemExit("안전하지 않은 ZIP 항목: " + entry.filename)
            parts = path.parts[1:] if strip_root else path.parts
            if not parts:
                continue
            output = destination.joinpath(*parts)
            if entry.is_dir():
                output.mkdir(parents=True, exist_ok=True)
            else:
                output.parent.mkdir(parents=True, exist_ok=True)
                with source.open(entry) as stream, output.open("wb") as writer:
                    shutil.copyfileobj(stream, writer)


def write_notices(base: Path, jre_legal: str, fonts: str) -> None:
    """[base]/LICENSE.txt + [base]/licenses/(구성 요소 안내·npm 라이선스). Windows·Mac 패키징 공통."""
    notices = base / "licenses"
    notices.mkdir()
    shutil.copyfile(REPO / "LICENSE", base / "LICENSE.txt")
    if (REPO / "docs/THIRD_PARTY.md").is_file():
        shutil.copyfile(REPO / "docs/THIRD_PARTY.md", notices / "THIRD_PARTY.md")
    (notices / "README.txt").write_text(
        "Gloss PC에 들어 있는 것:\n"
        f"- Electron {ELECTRON_VERSION} (MIT, Chromium 라이선스는 LICENSES.chromium.html)\n"
        f"- Eclipse Temurin JRE 17.0.21.1+2 (GPLv2 + Classpath Exception, {jre_legal})\n"
        f"- OpenAI Codex {fetch_codex.VERSION} (Apache-2.0, https://github.com/openai/codex)\n"
        f"- Wanted Montage @montage-ui/core 4.4.0 (MIT), React (MIT), Pretendard (OFL, {fonts})\n"
        "- org.json, sqlite-jdbc(Apache-2.0), Kotlin·kotlinx.coroutines(Apache-2.0), JNA(Apache-2.0/LGPL)\n"
        "- 영한사전 자료: 위키낱말사전 기반(CC BY-SA)\n", encoding="utf-8")
    lock = json.loads((ROOT / "ui/package-lock.json").read_text(encoding="utf-8"))
    for location, info in lock.get("packages", {}).items():
        if not location.startswith("node_modules/") or info.get("dev"):
            continue
        module = ROOT / "ui" / location
        destination = notices / "npm" / location.removeprefix("node_modules/").replace("/", "_")
        for pattern in ("LICENSE*", "LICENCE*", "COPYING*", "NOTICE*"):
            for notice in module.glob(pattern):
                if notice.is_file():
                    destination.mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(notice, destination / notice.name)


def version() -> str:
    ui = json.loads((ROOT / "ui/package.json").read_text(encoding="utf-8"))["version"]
    gradle = (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
    if f'version = "{ui}"' not in gradle:
        raise SystemExit(f"desktop/build.gradle.kts의 version이 ui/package.json({ui})과 달라요")
    return ui


def package(cache: Path) -> Path:
    ver = version()
    libs = ROOT / "build/stage/lib"
    dist_ui = ROOT / "ui/dist"
    if not (libs / f"gloss-desktop-{ver}.jar").is_file():
        raise SystemExit("먼저 ./gradlew -p desktop stageLib 를 실행해 주세요")
    if not (dist_ui / "index.html").is_file() or not (dist_ui / "gloss.ico").is_file():
        raise SystemExit("먼저 npm --prefix desktop/ui run build 를 실행해 주세요")
    out_dir = ROOT / "dist"
    out_dir.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="gloss-package-") as work:
        app = Path(work) / "Gloss"
        safe_extract_zip(fetch(f"https://github.com/electron/electron/releases/download/v{ELECTRON_VERSION}/electron-v{ELECTRON_VERSION}-win32-x64.zip", ELECTRON_HASH, cache), app)
        (app / "electron.exe").rename(app / "Gloss.exe")
        (app / "resources/default_app.asar").unlink(missing_ok=True)
        subprocess.run([shutil.which("node") or "node", str(ROOT / "scripts/brand_windows.mjs"), str(app / "Gloss.exe")], check=True)
        binary = (app / "Gloss.exe").read_bytes()
        pe = struct.unpack_from("<I", binary, 0x3C)[0]
        assert struct.unpack_from("<H", binary, pe + 4)[0] == 0x8664, "x64 실행 파일이 아니에요"
        assert struct.unpack_from("<H", binary, pe + 24 + 68)[0] == 2, "콘솔 창이 뜨는 실행 파일이에요"

        shell = app / "resources/app"
        shutil.copytree(ROOT / "ui/electron", shell / "electron")
        shutil.copytree(dist_ui, shell / "dist")
        (shell / "package.json").write_text(json.dumps({"name": "gloss", "productName": "Gloss", "version": ver, "main": "electron/main.cjs"}, ensure_ascii=False), encoding="utf-8")
        shutil.copytree(libs, app / "lib")
        runtime = fetch_codex.install("windows-x64", cache, app / "runtime")
        safe_extract_zip(fetch(JRE_URL, JRE_HASH, cache), app / "jre", strip_root=True)
        assert (app / "jre/bin/java.exe").is_file()

        write_notices(app, jre_legal="jre/legal", fonts="resources/app/dist/fonts/OFL.txt")

        (app / "BUILD.json").write_text(json.dumps({
            "gloss": ver, "electron": ELECTRON_VERSION, "jre": "Temurin 17.0.21.1+2", "codex": fetch_codex.VERSION,
            "montage": "@montage-ui/core 4.4.0", "codexBinaries": json.loads((runtime / "receipt.json").read_text())["binaries"],
        }, indent=2) + "\n", encoding="utf-8")
        manifest = {str(p.relative_to(app)).replace("\\", "/"): sha256(p) for p in sorted(app.rglob("*")) if p.is_file()}
        (app / "SHA256SUMS.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        output = out_dir / f"gloss-windows-x64-v{ver}.zip"
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
            for p in sorted(app.rglob("*")):
                if p.is_file():
                    archive.write(p, p.relative_to(app.parent))
        digest = sha256(output)
        output.with_suffix(".zip.sha256").write_text(f"{digest}  {output.name}\n", encoding="ascii")
        print(f"만듦: {output} ({output.stat().st_size / 1024 / 1024:.1f} MB)\nSHA-256 {digest}", flush=True)
        return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--cache", type=Path, default=ROOT / "build/download-cache")
    package(parser.parse_args().cache.expanduser().resolve())
