# PyInstaller spec: builds dist/AirToTV/ with two programs that share one runtime:
#   AirToTV.exe      the desktop app (no console window)
#   airtotv-cli.exe  the command line (scan, pair, stream, doctor...)
# Run through scripts/build.ps1, which also adds FFmpeg and wraps it all in an installer.
import os
import re

from PyInstaller.utils.hooks import collect_submodules, copy_metadata
from PyInstaller.utils.win32.versioninfo import (
    FixedFileInfo, StringFileInfo, StringStruct, StringTable, VarFileInfo, VarStruct, VSVersionInfo,
)

SRC = os.path.join(SPECPATH, "..", "src")
PKG = os.path.join(SRC, "airtotv")
ICON = os.path.join(PKG, "ui", "logo.ico")
with open(os.path.join(PKG, "__init__.py"), encoding="utf-8") as f:
    VERSION = re.search(r'__version__ = "([^"]+)"', f.read()).group(1)
NUMS = tuple(int(n) for n in (VERSION.split(".") + ["0"] * 4)[:4])

hidden = (
    collect_submodules("airtotv")  # targets.* are imported by name
    + collect_submodules("pyatv")
    + collect_submodules("pychromecast")
    + collect_submodules("adb_shell")
)
ui_files = [(os.path.join(PKG, "ui", n), "airtotv/ui") for n in ("index.html", "app.css", "app.js", "logo.png", "logo-light.png", "logo.ico")]
datas = ui_files + copy_metadata("pyatv")  # demo.js stays out: it's only for designing the UI in a browser
excludes = ["tkinter", "pytest", "_pytest", "IPython", "matplotlib", "numpy", "PIL"]


def analysis(script):
    return Analysis([script], pathex=[SRC], hiddenimports=hidden, datas=datas, excludes=excludes)


def version_info(exe_name, description):
    strings = [
        StringStruct("CompanyName", "AirToTV"),
        StringStruct("ProductName", "AirToTV"),
        StringStruct("FileDescription", description),
        StringStruct("FileVersion", VERSION),
        StringStruct("ProductVersion", VERSION),
        StringStruct("InternalName", exe_name),
        StringStruct("OriginalFilename", exe_name + ".exe"),
        StringStruct("LegalCopyright", "MIT License"),
    ]
    return VSVersionInfo(
        ffi=FixedFileInfo(filevers=NUMS, prodvers=NUMS),
        kids=[StringFileInfo([StringTable("040904B0", strings)]), VarFileInfo([VarStruct("Translation", [1033, 1200])])],
    )


def exe(a, name, console, description):
    return EXE(
        PYZ(a.pure),
        a.scripts,
        [],
        exclude_binaries=True,
        name=name,
        icon=ICON,
        console=console,
        version=version_info(name, description),
        upx=False,
    )


gui = analysis("launch_gui.py")
cli = analysis("launch_cli.py")
gui_exe = exe(gui, "AirToTV", console=False, description="AirToTV")
cli_exe = exe(cli, "airtotv-cli", console=True, description="AirToTV command line")

COLLECT(
    gui_exe, gui.binaries, gui.datas,
    cli_exe, cli.binaries, cli.datas,
    name="AirToTV",
    upx=False,
)
