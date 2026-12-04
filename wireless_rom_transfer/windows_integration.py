"""Starting with Windows, and the firewall rule that lets handhelds reach the server."""
import os
import subprocess
import sys
from pathlib import Path

APP_NAME = "Wireless ROM Transfer Tool"
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
FIREWALL_RULE = APP_NAME
# Tailscale hands out 100.64.0.0/10, so away-from-home handhelds get in as well as ones on the home network
FIREWALL_REMOTES = "LocalSubnet,100.64.0.0/10"
NO_WINDOW = 0x08000000


def launch_command(frozen: bool | None = None, executable: str | None = None) -> str:
    """The command that starts the app hidden in the tray."""
    frozen = getattr(sys, "frozen", False) if frozen is None else frozen
    executable = executable or sys.executable
    if frozen:
        return f'"{executable}" --tray'
    pythonw = Path(executable).with_name("pythonw.exe")
    return f'"{pythonw}" -m wireless_rom_transfer --tray'


def starts_with_windows() -> bool:
    if os.name != "nt":
        return False
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
            winreg.QueryValueEx(key, APP_NAME)
            return True
    except OSError:
        return False


def set_start_with_windows(on: bool) -> None:
    if os.name != "nt":
        return
    import winreg
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as key:
        if on:
            winreg.SetValueEx(key, APP_NAME, 0, winreg.REG_SZ, launch_command())
        else:
            try:
                winreg.DeleteValue(key, APP_NAME)
            except OSError:
                pass


def firewall_rule_exists() -> bool:
    if os.name != "nt":
        return True
    shown = subprocess.run(["netsh", "advfirewall", "firewall", "show", "rule", f"name={FIREWALL_RULE}"],
                           capture_output=True, text=True, creationflags=NO_WINDOW)
    return shown.returncode == 0 and FIREWALL_RULE in shown.stdout


def firewall_add_arguments(program: str) -> str:
    return (f'advfirewall firewall add rule name="{FIREWALL_RULE}" dir=in action=allow program="{program}" '
            f"protocol=TCP profile=private remoteip={FIREWALL_REMOTES} enable=yes")


def add_firewall_rule() -> bool:
    """Asks Windows to add the rule, which shows its admin prompt. True if the request went through."""
    if os.name != "nt":
        return False
    import ctypes
    program = sys.executable
    result = ctypes.windll.shell32.ShellExecuteW(None, "runas", "netsh", firewall_add_arguments(program), None, 0)
    # ShellExecute returns a number above 32 when it started the command
    return result > 32
