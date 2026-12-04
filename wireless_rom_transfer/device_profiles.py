"""Saved handheld devices (RP5, RP DS, and so on) and where their passwords live."""
import json
import os
import re
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Protocol

KEYRING_SERVICE = "wireless-rom-transfer"


def default_data_dir() -> Path:
    return Path(os.environ.get("APPDATA", Path.home())) / "wireless-rom-transfer"


def rocknix_sync_data_dir() -> Path:
    """Where ROCKNIX Sync kept the server's certificate and paired devices before this app took them over."""
    return Path(os.environ.get("APPDATA", Path.home())) / "rocknix-sync-tool"


@dataclass
class DeviceProfile:
    name: str
    host: str
    port: int = 22
    username: str = "root"
    auth: str = "password"
    key_path: str = ""
    rom_root: str = "/storage/roms"
    gamelist_root: str = ""
    media_root: str = ""
    filesystem: str = "unknown"
    hostname_alias: str = ""
    mac: str = ""
    media_layout: str = "rom-folder"
    id: str = field(default="")
    transport: str = "ssh"
    usb_device: str = ""
    usb_storage: str = ""

    def __post_init__(self) -> None:
        if not self.id:
            self.id = slugify(self.name)

    @property
    def is_usb(self) -> bool:
        """An Android handheld reached file by file (USB file transfer or adb), not a ROCKNIX box over SSH."""
        return self.transport in ("usb", "adb")

    @property
    def is_adb(self) -> bool:
        """usb_device holds the handheld's hardware serial and usb_storage the storage root, e.g. /storage/1234-ABCD."""
        return self.transport == "adb"

    def gamelist_file(self, system: str) -> str:
        """Where this device keeps a system's gamelist: its gamelist folder, else the ROM folder."""
        folder = f"{self.gamelist_root}/{system}" if self.gamelist_root else f"{self.rom_root}/{system}"
        return f"{folder}/gamelist.xml"

    @property
    def effective_media_layout(self) -> str:
        """'none', 'esde-folder' (media_root/system/type/name) or 'rom-folder' (images/videos/manuals beside the ROMs)."""
        if self.media_layout == "none":
            return "none"
        if self.media_layout == "esde-folder":
            return "esde-folder"
        # profiles saved before 'esde-folder' existed marked ES-DE media by filling in media_root
        return "esde-folder" if self.media_root else "rom-folder"

    @property
    def handheld_kind(self) -> str:
        return "ROCKNIX" if self.transport == "ssh" else "Android"

    def validate(self) -> list[str]:
        problems = []
        if not self.name.strip():
            problems.append("Name is required")
        if self.transport not in {"ssh", "usb", "adb"}:
            problems.append("Connection must be ssh, usb or adb")
        if self.is_adb:
            if not self.usb_device.strip():
                problems.append("The handheld's serial is required for adb")
            if not self.usb_storage.startswith("/"):
                problems.append("The storage for adb must be an absolute path such as /storage/1234-ABCD")
        elif self.is_usb:
            if not self.usb_device.strip():
                problems.append("USB device name is required")
            if not self.usb_storage.strip():
                problems.append("USB storage name is required")
        else:
            if not self.host.strip():
                problems.append("Address is required")
            if not 1 <= self.port <= 65535:
                problems.append("Port must be 1-65535")
            if self.auth not in {"password", "key"}:
                problems.append("Login method must be password or key")
            if self.auth == "key" and not self.key_path:
                problems.append("Key file is required for key login")
        if self.media_layout not in {"rom-folder", "esde-folder", "none"}:
            problems.append("Media layout must be rom-folder, esde-folder or none")
        if self.media_layout == "esde-folder" and not self.media_root.startswith("/"):
            problems.append("Media in ES-DE's folder needs that folder, for example /storage/emulated/0/ES-DE/downloaded_media")
        if self.mac and not re.fullmatch(r"([0-9a-f]{2}:){5}[0-9a-f]{2}", self.mac):
            problems.append("MAC address must look like 02:00:5e:00:53:22")
        if not self.rom_root.startswith("/"):
            problems.append("ROM folder on the device must be an absolute path")
        return problems


def slugify(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-") or "device"


class SecretStore(Protocol):
    def get(self, profile_id: str) -> str | None: ...
    def set(self, profile_id: str, secret: str) -> None: ...
    def delete(self, profile_id: str) -> None: ...


class KeyringSecretStore:
    """Passwords and key passphrases in the Windows Credential Manager, never in a file."""

    def get(self, profile_id: str) -> str | None:
        import keyring
        return keyring.get_password(KEYRING_SERVICE, profile_id)

    def set(self, profile_id: str, secret: str) -> None:
        import keyring
        keyring.set_password(KEYRING_SERVICE, profile_id, secret)

    def delete(self, profile_id: str) -> None:
        import keyring
        from keyring.errors import PasswordDeleteError
        try:
            keyring.delete_password(KEYRING_SERVICE, profile_id)
        except PasswordDeleteError:
            pass


class MemorySecretStore:
    def __init__(self) -> None:
        self._secrets: dict[str, str] = {}

    def get(self, profile_id: str) -> str | None:
        return self._secrets.get(profile_id)

    def set(self, profile_id: str, secret: str) -> None:
        self._secrets[profile_id] = secret

    def delete(self, profile_id: str) -> None:
        self._secrets.pop(profile_id, None)


class ProfileStore:
    """Device profiles saved as JSON; secrets go to the SecretStore, not the file."""

    def __init__(self, file: Path, secrets: SecretStore) -> None:
        self.file = file
        self.secrets = secrets

    def list_profiles(self) -> list[DeviceProfile]:
        if not self.file.is_file():
            return []
        data = json.loads(self.file.read_text(encoding="utf-8"))
        return [DeviceProfile(**item) for item in data["devices"]]

    def get(self, profile_id: str) -> DeviceProfile | None:
        return next((p for p in self.list_profiles() if p.id == profile_id), None)

    def save(self, profile: DeviceProfile, secret: str | None = None) -> None:
        problems = profile.validate()
        if problems:
            raise ValueError("; ".join(problems))
        profiles = [p for p in self.list_profiles() if p.id != profile.id]
        profiles.append(profile)
        self._write(sorted(profiles, key=lambda p: p.name.lower()))
        if secret:
            self.secrets.set(profile.id, secret)

    def delete(self, profile_id: str) -> None:
        self._write([p for p in self.list_profiles() if p.id != profile_id])
        self.secrets.delete(profile_id)

    def _write(self, profiles: list[DeviceProfile]) -> None:
        self.file.parent.mkdir(parents=True, exist_ok=True)
        temp = self.file.with_suffix(".tmp")
        temp.write_text(json.dumps({"devices": [asdict(p) for p in profiles]}, indent=2), encoding="utf-8")
        temp.replace(self.file)
