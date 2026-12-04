"""Decide whether each library game is on a handheld, using its manifest."""
import posixpath
from dataclasses import dataclass
from enum import Enum

from .device_manifest import DeviceManifest
from .device_naming import INDEX_SUFFIXES, plan_device_paths
from .library_scanner import Game, SystemScan


class DeviceStatus(Enum):
    ON_DEVICE = "On handheld"
    SIZE_DIFFERS = "On handheld, size differs"
    INCOMPLETE = "Missing disc files"
    NOT_ON_DEVICE = "Not on handheld"


@dataclass(frozen=True)
class GameStatus:
    status: DeviceStatus
    device_path: str
    has_device_metadata: bool
    device_media_types: tuple[str, ...]


def _sizes_by_lowercase_path(files: dict[str, int]) -> dict[str, int]:
    return {path.lower(): size for path, size in files.items()}


def _file_matches(device_files: dict[str, int], device_path: str, library_size: int) -> str:
    """'ok', 'size' or 'missing'. Index files (.cue/.m3u/.gdi) are rewritten on transfer, so only presence counts."""
    device_size = device_files.get(device_path.lower())
    if device_size is None:
        return "missing"
    if posixpath.splitext(device_path)[1].lower() in INDEX_SUFFIXES or device_size == library_size:
        return "ok"
    return "size"


def game_statuses(scan: SystemScan, manifest: DeviceManifest) -> dict[str, GameStatus]:
    """Status per game, keyed by the game's library rel_path."""
    plan = plan_device_paths(scan)
    device_files = _sizes_by_lowercase_path(manifest.roms.get(scan.system, {}))
    media_types_by_stem: dict[str, list[str]] = {}
    for key in manifest.media.get(scan.system, {}):
        media_type, stem = key.split("|", 1)
        media_types_by_stem.setdefault(stem.lower(), []).append(media_type)
    listed = {path.lower() for path in manifest.gamelist.get(scan.system, {})}
    result: dict[str, GameStatus] = {}
    for game in scan.games:
        device_path = plan[game.rel_path]
        if game.is_folder:
            prefix = device_path.lower() + "/"
            on_device = sum(size for path, size in device_files.items() if path.startswith(prefix))
            verdict = "missing" if not on_device else ("ok" if on_device == game.size else "size")
            parts = [verdict]
        else:
            parts = [_file_matches(device_files, plan[game.rel_path], game.size)] + [
                _file_matches(device_files, plan[c], size) for c, size in game.companion_sizes.items()
            ]
        if parts[0] == "missing":
            status = DeviceStatus.NOT_ON_DEVICE
        elif "missing" in parts:
            status = DeviceStatus.INCOMPLETE
        elif "size" in parts:
            status = DeviceStatus.SIZE_DIFFERS
        else:
            status = DeviceStatus.ON_DEVICE
        stem = posixpath.splitext(device_path)[0].lower()
        flat_stem = posixpath.basename(stem)
        media_types = tuple(sorted(set(media_types_by_stem.get(stem, [])) | set(media_types_by_stem.get(flat_stem, []))))
        result[game.rel_path] = GameStatus(status, device_path, device_path.lower() in listed, media_types)
    return result
