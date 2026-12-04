"""A snapshot of what is on a handheld, built by listing it over SFTP."""
import json
import posixpath
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Collection, Protocol

from .device_profiles import DeviceProfile
from .gamelist import parse_gamelist
from .media_layout import media_kind_of


@dataclass(frozen=True)
class RemoteEntry:
    name: str
    size: int
    is_dir: bool


class RemoteFs(Protocol):
    def listdir(self, path: str) -> list[RemoteEntry]: ...
    def read_text(self, path: str) -> str | None: ...


class SftpRemoteFs:
    def __init__(self, sftp) -> None:
        self.sftp = sftp

    def listdir(self, path: str) -> list[RemoteEntry]:
        import stat
        try:
            attrs = self.sftp.listdir_attr(path)
        except OSError:
            return []
        return [RemoteEntry(a.filename, a.st_size or 0, stat.S_ISDIR(a.st_mode)) for a in attrs]

    def read_text(self, path: str) -> str | None:
        try:
            with self.sftp.open(path, "r") as handle:
                return handle.read().decode("utf-8", errors="replace")
        except OSError:
            return None


@dataclass
class DeviceManifest:
    device_id: str
    scanned_at: str
    roms: dict[str, dict[str, int]] = field(default_factory=dict)
    media: dict[str, dict[str, int]] = field(default_factory=dict)
    gamelist: dict[str, dict[str, str]] = field(default_factory=dict)
    bios_scanned_at: str = ""

    @property
    def rom_file_count(self) -> int:
        return sum(len(files) for files in self.roms.values())


def walk_remote_files(fs: RemoteFs, root: str) -> dict[str, int]:
    """Every file under root as {path relative to root: size}."""
    files: dict[str, int] = {}
    pending = [""]
    while pending:
        folder = pending.pop()
        for entry in fs.listdir(posixpath.join(root, folder) if folder else root):
            rel = posixpath.join(folder, entry.name) if folder else entry.name
            if entry.is_dir:
                pending.append(rel)
            else:
                files[rel] = entry.size
    return files


def _media_beside_roms(files: dict[str, int]) -> dict[str, int]:
    """Media found in a system's images/videos/manuals folders as {'kind|game stem': size}."""
    media = {}
    for rel, size in files.items():
        folder, _, file_name = rel.partition("/")
        found = media_kind_of(folder, file_name) if "/" not in file_name else None
        if found:
            kind, stem = found
            media[f"{kind}|{stem}"] = size
    return media


def build_manifest(
    fs: RemoteFs,
    profile: DeviceProfile,
    progress: Callable[[str], None] | None = None,
    only_systems: Collection[str] | None = None,
) -> DeviceManifest:
    """List the handheld. only_systems limits the walk to those system folders (a USB handheld is slow to list)."""
    manifest = DeviceManifest(profile.id, datetime.now(timezone.utc).isoformat(timespec="seconds"))
    systems = sorted(e.name for e in fs.listdir(profile.rom_root) if e.is_dir and (only_systems is None or e.name in only_systems))
    for system in systems:
        if progress:
            progress(system)
        manifest.roms[system] = walk_remote_files(fs, posixpath.join(profile.rom_root, system))
        if profile.effective_media_layout == "rom-folder":
            manifest.media[system] = _media_beside_roms(manifest.roms[system])
        elif profile.effective_media_layout == "esde-folder":
            media_files = walk_remote_files(fs, posixpath.join(profile.media_root, system))
            manifest.media[system] = {
                f"{media_type}|{posixpath.splitext(rest)[0]}": size
                for rel, size in media_files.items()
                for media_type, _, rest in [rel.partition("/")] if rest
            }
        text = fs.read_text(profile.gamelist_file(system))
        if text:
            manifest.gamelist[system] = {e.path: e.fields.get("name", "") for e in parse_gamelist(text)}
    return manifest


def save_manifest(manifest: DeviceManifest, file: Path) -> None:
    file.parent.mkdir(parents=True, exist_ok=True)
    temp = file.with_suffix(".tmp")
    temp.write_text(json.dumps(manifest.__dict__), encoding="utf-8")
    temp.replace(file)


def load_manifest(file: Path) -> DeviceManifest | None:
    if not file.is_file():
        return None
    return DeviceManifest(**json.loads(file.read_text(encoding="utf-8")))
