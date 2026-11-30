#!/usr/bin/env python3
"""공식 Codex(rust-v0.170.0) 실행 파일을 받아 desktop/runtime/<플랫폼>/에 넣는다(저장소에 커밋하지 않는다).

    python3 desktop/scripts/fetch_codex.py                 # 이 PC 플랫폼만
    python3 desktop/scripts/fetch_codex.py windows-x64 mac-arm64 mac-x64
    python3 desktop/scripts/fetch_codex.py --cache ~/etl-android/desktop/build/download-cache linux-x64

플랫폼: windows-x64, mac-arm64, mac-x64, linux-x64(개발용). 압축 파일은 GitHub 릴리스 digest와 같은 SHA-256으로 고정해 확인한다.
각 폴더에 codex[.exe], codex-code-mode-host[.exe], receipt.json(압축·실행 파일 SHA-256)을 만든다.
백엔드(DesktopRuntime)는 앱 폴더의 runtime/<플랫폼>/에서 찾는다: 개발 실행은 desktop/, 배포본은 패키징 스크립트가 복사한다.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import platform
import shutil
import stat
import sys
import tarfile
import urllib.request
import zipfile
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[1]
VERSION = "rust-v0.170.0"
BASE = f"https://github.com/openai/codex/releases/download/{VERSION}/"

# 플랫폼 → [(압축 파일, 압축 SHA-256, 안의 실행 파일 이름, 설치 이름)]
ASSETS: dict[str, list[tuple[str, str, str, str]]] = {
    "windows-x64": [
        ("codex-x86_64-pc-windows-msvc.exe.zip", "b1634415b6ecb87fea80691580dfe49f83fd46f0ad93f128ba029604d7faa158",
         "codex-x86_64-pc-windows-msvc.exe", "codex.exe"),
        ("codex-code-mode-host-x86_64-pc-windows-msvc.exe.zip", "030b40d53eb7fb86ee45e6655c85cef651165b228307034f5f67f5a1e9d3a778",
         "codex-code-mode-host-x86_64-pc-windows-msvc.exe", "codex-code-mode-host.exe"),
    ],
    "mac-arm64": [
        ("codex-aarch64-apple-darwin.tar.gz", "7c9f21d5cbae4860d14b379fdcf709ff399ce874fd714b58783e1b4199c2b9a9",
         "codex-aarch64-apple-darwin", "codex"),
        ("codex-code-mode-host-aarch64-apple-darwin.tar.gz", "6fa48c023b445bfc52eb7f026a713f592a58e45d31e47d36a5498d75bbd6fbca",
         "codex-code-mode-host-aarch64-apple-darwin", "codex-code-mode-host"),
    ],
    "mac-x64": [
        ("codex-x86_64-apple-darwin.tar.gz", "c858bb0149b003a8cf8840a1143c4d953f18bea23ba6ea861d5fdf0b5e29a5a3",
         "codex-x86_64-apple-darwin", "codex"),
        ("codex-code-mode-host-x86_64-apple-darwin.tar.gz", "27092a235516773db88927c7413bbd54e7030cc5d96d66158851438ef905c741",
         "codex-code-mode-host-x86_64-apple-darwin", "codex-code-mode-host"),
    ],
    "linux-x64": [
        ("codex-x86_64-unknown-linux-musl.tar.gz", "d054916ccd28a53820376b8d2f7c875184ca8f40fcd44bbabeb8ee240ce247f5",
         "codex-x86_64-unknown-linux-musl", "codex"),
        ("codex-code-mode-host-x86_64-unknown-linux-musl.tar.gz", "18ab29d970586890085c3eba1d55068fd66262154855e51a54f3708522fa4dc5",
         "codex-code-mode-host-x86_64-unknown-linux-musl", "codex-code-mode-host"),
    ],
}


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch(name: str, expected: str, cache: Path) -> Path:
    target = cache / name
    if target.is_file() and sha256(target) == expected:
        return target
    cache.mkdir(parents=True, exist_ok=True)
    partial = target.with_name(name + ".part")
    print(f"받는 중: {name}", flush=True)
    try:
        with urllib.request.urlopen(BASE + name, timeout=60) as response, partial.open("wb") as out:
            shutil.copyfileobj(response, out, 1024 * 1024)
        got = sha256(partial)
        if got != expected:
            raise SystemExit(f"SHA-256 불일치: {name}\n  기대 {expected}\n  받음 {got}")
        partial.replace(target)
    finally:
        partial.unlink(missing_ok=True)
    return target


def extract(archive: Path, member: str, output: Path) -> None:
    """압축 안에서 이름이 [member]인 파일 하나만 꺼낸다(경로 조작 방지: 이름만 비교, 디렉터리 구조 무시)."""
    output.parent.mkdir(parents=True, exist_ok=True)
    temp = output.with_name(output.name + ".part")
    if archive.name.endswith(".zip"):
        with zipfile.ZipFile(archive) as z:
            entry = next((e for e in z.infolist() if PurePosixPath(e.filename).name == member and not e.is_dir()), None)
            if entry is None:
                raise SystemExit(f"{archive.name} 안에 {member}가 없어요")
            with z.open(entry) as src, temp.open("wb") as dst:
                shutil.copyfileobj(src, dst, 1024 * 1024)
    else:
        with tarfile.open(archive, "r:gz") as t:
            entry = next((e for e in t.getmembers() if PurePosixPath(e.name).name == member and e.isfile()), None)
            if entry is None:
                raise SystemExit(f"{archive.name} 안에 {member}가 없어요")
            src = t.extractfile(entry)
            assert src is not None
            with src, temp.open("wb") as dst:
                shutil.copyfileobj(src, dst, 1024 * 1024)
    temp.chmod(temp.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    temp.replace(output)


def current_platform() -> str:
    system = {"Windows": "windows", "Darwin": "mac", "Linux": "linux"}.get(platform.system(), platform.system().lower())
    machine = platform.machine().lower()
    arch = {"amd64": "x64", "x86_64": "x64", "arm64": "arm64", "aarch64": "arm64"}.get(machine, machine)
    return f"{system}-{arch}"


def install(target: str, cache: Path, destination: Path) -> Path:
    if target not in ASSETS:
        raise SystemExit(f"지원하지 않는 플랫폼: {target} (가능: {', '.join(ASSETS)})")
    folder = destination / target
    receipt = {"codex": VERSION, "platform": target, "archives": {}, "binaries": {}}
    for archive_name, archive_hash, member, installed in ASSETS[target]:
        archive = fetch(archive_name, archive_hash, cache)
        extract(archive, member, folder / installed)
        receipt["archives"][archive_name] = archive_hash
        receipt["binaries"][installed] = sha256(folder / installed)
    (folder / "receipt.json").write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(f"설치: {folder}", flush=True)
    for name, digest in receipt["binaries"].items():
        print(f"  {name}  {digest}")
    return folder


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("platforms", nargs="*", help="windows-x64 mac-arm64 mac-x64 linux-x64 (기본: 이 PC)")
    parser.add_argument("--cache", type=Path, default=ROOT / "build/download-cache")
    parser.add_argument("--dest", type=Path, default=ROOT / "runtime")
    args = parser.parse_args()
    for target in args.platforms or [current_platform()]:
        install(target, args.cache.expanduser().resolve(), args.dest.resolve())


if __name__ == "__main__":
    sys.exit(main())
