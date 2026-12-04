"""Add or replace <game> entries in a device gamelist, leaving the rest of the file as it is."""
import re

from .gamelist import GAME_BLOCK, parse_gamelist

EMPTY_GAMELIST = '<?xml version="1.0"?>\n<gameList>\n</gameList>\n'


def _path_key(raw_entry: str) -> str:
    return parse_gamelist(raw_entry)[0].path.lower()


def merge_entries(existing: str | None, new_entries: list[str]) -> str:
    """Return the gamelist text with each new entry added, or replacing the entry for the same path."""
    text = existing if existing and "</gameList>" in existing else EMPTY_GAMELIST
    pending = {_path_key(raw): raw for raw in new_entries}
    pieces, cursor = [], 0
    for block in GAME_BLOCK.finditer(text):
        replacement = pending.pop(_path_key(block.group(0)), None) if "<path>" in block.group(0) else None
        if replacement is not None:
            pieces.append(text[cursor:block.start()])
            pieces.append(replacement)
            cursor = block.end()
    pieces.append(text[cursor:])
    merged = "".join(pieces)
    if pending:
        close = merged.rindex("</gameList>")
        lead = "" if re.search(r"\n[ \t]*$", merged[:close]) else "\n"
        added = "".join(f"\t{raw}\n" for raw in pending.values())
        merged = merged[:close] + lead + added + merged[close:]
    return merged


def remove_entries(existing: str, paths: list[str]) -> str:
    """The gamelist text without the entries for these paths (matched ignoring case and a leading ./)."""
    wanted = {p.replace("\\", "/").removeprefix("./").lower() for p in paths}
    pieces, cursor = [], 0
    for block in GAME_BLOCK.finditer(existing):
        if "<path>" in block.group(0) and _path_key(block.group(0)) in wanted:
            start = block.start()
            while start > cursor and existing[start - 1] in " \t":
                start -= 1
            end = block.end()
            if existing[end:end + 2] == "\r\n":
                end += 2
            elif existing[end:end + 1] == "\n":
                end += 1
            pieces.append(existing[cursor:start])
            cursor = end
    pieces.append(existing[cursor:])
    return "".join(pieces)
