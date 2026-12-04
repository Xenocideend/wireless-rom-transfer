"""Work out, without touching the device, exactly what sending a game would copy and where."""
import posixpath
from dataclasses import dataclass, field
from pathlib import Path

from .device_naming import INDEX_SUFFIXES
from .device_profiles import DeviceProfile
from .gamelist import rewrite_path
from .index_rewrite import rewrite_index
from .library_scanner import Game, LibraryConfig
from .media_layout import ROCKNIX_MEDIA, device_media_name, with_media_tags


@dataclass
class FileOp:
    remote_path: str
    size: int
    kind: str
    local_path: Path | None = None
    data: bytes | None = None


@dataclass
class GamePlan:
    game: Game
    device_rel: str
    ops: list[FileOp]
    gamelist_entry: str | None
    warnings: list[str] = field(default_factory=list)
    renames: list[tuple[str, str]] = field(default_factory=list)

    @property
    def total_bytes(self) -> int:
        return sum(op.size for op in self.ops)


def build_game_plan(
    config: LibraryConfig,
    profile: DeviceProfile,
    game: Game,
    path_plan: dict[str, str],
    shared_stems: set[str] = frozenset(),
) -> GamePlan:
    """path_plan comes from plan_device_paths for the game's system; shared_stems from duplicated_media_stems."""
    system_dir = config.roms_dir / game.system
    remote_system = posixpath.join(profile.rom_root, game.system)
    device_rel = path_plan[game.rel_path]
    ops: list[FileOp] = []
    warnings: list[str] = []
    renames = [
        (path, path_plan[path]) for path in [game.rel_path, *game.companions] if path_plan[path] != path
    ]

    if game.is_folder:
        folder = system_dir / game.rel_path
        for file in sorted(p for p in folder.rglob("*") if p.is_file()):
            inner = file.relative_to(folder).as_posix()
            ops.append(FileOp(
                posixpath.join(remote_system, device_rel, inner), file.stat().st_size, "rom", file,
            ))
    else:
        for library_path in [game.rel_path, *game.companions]:
            device_path = path_plan[library_path]
            remote = posixpath.join(remote_system, device_path)
            local = system_dir / library_path
            kind = "rom" if library_path == game.rel_path else "disc"
            if posixpath.splitext(library_path)[1].lower() in INDEX_SUFFIXES:
                data = rewrite_index(
                    local.read_bytes(), posixpath.splitext(library_path)[1],
                    _reference_resolver(library_path, device_path, path_plan, warnings),
                )
                ops.append(FileOp(remote, len(data), kind, data=data))
            else:
                ops.append(FileOp(remote, local.stat().st_size, kind, local))

    layout = profile.effective_media_layout
    entry = rewrite_path(game.metadata, device_rel) if game.metadata else None
    if layout == "esde-folder":
        stem = posixpath.splitext(device_rel)[0]
        for media_type, relative in sorted(game.media.items()):
            local = config.media_dir / relative
            extension = posixpath.splitext(relative)[1]
            ops.append(FileOp(
                posixpath.join(profile.media_root, game.system, media_type, stem + extension),
                local.stat().st_size, "media", local,
            ))
    elif layout == "rom-folder" and game.media:
        stem = posixpath.splitext(posixpath.basename(device_rel))[0]
        if stem.lower() in shared_stems:
            warnings.append("Another game has the same name in a different folder, so media was not sent")
        else:
            tags = {}
            for media_type, relative in sorted(game.media.items()):
                named = device_media_name(stem, media_type, posixpath.splitext(relative)[1])
                if named is None:
                    continue
                folder, file_name = named
                local = config.media_dir / relative
                ops.append(FileOp(posixpath.join(remote_system, folder, file_name), local.stat().st_size, "media", local))
                tags[ROCKNIX_MEDIA[media_type][2]] = f"./{folder}/{file_name}"
            if tags:
                entry = with_media_tags(entry, device_rel, game.display_name, tags)
    elif game.media:
        warnings.append("This device is set not to receive media, so media was not sent")

    return GamePlan(game, device_rel, ops, entry, warnings, renames)


def _reference_resolver(library_path, device_path, path_plan, warnings):
    library_dir, device_dir = posixpath.dirname(library_path), posixpath.dirname(device_path)

    def resolve(reference: str) -> str | None:
        target = posixpath.normpath(posixpath.join(library_dir, reference.replace("\\", "/")))
        if target not in path_plan:
            warnings.append(f"{posixpath.basename(library_path)} lists {reference}, which is not in the library")
            return None
        return posixpath.relpath(path_plan[target], device_dir or ".")

    return resolve
