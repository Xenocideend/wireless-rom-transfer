"""Turn game filenames into plain ASCII names that are safe on the handheld's filesystem."""
import re
from pathlib import PurePosixPath

from unidecode import unidecode

DROPPED_MARKS = str.maketrans("", "", "™®©")
ILLEGAL_TO_DASH = str.maketrans({"/": "-", "\\": "-", "|": "-"})
ILLEGAL_DROPPED = str.maketrans("", "", "*?<>")
RESERVED_WINDOWS_NAMES = {
    "CON", "PRN", "AUX", "NUL",
    *(f"COM{i}" for i in range(1, 10)),
    *(f"LPT{i}" for i in range(1, 10)),
}


def scrub_stem(stem: str) -> str:
    """Closest plain-ASCII, filesystem-safe version of a name without its extension."""
    text = stem.translate(DROPPED_MARKS)
    text = unidecode(text).replace("[?]", "")
    text = re.sub(r"\s*:\s*", " - ", text)
    text = text.replace('"', "'")
    text = text.translate(ILLEGAL_TO_DASH).translate(ILLEGAL_DROPPED)
    text = re.sub(r"[\x00-\x1f\x7f]", "", text)
    text = re.sub(r"\s+", " ", text)
    text = re.sub(r"(\s*-)+\s*$", "", text)
    text = text.strip(" .")
    if text.upper() in RESERVED_WINDOWS_NAMES:
        text = f"{text}_"
    return text or "Unnamed"


def scrub_filename(filename: str) -> str:
    """Scrub a ROM filename; the extension keeps its case and only loses non-ASCII characters."""
    path = PurePosixPath(filename)
    suffix = unidecode(path.suffix).translate(ILLEGAL_DROPPED)
    return scrub_stem(path.stem) + suffix


def scrub_batch(filenames: list[str], taken: set[str] | None = None) -> dict[str, str]:
    """Map each filename to a scrubbed name unique within the batch and the taken set.

    Names compare case-insensitively because the handheld may use a case-insensitive
    filesystem. A clash gets " (2)", " (3)" and so on, in input order.
    """
    used = {name.lower() for name in (taken or set())}
    result: dict[str, str] = {}
    for original in filenames:
        candidate = scrub_filename(original)
        stem, suffix = PurePosixPath(candidate).stem, PurePosixPath(candidate).suffix
        counter = 2
        while candidate.lower() in used:
            candidate = f"{stem} ({counter}){suffix}"
            counter += 1
        used.add(candidate.lower())
        result[original] = candidate
    return result
