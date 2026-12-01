#!/usr/bin/env python3
"""Gloss PC(Windows x64) 설치 프로그램(.exe)을 만든다. 검증된 배포 ZIP의 내용물을 그대로 설치하는 NSIS 설치 파일이다.

먼저(ZIP 만들기, desktop/README.md):
    source desktop/scripts/env.sh
    ./gradlew -p desktop test stageLib && npm --prefix desktop/ui run build
    python3 desktop/scripts/package_windows.py
그다음:
    python3 desktop/scripts/package_installer.py [--cache DIR]
    python3 desktop/scripts/package_installer.py --verify desktop/dist/gloss-windows-x64-setup-v<버전>.exe   # 검사만 다시

결과: desktop/dist/gloss-windows-x64-setup-v<버전>.exe(+ .sha256). 이름은 ui/electron/updates.cjs가 받는 자산 이름과 같다.
- 사용자별 설치(관리자 권한 없음): 기본 %LOCALAPPDATA%\\Programs\\Gloss, 시작 메뉴·바탕화면 바로가기, "앱 및 기능"에 제거 등록.
- 같은 설치 파일(새 버전)을 다시 실행하면 같은 폴더에 덮어 설치한다(옛 버전의 프로그램 폴더는 먼저 지운다).
- 제거해도 사용자 데이터(%LOCALAPPDATA%\\Gloss: 단어장·설정·로그인)는 남긴다.
- 코드 서명은 하지 않는다(SmartScreen "추가 정보 → 실행").

도구: NSIS 3.0.4.1(electron-builder가 쓰는 묶음, Linux·Mac용 makensis 포함)을 SHA-256 고정으로 받는다. wine은 필요 없다.
압축 풀기에 7z(7zz·7z·7za 중 하나)가 필요하다. 업로드·배포는 하지 않는다.
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from package_windows import ROOT, fetch, safe_extract_zip, sha256, version  # noqa: E402
from verify_package import verify as verify_zip  # noqa: E402

NSIS_VERSION = "3.0.4.1"
NSIS_URL = f"https://github.com/electron-userland/electron-builder-binaries/releases/download/nsis-{NSIS_VERSION}/nsis-{NSIS_VERSION}.7z"
NSIS_HASH = "9877df902530f96357d13a7a31ae2b9df67f48b11ffc9a1700a7c961574ec5fa"
MAKENSIS = {"linux": "linux/makensis", "darwin": "mac/makensis", "win32": "Bin/makensis.exe"}

UNINSTALLER = "Uninstall Gloss.exe"
# 설치 파일 한 개의 자료 영역은 2GB를 넘을 수 없다(NSIS 제한). 넉넉히 아래에서 멈춘다.
MAX_PAYLOAD = 1800 * 1024 * 1024


def seven_zip() -> str:
    for name in ("7zz", "7z", "7za"):
        found = shutil.which(name)
        if found:
            return found
    raise SystemExit("7z가 필요해요(7zz·7z·7za). Debian: 7zip 또는 p7zip-full")


def names(path: Path, ver: str) -> tuple[Path, Path]:
    """(ZIP, 설치 파일) 경로."""
    return path / f"gloss-windows-x64-v{ver}.zip", path / f"gloss-windows-x64-setup-v{ver}.exe"


def nsis_text(value: str) -> str:
    """NSIS 문자열 안에 넣을 수 있게($는 변수 표시, "는 문자열 끝)."""
    return value.replace("$", "$$").replace('"', '$\\"')


def script(ver: str, app: Path, output: Path, top_files: list[str], top_dirs: list[str], size_kb: int) -> str:
    """NSIS 스크립트. 지우는 것은 ZIP에 있던 이름(top_files·top_dirs)뿐이라 설치 폴더의 다른 파일은 건드리지 않는다."""
    for path in (app, output):
        if any(ch in str(path) for ch in '$"\n'):
            raise SystemExit("경로에 쓸 수 없는 글자가 있어요: " + str(path))
    remove_dirs = "\n".join(f'  RMDir /r "$INSTDIR\\{nsis_text(d)}"' for d in top_dirs)
    remove_files = "\n".join(f'  Delete "$INSTDIR\\{nsis_text(f)}"' for f in top_files)
    return f"""; package_installer.py가 만든 파일(직접 고치지 않는다).
Unicode true
ManifestDPIAware true
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 64
CRCCheck on

!define APP "Gloss"
!define VERSION "{ver}"
!define EXE "Gloss.exe"
!define UNINSTALLER "{UNINSTALLER}"
!define UNINST_KEY "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Gloss"

Name "${{APP}}"
OutFile "{output}"
InstallDir "$LOCALAPPDATA\\Programs\\${{APP}}"
; 이미 설치돼 있으면 그 폴더에 덮어 설치한다(업데이트).
InstallDirRegKey HKCU "${{UNINST_KEY}}" "InstallLocation"
ShowInstDetails nevershow
ShowUninstDetails nevershow
BrandingText "Gloss ${{VERSION}}"

!include "MUI2.nsh"
!define MUI_ICON "{app / 'resources/app/dist/gloss.ico'}"
!define MUI_UNICON "{app / 'resources/app/dist/gloss.ico'}"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TEXT "Gloss ${{VERSION}}을(를) 이 Windows 계정에 설치합니다. 관리자 권한은 필요 없어요.$\\r$\\n$\\r$\\n이미 설치돼 있으면 같은 폴더에 덮어 설치하고, 단어장·설정·로그인은 그대로 둡니다.$\\r$\\n$\\r$\\nGloss가 열려 있으면 먼저 닫아 주세요."
!define MUI_FINISHPAGE_RUN "$INSTDIR\\${{EXE}}"
!define MUI_FINISHPAGE_RUN_TEXT "Gloss 실행"
!define MUI_UNCONFIRMPAGE_TEXT_TOP "Gloss 프로그램을 지웁니다. 단어장·설정·로그인 정보(%LOCALAPPDATA%\\Gloss)는 지우지 않으니, 다시 설치하면 이어서 쓸 수 있어요."

!insertmacro MUI_PAGE_WELCOME
!define MUI_PAGE_CUSTOMFUNCTION_LEAVE DirectoryLeave
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Korean"

VIProductVersion "{ver}.0"
VIAddVersionKey /LANG=${{LANG_KOREAN}} "ProductName" "Gloss"
VIAddVersionKey /LANG=${{LANG_KOREAN}} "FileDescription" "Gloss 설치"
VIAddVersionKey /LANG=${{LANG_KOREAN}} "FileVersion" "{ver}"
VIAddVersionKey /LANG=${{LANG_KOREAN}} "ProductVersion" "{ver}"
VIAddVersionKey /LANG=${{LANG_KOREAN}} "CompanyName" "Gloss"
VIAddVersionKey /LANG=${{LANG_KOREAN}} "LegalCopyright" "Apache-2.0"

Var Problem   ; 설치 폴더를 못 쓰는 이유(없으면 빈 문자열)
Var Updating  ; 이미 설치된 폴더에 덮어 설치하면 "1"

; 실행 중이면 실행 파일을 쓰기로 열 수 없다. 다시 시도/취소를 묻고, 조용한 설치(/S)면 바로 멈춘다.
!macro DefineWaitClosed PREFIX
Function ${{PREFIX}}WaitClosed
  again:
    StrCpy $0 "$INSTDIR\\${{EXE}}"
    IfFileExists "$0" 0 java
    ClearErrors
    FileOpen $1 "$0" a
    IfErrors busy
    FileClose $1
  java:
    StrCpy $0 "$INSTDIR\\jre\\bin\\java.exe"
    IfFileExists "$0" 0 done
    ClearErrors
    FileOpen $1 "$0" a
    IfErrors busy
    FileClose $1
    Goto done
  busy:
    MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "Gloss가 실행 중이에요. Gloss 창을 모두 닫은 뒤 [다시 시도]를 눌러 주세요." /SD IDCANCEL IDRETRY again
    Abort "Gloss가 실행 중이라 멈췄어요."
  done:
FunctionEnd
!macroend
!insertmacro DefineWaitClosed ""
!insertmacro DefineWaitClosed "un."

; 설치 폴더 점검: 사용자 데이터 폴더와 겹치면 안 되고, Gloss가 없는 폴더면 비어 있어야 한다
; (덮어 설치·제거 때 프로그램 폴더를 지우므로 남의 파일이 있는 폴더에는 설치하지 않는다).
Function CheckInstallDir
  StrCpy $Problem ""
  StrCpy $Updating ""
  StrCmp "$INSTDIR" "$LOCALAPPDATA\\${{APP}}" 0 +3
    StrCpy $Problem "이 폴더는 Gloss가 단어장·설정을 두는 곳이에요. 다른 폴더를 골라 주세요."
    Return
  IfFileExists "$INSTDIR\\${{EXE}}" 0 +3
    StrCpy $Updating "1"
    Return
  IfFileExists "$INSTDIR\\*.*" 0 fine
  ClearErrors
  FindFirst $0 $1 "$INSTDIR\\*.*"
  IfErrors fine
  look:
    StrCmp $1 "." next
    StrCmp $1 ".." next
    FindClose $0
    StrCpy $Problem "비어 있지 않은 폴더예요. 빈 폴더나 새 폴더를 골라 주세요."
    Return
  next:
    ClearErrors
    FindNext $0 $1
    IfErrors 0 look
    FindClose $0
  fine:
FunctionEnd

Function DirectoryLeave
  Call CheckInstallDir
  StrCmp $Problem "" +3
    MessageBox MB_OK|MB_ICONEXCLAMATION "$Problem"
    Abort
FunctionEnd

Section "Gloss" SecMain
  SectionIn RO
  SetShellVarContext current
  ; 조용한 설치(/S /D=폴더)는 폴더 화면을 거치지 않으므로 여기서도 본다.
  Call CheckInstallDir
  StrCmp $Problem "" +2
    Abort "$Problem"
  Call WaitClosed

  ; 덮어 설치: 옛 버전의 프로그램 폴더(이름이 바뀐 jar 등)를 먼저 지운다. 사용자 데이터는 다른 곳(%LOCALAPPDATA%\\Gloss)에 있다.
  StrCmp $Updating "1" 0 fresh
{remove_dirs}
  fresh:

  SetOutPath "$INSTDIR"
  SetOverwrite on
  File /r "{app}/*"
  WriteUninstaller "$INSTDIR\\${{UNINSTALLER}}"

  CreateShortcut "$SMPROGRAMS\\${{APP}}.lnk" "$INSTDIR\\${{EXE}}" "" "$INSTDIR\\${{EXE}}" 0
  ; 바탕화면 바로가기는 처음 설치할 때만(사용자가 지웠으면 업데이트가 다시 만들지 않는다).
  StrCmp $Updating "1" +2
    CreateShortcut "$DESKTOP\\${{APP}}.lnk" "$INSTDIR\\${{EXE}}" "" "$INSTDIR\\${{EXE}}" 0

  WriteRegStr HKCU "${{UNINST_KEY}}" "DisplayName" "${{APP}}"
  WriteRegStr HKCU "${{UNINST_KEY}}" "DisplayVersion" "${{VERSION}}"
  WriteRegStr HKCU "${{UNINST_KEY}}" "Publisher" "Gloss"
  WriteRegStr HKCU "${{UNINST_KEY}}" "DisplayIcon" "$INSTDIR\\${{EXE}},0"
  WriteRegStr HKCU "${{UNINST_KEY}}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${{UNINST_KEY}}" "UninstallString" '"$INSTDIR\\${{UNINSTALLER}}"'
  WriteRegStr HKCU "${{UNINST_KEY}}" "QuietUninstallString" '"$INSTDIR\\${{UNINSTALLER}}" /S'
  WriteRegStr HKCU "${{UNINST_KEY}}" "URLInfoAbout" "https://github.com/manig235/gloss"
  WriteRegDWORD HKCU "${{UNINST_KEY}}" "NoModify" 1
  WriteRegDWORD HKCU "${{UNINST_KEY}}" "NoRepair" 1
  WriteRegDWORD HKCU "${{UNINST_KEY}}" "EstimatedSize" {size_kb}

  ; gloss:// 링크(브라우저 확장 "Gloss로 분석"·"Gloss로 열기")를 이 사용자 계정에 등록한다.
  ; 앱도 켜질 때 같은 값을 쓴다(app.setAsDefaultProtocolClient). 받은 글은 앱이 확인 창을 띄운 뒤에만 연다.
  WriteRegStr HKCU "Software\\Classes\\gloss" "" "URL:Gloss"
  WriteRegStr HKCU "Software\\Classes\\gloss" "URL Protocol" ""
  WriteRegStr HKCU "Software\\Classes\\gloss\\DefaultIcon" "" "$INSTDIR\\${{EXE}},0"
  WriteRegStr HKCU "Software\\Classes\\gloss\\shell\\open\\command" "" '"$INSTDIR\\${{EXE}}" "%1"'
SectionEnd

Function un.onInit
  ; 제거 프로그램이 Gloss 폴더 밖으로 옮겨졌으면 아무것도 지우지 않는다.
  IfFileExists "$INSTDIR\\${{EXE}}" +3
    MessageBox MB_OK|MB_ICONSTOP "이 폴더에서 Gloss를 찾지 못했어요." /SD IDOK
    Abort
FunctionEnd

Section "Uninstall"
  SetShellVarContext current
  Call un.WaitClosed
  ; 설치한 이름만 지운다. 사용자 데이터(%LOCALAPPDATA%\\Gloss)는 남긴다.
{remove_dirs}
{remove_files}
  Delete "$INSTDIR\\${{UNINSTALLER}}"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\\${{APP}}.lnk"
  Delete "$DESKTOP\\${{APP}}.lnk"
  DeleteRegKey HKCU "${{UNINST_KEY}}"
  DeleteRegKey HKCU "Software\\Classes\\gloss"
SectionEnd
"""


def install_nsis(cache: Path, work: Path) -> tuple[Path, Path]:
    """고정 해시의 NSIS 묶음을 [work]에 풀고 (makensis, NSISDIR)을 돌려준다."""
    relative = MAKENSIS.get(sys.platform)
    if relative is None:
        raise SystemExit("이 OS용 makensis가 없어요: " + sys.platform)
    archive = fetch(NSIS_URL, NSIS_HASH, cache)
    home = work / "nsis"
    home.mkdir()
    subprocess.run([seven_zip(), "x", "-y", "-bso0", "-bsp0", "-o" + str(home), str(archive)], check=True)
    binary = home / relative
    binary.chmod(0o755)
    return binary, home


def verify(installer: Path, source: Path) -> None:
    """설치 파일을 7z로 풀어 ZIP 내용물과 파일 목록·SHA-256이 같은지 본다(Windows 없이 할 수 있는 검사)."""
    recorded = installer.with_suffix(".exe.sha256").read_text().split()
    assert recorded[0] == sha256(installer) and recorded[1] == installer.name, "설치 파일 체크섬이 달라요"
    assert installer.stat().st_size < 2**31, "설치 파일이 2GB를 넘어요"
    head = installer.read_bytes()[:4096]
    pe = struct.unpack_from("<I", head, 0x3C)[0]
    assert head[:2] == b"MZ" and struct.unpack_from("<H", head, pe + 4)[0] == 0x14C, "NSIS(x86) 실행 파일이 아니에요"
    assert struct.unpack_from("<H", head, pe + 24 + 68)[0] == 2, "창 프로그램이 아니에요"
    with zipfile.ZipFile(source) as z:
        manifest = json.loads(z.read("Gloss/SHA256SUMS.json"))
        expected = {n.removeprefix("Gloss/"): z.getinfo(n).file_size for n in z.namelist() if not n.endswith("/")}
    assert set(expected) == set(manifest) | {"SHA256SUMS.json"}, "ZIP 목록이 SHA256SUMS.json과 달라요"
    with tempfile.TemporaryDirectory(prefix="installer-verify-", dir=ROOT / "build") as work:
        out = Path(work) / "out"
        subprocess.run([seven_zip(), "x", "-y", "-bso0", "-bsp0", "-o" + str(out), str(installer)], check=True)
        # 7z는 NSIS 자체 파일($PLUGINSDIR의 화면 DLL, 제거 프로그램, 스크립트)도 같이 꺼낸다. 그것 말고는 ZIP과 같아야 한다.
        found = {}
        extra = []
        for p in sorted(out.rglob("*")):
            if not p.is_file():
                continue
            rel = p.relative_to(out).as_posix()
            if rel.startswith("$PLUGINSDIR/") or rel in (UNINSTALLER, "[NSIS].nsi") or rel.startswith("uninstall"):
                extra.append(rel)
            else:
                found[rel] = p
        missing = sorted(set(expected) - set(found))
        unknown = sorted(set(found) - set(expected))
        assert not missing, "설치 파일에 없어요: " + ", ".join(missing[:5])
        assert not unknown, "ZIP에 없는 파일이 들어 있어요: " + ", ".join(unknown[:5])
        for rel, path in found.items():
            assert path.stat().st_size == expected[rel], "크기가 달라요: " + rel
            if rel != "SHA256SUMS.json":
                assert sha256(path) == manifest[rel], "파일 체크섬이 달라요: " + rel
        with zipfile.ZipFile(source) as z:
            assert found["SHA256SUMS.json"].read_bytes() == z.read("Gloss/SHA256SUMS.json"), "SHA256SUMS.json이 달라요"
    print(f"PASS: {installer.name} · 파일 {len(found)}개가 ZIP과 같음 · NSIS 자체 파일 {len(extra)}개({', '.join(extra)})")


def package(cache: Path) -> Path:
    ver = version()
    source, output = names(ROOT / "dist", ver)
    if not source.is_file():
        raise SystemExit("먼저 python3 desktop/scripts/package_windows.py 를 실행해 주세요")
    print("ZIP 검사 중…", flush=True)
    verify_zip(source)
    (ROOT / "build").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="installer-", dir=ROOT / "build") as temp:
        work = Path(temp)
        safe_extract_zip(source, work / "stage")
        app = work / "stage/Gloss"
        files = [p for p in app.rglob("*") if p.is_file()]
        total = sum(p.stat().st_size for p in files)
        if total > MAX_PAYLOAD:
            raise SystemExit(f"내용물이 너무 커요({total / 1024 / 1024:.0f} MB). NSIS 설치 파일은 2GB를 넘을 수 없어요")
        top_files = sorted(p.name for p in app.iterdir() if p.is_file())
        top_dirs = sorted(p.name for p in app.iterdir() if p.is_dir())
        assert "Gloss.exe" in top_files and UNINSTALLER not in top_files
        makensis, home = install_nsis(cache, work)
        nsi = work / "gloss.nsi"
        partial = output.with_name(output.name + ".part")
        nsi.write_text(script(ver, app, partial, top_files, top_dirs, (total + 1023) // 1024), encoding="utf-8")
        (ROOT / "build/installer").mkdir(exist_ok=True)
        shutil.copyfile(nsi, ROOT / "build/installer/gloss.nsi")  # 나중에 읽어 볼 수 있게 남긴다
        print(f"설치 파일 만드는 중(NSIS {NSIS_VERSION}, LZMA solid; 몇 분 걸려요)…", flush=True)
        try:
            subprocess.run([str(makensis), "-V2", "-INPUTCHARSET", "UTF8", str(nsi)], cwd=work, env=dict(os.environ, NSISDIR=str(home)), check=True)
            partial.replace(output)
        finally:
            partial.unlink(missing_ok=True)
    digest = sha256(output)
    output.with_suffix(".exe.sha256").write_text(f"{digest}  {output.name}\n", encoding="ascii")
    print(f"만듦: {output} ({output.stat().st_size / 1024 / 1024:.1f} MB)\nSHA-256 {digest}", flush=True)
    verify(output, source)
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--cache", type=Path, default=ROOT / "build/download-cache")
    parser.add_argument("--verify", type=Path, metavar="EXE", help="만들지 않고, 이미 만든 설치 파일을 같은 폴더의 ZIP과 비교만 한다")
    args = parser.parse_args()
    if args.verify:
        target = args.verify.expanduser().resolve()
        verify(target, names(target.parent, version())[0])
    else:
        package(args.cache.expanduser().resolve())
