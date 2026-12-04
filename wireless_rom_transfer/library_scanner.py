"""Scan the ROM library: which games exist, their metadata, media and companion files."""
import json
import os
import posixpath
import re
from dataclasses import dataclass, field
from pathlib import Path

from .esde_systems import System
from .gamelist import GameEntry, read_gamelist

JUNK_FILES = {"gamelist.xml", "thumbs.db", "desktop.ini", ".ds_store"}
JUNK_DIRS = {"media", "images", "videos", ".git", "$recycle.bin"}
CUE_FILE_LINE = re.compile(r'^\s*FILE\s+(?:"([^"]+)"|(\S+))', re.IGNORECASE)
GDI_FILE_LINE = re.compile(r'^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+))')
# Written by the ROM organizer into arcade folders:
#   {"needs": {"set": ["parent, bios or device set", ...]}, "support_only": ["bios or device set", ...]}
# MAME and FBNeo only boot a game when those zips sit beside it. A parent a clone
# needs is still a game, so only support_only sets leave the game list.
SUPPORT_FILE = "support-sets.json"


@dataclass(frozen=True)
class LibraryConfig:
    roms_dir: Path
    esde_home: Path
    media_dir: Path
    excluded_folders: tuple[Path, ...] = ()


def is_inside(path: Path, folder: Path) -> bool:
    """True if path, with links resolved, is folder or something under it."""
    resolved, root = os.path.normcase(os.path.realpath(path)), os.path.normcase(os.path.realpath(folder))
    return resolved == root or resolved.startswith(root.rstrip("\\/") + os.sep)


def excluded_folder_holding(path: Path, excluded_folders: tuple[Path, ...]) -> Path | None:
    return next((folder for folder in excluded_folders if is_inside(path, folder)), None)


@dataclass
class Game:
    system: str
    rel_path: str
    is_folder: bool
    size: int
    metadata: GameEntry | None = None
    media: dict[str, str] = field(default_factory=dict)
    companions: list[str] = field(default_factory=list)
    companion_sizes: dict[str, int] = field(default_factory=dict)

    @property
    def display_name(self) -> str:
        if self.metadata and self.metadata.fields.get("name"):
            return self.metadata.fields["name"]
        return Path(self.rel_path).stem


@dataclass
class SystemScan:
    system: str
    games: list[Game]
    orphan_entries: list[GameEntry]
    skipped_files: int


def _is_game_name(name: str, extensions: frozenset[str]) -> bool:
    return Path(name).suffix.lower() in extensions


def _companions_of(game_file: Path, rel_dir: str) -> list[str]:
    """Files a .cue, .gdi or .m3u points at, relative to the system folder, that exist on disk."""
    suffix = game_file.suffix.lower()
    if suffix not in {".cue", ".gdi", ".m3u"}:
        return []
    try:
        lines = game_file.read_text(encoding="utf-8-sig", errors="replace").splitlines()
    except OSError:
        return []
    found = []
    for line in lines:
        if suffix == ".m3u":
            target = line.strip()
            if not target or target.startswith("#"):
                continue
        else:
            pattern = CUE_FILE_LINE if suffix == ".cue" else GDI_FILE_LINE
            match = pattern.match(line)
            if not match:
                continue
            target = match.group(1) or match.group(2)
        target = target.replace("\\", "/")
        if (game_file.parent / target).is_file():
            found.append(posixpath.normpath(posixpath.join(rel_dir, target)))
    return found


def load_support_sets(system_dir: Path) -> tuple[dict[str, list[str]], set[str]]:
    """What each arcade game needs beside it, and which of those are not games, from support-sets.json."""
    try:
        data = json.loads((system_dir / SUPPORT_FILE).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}, set()
    if not isinstance(data, dict) or not isinstance(data.get("needs"), dict):
        return {}, set()
    needs = {str(k).lower(): [str(s).lower() for s in v] for k, v in data["needs"].items() if isinstance(v, list)}
    return needs, {str(s).lower() for s in data.get("support_only", [])}


def _support_of(game_file: Path, rel_dir: str, support: dict[str, list[str]]) -> list[str]:
    """Support zips this game needs that exist beside it, then everything in its own same-named folder (CHDs)."""
    found = []
    for name in support.get(game_file.stem.lower(), []):
        candidate = game_file.parent / (name + game_file.suffix)
        if candidate.is_file():
            found.append(posixpath.join(rel_dir, candidate.name))
    own_folder = game_file.parent / game_file.stem
    if own_folder.is_dir():
        for file in sorted((p for p in own_folder.rglob("*") if p.is_file()), key=lambda p: p.as_posix().lower()):
            found.append(posixpath.join(rel_dir, file.relative_to(game_file.parent).as_posix()))
    return found


def _folder_size(folder: Path) -> int:
    return sum(p.stat().st_size for p in folder.rglob("*") if p.is_file())


def index_media(media_dir: Path, system: str) -> dict[str, dict[str, str]]:
    """Map path-with-stem-no-extension to {media type: file relative to media_dir}."""
    index: dict[str, dict[str, str]] = {}
    system_media = media_dir / system
    if not system_media.is_dir():
        return index
    for type_dir in system_media.iterdir():
        if not type_dir.is_dir():
            continue
        for media_file in type_dir.rglob("*"):
            if media_file.is_file():
                stem_path = media_file.relative_to(type_dir).with_suffix("").as_posix()
                index.setdefault(stem_path, {})[type_dir.name] = media_file.relative_to(media_dir).as_posix()
    return index


def scan_system(config: LibraryConfig, system: System) -> SystemScan:
    """Scan one system folder under roms_dir. Links that lead outside roms_dir, or into an excluded folder, are not followed."""
    for protected in (config.roms_dir, config.media_dir):
        held_by = excluded_folder_holding(protected, config.excluded_folders)
        if held_by:
            raise ValueError(f"{protected} is inside {held_by}, which is set never to be scanned")
    system_dir = config.roms_dir / system.name
    gamelist_file = config.esde_home / "gamelists" / system.name / "gamelist.xml"
    entries = {e.path: e for e in read_gamelist(gamelist_file)} if gamelist_file.is_file() else {}
    media = index_media(config.media_dir, system.name)

    games: dict[str, Game] = {}
    skipped = 0
    support, support_only = load_support_sets(system_dir)
    support_files: set[str] = set()

    def walk(folder: Path, rel_dir: str) -> None:
        nonlocal skipped
        items = sorted(folder.iterdir(), key=lambda p: p.name.lower())
        game_stems = {p.stem.lower() for p in items if p.is_file() and _is_game_name(p.name, system.extensions)}
        for item in items:
            rel = f"{rel_dir}/{item.name}" if rel_dir else item.name
            if item.is_dir():
                if item.name.lower() in JUNK_DIRS:
                    continue
                if item.name.lower() in game_stems and not _is_game_name(item.name, system.extensions):
                    continue
                if not is_inside(item, config.roms_dir) or excluded_folder_holding(item, config.excluded_folders):
                    skipped += 1
                    continue
                if _is_game_name(item.name, system.extensions):
                    games[rel] = Game(system.name, rel, True, _folder_size(item))
                else:
                    walk(item, rel)
            elif item.name.lower() in JUNK_FILES or not _is_game_name(item.name, system.extensions):
                skipped += 1
            else:
                needed = _support_of(item, rel_dir, support)
                support_files.update(needed)
                games[rel] = Game(
                    system.name, rel, False, item.stat().st_size,
                    companions=_companions_of(item, rel_dir) + needed,
                )

    if system_dir.is_dir():
        walk(system_dir, "")

    owned_by_other = {
        c for g in games.values() for c in g.companions
        if c not in support_files or posixpath.splitext(posixpath.basename(c))[0].lower() in support_only
    }
    for rel in owned_by_other & games.keys():
        del games[rel]

    for rel, game in games.items():
        game.metadata = entries.get(rel)
        game.companion_sizes = {c: (system_dir / c).stat().st_size for c in game.companions}
        game.media = dict(media.get(Path(rel).with_suffix("").as_posix(), {}))
    orphans = [e for path, e in entries.items() if path not in games and path not in owned_by_other]
    return SystemScan(system.name, list(games.values()), orphans, skipped)


def scan_library(config: LibraryConfig, systems: dict[str, System]) -> dict[str, SystemScan]:
    """Scan every system that has a folder under the ROM directory."""
    return {
        name: scan_system(config, system)
        for name, system in systems.items()
        if (config.roms_dir / name).is_dir()
    }
