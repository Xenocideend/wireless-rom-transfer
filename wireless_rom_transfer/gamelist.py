"""Read ES-DE gamelist.xml files as text.

Some gamelists carry a second top-level element (<alternativeEmulator>), which is not valid XML
but is valid for ES-DE, so the file is matched with regexes and never parsed as a document.
"""
import re
from dataclasses import dataclass
from pathlib import Path

GAME_BLOCK = re.compile(r"<game>(?:(?!</game>).)*?</game>", re.DOTALL)
FIELD = re.compile(r"<(\w+)>(.*?)</\1>|<(\w+)\s*/>", re.DOTALL)


@dataclass(frozen=True)
class GameEntry:
    path: str
    fields: dict[str, str]
    raw: str


def escape_xml(text: str) -> str:
    """Escape the way ES-DE does: & < > only, never quotes."""
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def unescape_xml(text: str) -> str:
    return (
        text.replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", '"').replace("&apos;", "'").replace("&#39;", "'")
        .replace("&amp;", "&")
    )


def read_gamelist(gamelist_file: Path) -> list[GameEntry]:
    """All <game> entries in a gamelist, with the path normalised to forward slashes, no './'."""
    return parse_gamelist(gamelist_file.read_text(encoding="utf-8-sig"))


def parse_gamelist(text: str) -> list[GameEntry]:
    text = text.lstrip("﻿")
    entries = []
    for block in GAME_BLOCK.finditer(text):
        raw = block.group(0)
        inner = raw[len("<game>"):-len("</game>")]
        fields = {}
        for match in FIELD.finditer(inner):
            if match.group(1):
                fields[match.group(1)] = unescape_xml(match.group(2))
            else:
                fields[match.group(3)] = ""
        path = fields.get("path", "").replace("\\", "/")
        if path.startswith("./"):
            path = path[2:]
        if path:
            entries.append(GameEntry(path, fields, raw))
    return entries


def rewrite_path(entry: GameEntry, new_relative_path: str) -> str:
    """The entry's raw XML with <path> pointed at a new file, everything else untouched."""
    new_tag = f"<path>./{escape_xml(new_relative_path)}</path>"
    return re.sub(r"<path>.*?</path>", lambda _: new_tag, entry.raw, count=1, flags=re.DOTALL)
