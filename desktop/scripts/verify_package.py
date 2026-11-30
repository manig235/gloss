#!/usr/bin/env python3
"""Windows 배포 ZIP 검사: 체크섬, 파일별 SHA-256 목록, 실행 파일(x64·창 모드·Gloss 아이콘), 백엔드 클래스, Codex 고정 해시, UI 파일.

    python3 desktop/scripts/verify_package.py desktop/dist/gloss-windows-x64-v0.1.0.zip
"""
import argparse
import hashlib
import io
import json
import struct
import subprocess
import shutil
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
CODEX = {
    "codex.exe": "8d06dc231dba649c7d48d3eecab239c452a1ac498c41dd6492a6f301b90a22ce",
    "codex-code-mode-host.exe": "4dd22666894cbad119023ed64c973105050146f59847bacb8094dfe456efbb62",
}


def digest(stream) -> str:
    h = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        h.update(chunk)
    return h.hexdigest()


# 백엔드 jar에 꼭 있어야 하는 것(Windows·Mac 검사 공통).
JAR_REQUIRED = (
    "io/github/manig235/gloss/desktop/BridgeMainKt.class", "io/github/manig235/gloss/desktop/Controller.class",
    "io/github/manig235/gloss/reader/ReaderSession.class", "io/github/manig235/gloss/ai/CodexAnalyzer.class",
    "io/github/manig235/gloss/codex/CodexRuntime.class", "io/github/manig235/gloss/data/GlossSchema.class",
    "dict/en_ko.tsv.gz", "io/github/manig235/gloss/ai/common_words.txt",
)


def check_jar(data: bytes) -> zipfile.ZipFile:
    jar = zipfile.ZipFile(io.BytesIO(data))
    classes = set(jar.namelist())
    for cls in JAR_REQUIRED:
        assert cls in classes, "jar에 없어요: " + cls
    assert not any(n.startswith("android/") for n in classes)
    return jar


def verify(path: Path) -> None:
    with path.open("rb") as s:
        assert digest(s) == path.with_suffix(".zip.sha256").read_text().split()[0], "ZIP 체크섬이 달라요"
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        assert len(names) == len(set(names)), "ZIP 항목이 겹쳐요"
        assert all(n.startswith("Gloss/") for n in names), "Gloss/ 밖 항목이 있어요"
        manifest = json.loads(z.read("Gloss/SHA256SUMS.json"))
        for rel, expected in manifest.items():
            with z.open("Gloss/" + rel) as s:
                assert digest(s) == expected, "파일 체크섬이 달라요: " + rel
        exe = z.read("Gloss/Gloss.exe")
        pe = struct.unpack_from("<I", exe, 0x3C)[0]
        assert exe[:2] == b"MZ" and struct.unpack_from("<H", exe, pe + 4)[0] == 0x8664, "x64 PE가 아니에요"
        assert struct.unpack_from("<H", exe, pe + 24 + 68)[0] == 2, "콘솔 창이 떠요"
        subprocess.run([shutil.which("node") or "node", str(HERE / "brand_windows.mjs"), "--verify", "-"], input=exe, check=True)
        for name, expected in CODEX.items():
            with z.open("Gloss/runtime/windows-x64/" + name) as s:
                assert digest(s) == expected, "Codex 해시가 달라요: " + name
        assert "Gloss/jre/bin/java.exe" in names, "JRE가 없어요"
        for required in ("Gloss/resources/app/electron/main.cjs", "Gloss/resources/app/electron/preload.cjs", "Gloss/resources/app/dist/index.html", "Gloss/resources/app/package.json"):
            assert required in names, "없어요: " + required
        app_pkg = json.loads(z.read("Gloss/resources/app/package.json"))
        jar_name = f"Gloss/lib/gloss-desktop-{app_pkg['version']}.jar"
        check_jar(z.read(jar_name))
        print(f"PASS: {path.name} · 파일 {len(manifest)}개 · Gloss {app_pkg['version']}")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("zip", type=Path)
    verify(p.parse_args().zip)
