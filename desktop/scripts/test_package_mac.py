#!/usr/bin/env python3
"""package_mac.py의 OS 중립 부분 단위 테스트(어느 OS에서나): python3 -m unittest discover -s desktop/scripts -p 'test_*.py'"""
from __future__ import annotations

import io
import os
import stat
import sys
import tarfile
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import package_mac  # noqa: E402

THIN_ARM64 = b"\xcf\xfa\xed\xfe" + (0x0100000C).to_bytes(4, "little") + b"\0" * 24
FAT = b"\xca\xfe\xba\xbe" + (2).to_bytes(4, "big") + (0x01000007).to_bytes(4, "big") + b"\0" * 16 + (0x0100000C).to_bytes(4, "big") + b"\0" * 16
JAVA_CLASS = b"\xca\xfe\xba\xbe\x00\x00\x00\x3d"  # 클래스 파일도 cafebabe로 시작한다(major 61)


def zip_entry(z: zipfile.ZipFile, name: str, data: bytes, mode: int) -> None:
    info = zipfile.ZipInfo(name)
    info.external_attr = mode << 16
    z.writestr(info, data)


class MachOTest(unittest.TestCase):
    def test_kinds(self):
        self.assertEqual(package_mac.macho_kind(THIN_ARM64), "thin")
        self.assertEqual(package_mac.macho_kind(FAT), "fat")
        self.assertIsNone(package_mac.macho_kind(JAVA_CLASS), "Java 클래스는 Mach-O가 아니다")
        self.assertIsNone(package_mac.macho_kind(b"PK\x03\x04abcd"))

    def test_cpus(self):
        self.assertEqual(package_mac.macho_cpus(THIN_ARM64), {0x0100000C})
        self.assertEqual(package_mac.macho_cpus(FAT), {0x01000007, 0x0100000C})


class ExtractTest(unittest.TestCase):
    def test_zip_keeps_links_and_exec_bits(self):
        with tempfile.TemporaryDirectory() as temp:
            archive = Path(temp) / "e.zip"
            with zipfile.ZipFile(archive, "w") as z:
                zip_entry(z, "Electron.app/Contents/Frameworks/F.framework/Versions/A/F", THIN_ARM64, stat.S_IFREG | 0o755)
                zip_entry(z, "Electron.app/Contents/Frameworks/F.framework/Versions/Current", b"A", stat.S_IFLNK | 0o777)
                zip_entry(z, "Electron.app/Contents/Frameworks/F.framework/F", b"Versions/Current/F", stat.S_IFLNK | 0o777)
                zip_entry(z, "Electron.app/Contents/Info.plist", b"<plist/>", stat.S_IFREG | 0o644)
            out = Path(temp) / "out"
            package_mac.extract_zip_with_links(archive, out)
            framework = out / "Electron.app/Contents/Frameworks/F.framework"
            self.assertTrue((framework / "F").is_symlink())
            self.assertEqual((framework / "F").read_bytes(), THIN_ARM64)
            self.assertTrue(os.access(framework / "Versions/A/F", os.X_OK))
            self.assertFalse(os.access(out / "Electron.app/Contents/Info.plist", os.X_OK))

    def test_zip_rejects_escaping_link(self):
        with tempfile.TemporaryDirectory() as temp:
            for target in (b"../../outside", b"/etc/passwd"):
                archive = Path(temp) / "bad.zip"
                with zipfile.ZipFile(archive, "w") as z:
                    zip_entry(z, "Electron.app/link", target, stat.S_IFLNK | 0o777)
                with self.assertRaises(SystemExit):
                    package_mac.extract_zip_with_links(archive, Path(temp) / ("o" + str(len(target))))

    def test_jre_strips_root(self):
        with tempfile.TemporaryDirectory() as temp:
            archive = Path(temp) / "jre.tar.gz"
            with tarfile.open(archive, "w:gz") as t:
                def add(name, data=b"", kind=tarfile.REGTYPE, link="", mode=0o644):
                    info = tarfile.TarInfo(name)
                    info.type, info.linkname, info.mode, info.size = kind, link, mode, len(data)
                    t.addfile(info, io.BytesIO(data) if data else None)
                add("jdk-17-jre", kind=tarfile.DIRTYPE, mode=0o755)
                add("jdk-17-jre/Contents/Home/bin/java", THIN_ARM64, mode=0o755)
                add("jdk-17-jre/Contents/Home/lib/libjli.dylib", THIN_ARM64)
                add("jdk-17-jre/Contents/MacOS/libjli.dylib", kind=tarfile.SYMTYPE, link="../Home/lib/libjli.dylib")
                add("jdk-17-jre/Contents/Home/lib/hard", kind=tarfile.LNKTYPE, link="jdk-17-jre/Contents/Home/lib/libjli.dylib")
            jre = Path(temp) / "jre"
            package_mac.extract_jre(archive, jre)
            self.assertTrue(os.access(jre / "Contents/Home/bin/java", os.X_OK))
            self.assertTrue((jre / "Contents/MacOS/libjli.dylib").is_symlink())
            self.assertEqual((jre / "Contents/Home/lib/hard").read_bytes(), THIN_ARM64)


class JarTest(unittest.TestCase):
    def test_natives_and_rewrite(self):
        with tempfile.TemporaryDirectory() as temp:
            jar = Path(temp) / "jna.jar"
            with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as z:
                z.writestr("com/sun/jna/Native.class", JAVA_CLASS + b"\0" * 8)
                z.writestr("com/sun/jna/darwin-aarch64/libjnidispatch.jnilib", THIN_ARM64)
                z.writestr("com/sun/jna/linux-x86-64/libjnidispatch.so", b"\x7fELF" + b"\0" * 8)
                z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n")
            found = package_mac.jar_natives(Path(temp))
            self.assertEqual(found, {jar: ["com/sun/jna/darwin-aarch64/libjnidispatch.jnilib"]})
            package_mac.rewrite_jar(jar, {"com/sun/jna/darwin-aarch64/libjnidispatch.jnilib": THIN_ARM64 + b"SIG", package_mac.PINS_RESOURCE: b"{}"})
            with zipfile.ZipFile(jar) as z:
                self.assertEqual(z.namelist()[0], "com/sun/jna/Native.class", "순서 유지")
                self.assertEqual(z.read("com/sun/jna/darwin-aarch64/libjnidispatch.jnilib"), THIN_ARM64 + b"SIG")
                self.assertEqual(z.read(package_mac.PINS_RESOURCE), b"{}")
                self.assertIsNone(z.testzip())


class PlanTest(unittest.TestCase):
    def test_notary_auth_prefers_api_key(self):
        env = {"APPLE_API_KEY_PATH": "/k.p8", "APPLE_API_KEY_ID": "K", "APPLE_API_ISSUER": "I",
               "APPLE_ID": "a@b", "APPLE_TEAM_ID": "T", "APPLE_APP_PASSWORD": "p"}
        old = dict(os.environ)
        try:
            os.environ.update(env)
            self.assertEqual(package_mac.notary_auth()[:2], ["--key", "/k.p8"])
            for k in ("APPLE_API_KEY_PATH",):
                del os.environ[k]
            self.assertEqual(package_mac.notary_auth()[:2], ["--apple-id", "a@b"])
            for k in ("APPLE_ID",):
                del os.environ[k]
            self.assertIsNone(package_mac.notary_auth())
        finally:
            os.environ.clear()
            os.environ.update(old)


if __name__ == "__main__":
    unittest.main()
