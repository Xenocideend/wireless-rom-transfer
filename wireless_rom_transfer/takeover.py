"""Takes over the handheld server from ROCKNIX Sync: its certificate, paired devices and library folders.

Copies only, so ROCKNIX Sync's own files stay as they were. Already paired handhelds keep working
because the certificate they pinned comes along.
"""
import json
import shutil
from dataclasses import dataclass, field
from pathlib import Path

from .server_settings import ServerSettings

CERT_FILES = ("library-server-cert.pem", "library-server-key.pem")
OLD_DEVICES = "handheld-app-devices.json"
DEVICES = "paired-devices.json"


@dataclass
class Takeover:
    copied: list[str] = field(default_factory=list)
    folders_found: bool = False

    def __bool__(self) -> bool:
        return bool(self.copied) or self.folders_found


def take_over(old_dir: Path, new_dir: Path, settings: ServerSettings) -> Takeover:
    """Copies what's there and not already here, and fills in empty folder settings from ROCKNIX Sync's."""
    done = Takeover()
    if not old_dir.is_dir():
        return done
    new_dir.mkdir(parents=True, exist_ok=True)
    # the certificate and key only make sense as a pair
    if all((old_dir / n).is_file() for n in CERT_FILES) and not any((new_dir / n).exists() for n in CERT_FILES):
        for name in CERT_FILES:
            shutil.copy2(old_dir / name, new_dir / name)
            done.copied.append(name)
    if (old_dir / OLD_DEVICES).is_file() and not (new_dir / DEVICES).exists():
        shutil.copy2(old_dir / OLD_DEVICES, new_dir / DEVICES)
        done.copied.append(OLD_DEVICES)
    old_settings = old_dir / "settings.json"
    if old_settings.is_file() and not settings.roms_dir:
        try:
            saved = json.loads(old_settings.read_text(encoding="utf-8"))
        except ValueError:
            return done
        settings.roms_dir = saved.get("roms_dir", "")
        settings.esde_home = saved.get("esde_home", "")
        settings.media_dir = saved.get("media_dir", "")
        settings.systems_files = list(saved.get("systems_files", []))
        settings.never_scan_folders = list(saved.get("never_scan_folders", []))
        settings.port = int(saved.get("handheld_app_port", settings.port))
        done.folders_found = bool(settings.roms_dir)
    return done
