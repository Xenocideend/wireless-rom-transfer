"""Finds ES-DE on this PC: its home folder, its ROM and media folders, and its systems files."""
import os
import re
from dataclasses import dataclass, field
from pathlib import Path


@dataclass
class EsdeFolders:
    esde_home: str = ""
    roms_dir: str = ""
    media_dir: str = ""
    systems_files: list[str] = field(default_factory=list)


def _setting(es_settings: Path, name: str) -> str:
    if not es_settings.is_file():
        return ""
    text = es_settings.read_text(encoding="utf-8", errors="replace")
    found = re.search(r'<string name="' + re.escape(name) + r'" value="([^"]*)"', text)
    return found.group(1).strip() if found else ""


def _expand(value: str, home: Path) -> str:
    """ES-DE writes ~ for the user's home folder."""
    if value.startswith("~"):
        value = str(home) + value[1:]
    return value.replace("\\", "/")


def install_folders(env: dict[str, str] | None = None) -> list[Path]:
    env = os.environ if env is None else env
    places = [Path(env.get("ProgramFiles", "C:/Program Files")) / "ES-DE"]
    if env.get("LOCALAPPDATA"):
        places.append(Path(env["LOCALAPPDATA"]) / "Programs" / "ES-DE")
    return [p for p in places if p.is_dir()]


def find_esde(home: Path | None = None, installs: list[Path] | None = None) -> EsdeFolders:
    """Best guess at ES-DE's folders. Anything not found is left empty for the person to fill in."""
    home = Path.home() if home is None else home
    installs = install_folders() if installs is None else installs
    candidates = [home / "ES-DE"] + [install / "ES-DE" for install in installs]
    esde_home = next((c for c in candidates if (c / "settings" / "es_settings.xml").is_file() or (c / "gamelists").is_dir()), None)
    found = EsdeFolders()
    if esde_home is None:
        return found
    found.esde_home = str(esde_home).replace("\\", "/")
    es_settings = esde_home / "settings" / "es_settings.xml"
    found.roms_dir = _expand(_setting(es_settings, "ROMDirectory"), home) or str(home / "ROMs").replace("\\", "/")
    found.media_dir = _expand(_setting(es_settings, "MediaDirectory"), home) or f"{found.esde_home}/downloaded_media"
    for install in installs:
        bundled = install / "resources" / "systems" / "windows" / "es_systems.xml"
        if bundled.is_file():
            found.systems_files.append(str(bundled).replace("\\", "/"))
            break
    custom = esde_home / "custom_systems" / "es_systems.xml"
    if custom.is_file():
        found.systems_files.append(str(custom).replace("\\", "/"))
    return found
