"""Builds the Windows installer: the icon, the app folder (PyInstaller), then the installer (Inno Setup).

Run from anywhere: python packaging/build_windows.py
Output: build/installer/WirelessRomTransfer-Setup-<version>.exe
"""
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BUILD = ROOT / "build"
ISCC_PLACES = [
    Path(os.environ.get("LOCALAPPDATA", "")) / "Programs" / "Inno Setup 6" / "ISCC.exe",
    Path(os.environ.get("ProgramFiles(x86)", "C:/Program Files (x86)")) / "Inno Setup 6" / "ISCC.exe",
    Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Inno Setup 6" / "ISCC.exe",
]


def run(*command: str) -> None:
    print(">", " ".join(command), flush=True)
    subprocess.run(command, check=True, cwd=ROOT)


def version() -> str:
    sys.path.insert(0, str(ROOT))
    from wireless_rom_transfer import __version__
    return __version__


def main() -> int:
    iscc = next((p for p in ISCC_PLACES if p.is_file()), None)
    if iscc is None:
        print("Inno Setup 6 isn't installed: winget install JRSoftware.InnoSetup")
        return 1
    shutil.rmtree(BUILD / "dist", ignore_errors=True)
    run(sys.executable, "packaging/make_icon.py", str(BUILD / "icon.ico"))
    run(sys.executable, "-m", "PyInstaller", "--noconfirm", "--clean", "--windowed",
        "--name", "WirelessRomTransfer", "--icon", str(BUILD / "icon.ico"),
        "--distpath", str(BUILD / "dist"), "--workpath", str(BUILD / "work"), "--specpath", str(BUILD),
        "--paths", str(ROOT), "--exclude-module", "tkinter", "--exclude-module", "pytest",
        "--add-data", f"{ROOT / 'CREDITS.md'};.", "--add-data", f"{ROOT / 'LICENSE'};.",
        "packaging/launch.py")
    run(str(iscc), f"/DAppVersion={version()}", "packaging/installer.iss")
    print("Installer:", next((BUILD / "installer").glob(f"*{version()}.exe")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
