"""Point .cue, .gdi and .m3u files at the scrubbed names of the files they list."""
import re
from typing import Callable

CUE_LINE = re.compile(r'^(\s*FILE\s+)(?:"([^"]+)"|(\S+))(.*)$', re.IGNORECASE | re.DOTALL)
GDI_LINE = re.compile(r'^(\s*\d+\s+\d+\s+\d+\s+\d+\s+)(?:"([^"]+)"|(\S+))(.*)$', re.DOTALL)


def _decode(data: bytes) -> tuple[str, str]:
    first_choice = "utf-8-sig" if data.startswith(b"\xef\xbb\xbf") else "utf-8"
    for encoding in (first_choice, "latin-1"):
        try:
            return data.decode(encoding), encoding
        except UnicodeDecodeError:
            continue
    raise AssertionError("latin-1 decodes any byte string")


def _quoted(name: str, was_quoted: bool) -> str:
    return f'"{name}"' if was_quoted or " " in name else name


def rewrite_index(data: bytes, suffix: str, resolve: Callable[[str], str | None]) -> bytes:
    """Rewrite the file references in an index file.

    resolve gets each reference as written and returns the new reference, or None to leave it.
    Line endings, quoting and any trailing text on a line are kept.
    """
    text, encoding = _decode(data)
    suffix = suffix.lower()
    out = []
    for line in text.splitlines(keepends=True):
        body = line.rstrip("\r\n")
        ending = line[len(body):]
        if suffix == ".m3u":
            reference = body.strip()
            new = resolve(reference) if reference and not reference.startswith("#") else None
            out.append(body.replace(reference, new, 1) + ending if new else line)
            continue
        match = (CUE_LINE if suffix == ".cue" else GDI_LINE).match(body)
        if not match:
            out.append(line)
            continue
        reference = match.group(2) or match.group(3)
        new = resolve(reference)
        if new is None:
            out.append(line)
            continue
        out.append(f"{match.group(1)}{_quoted(new, match.group(2) is not None)}{match.group(4)}{ending}")
    return "".join(out).encode(encoding)
