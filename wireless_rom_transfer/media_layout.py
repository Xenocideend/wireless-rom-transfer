"""How ROCKNIX's EmulationStation keeps media: images, videos and manuals beside the ROMs.

The mapping below was checked by comparing file hashes between the ES-DE media library and a
scraped RP5: each ES-DE folder on the left is the same file as the device file with that suffix.
"""
import posixpath
import re
from collections import Counter

from .gamelist import escape_xml
from .library_scanner import SystemScan

# ES-DE media folder -> (folder next to the ROMs, file suffix, gamelist tag)
ROCKNIX_MEDIA = {
    "screenshots": ("images", "image", "image"),
    "covers": ("images", "thumb", "thumbnail"),
    "marquees": ("images", "marquee", "marquee"),
    "fanart": ("images", "fanart", "fanart"),
    "titlescreens": ("images", "titleshot", "titleshot"),
    "physicalmedia": ("images", "cartridge", "cartridge"),
    "backcovers": ("images", "boxback", "boxback"),
    "miximages": ("images", "mix", "mix"),
    "videos": ("videos", "video", "video"),
    "manuals": ("manuals", "manual", "manual"),
}
MEDIA_FOLDERS = {folder for folder, _suffix, _tag in ROCKNIX_MEDIA.values()}
TYPE_BY_FOLDER_AND_SUFFIX = {(folder, suffix): kind for kind, (folder, suffix, _tag) in ROCKNIX_MEDIA.items()}
MEDIA_TAGS = [tag for _folder, _suffix, tag in ROCKNIX_MEDIA.values()]


def device_media_name(stem: str, kind: str, extension: str) -> tuple[str, str] | None:
    """(folder, file name) for a game's media of one ES-DE kind, or None if the device has no use for it."""
    entry = ROCKNIX_MEDIA.get(kind)
    if entry is None:
        return None
    folder, suffix, _tag = entry
    return folder, f"{stem}-{suffix}{extension}"


def media_kind_of(folder: str, file_name: str) -> tuple[str, str] | None:
    """(ES-DE kind, game stem) for a device media file such as images/Game (USA)-thumb.png, else None."""
    stem, _, suffix = posixpath.splitext(file_name)[0].rpartition("-")
    kind = TYPE_BY_FOLDER_AND_SUFFIX.get((folder, suffix))
    return (kind, stem) if kind and stem else None


def duplicated_media_stems(scan: SystemScan, path_plan: dict[str, str]) -> set[str]:
    """Lowercased stems shared by more than one game. Device media sits in one flat folder, so they would clash."""
    stems = Counter(posixpath.splitext(posixpath.basename(path_plan[g.rel_path]))[0].lower() for g in scan.games)
    return {stem for stem, count in stems.items() if count > 1}


def with_media_tags(entry_raw: str | None, path: str, name: str, tags: dict[str, str]) -> str:
    """The gamelist entry with media tags set. Builds a small entry if the game had no metadata."""
    if entry_raw is None:
        entry_raw = f"<game>\n\t\t<path>./{escape_xml(path)}</path>\n\t\t<name>{escape_xml(name)}</name>\n\t</game>"
    for tag in MEDIA_TAGS:
        entry_raw = re.sub(rf"[ \t]*<{tag}>.*?</{tag}>\r?\n?", "", entry_raw, flags=re.DOTALL)
    lines = "".join(f"\t\t<{tag}>{escape_xml(value)}</{tag}>\n" for tag, value in tags.items())
    head, closing, _tail = entry_raw.rpartition("</game>")
    head = head.rstrip("\t ")
    if not head.endswith("\n"):
        head += "\n"
    return head + lines + "\t" + closing


__all__ = [
    "ROCKNIX_MEDIA", "MEDIA_FOLDERS", "device_media_name", "media_kind_of", "duplicated_media_stems",
    "with_media_tags",
]
