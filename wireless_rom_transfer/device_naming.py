"""Where each library game lands on the handheld, after scrubbing names."""
import posixpath

from .library_scanner import SystemScan
from .name_scrubber import scrub_batch, scrub_stem

INDEX_SUFFIXES = {".cue", ".m3u", ".gdi"}


def plan_device_paths(scan: SystemScan) -> dict[str, str]:
    """Map every library path (games and their disc files) to its scrubbed path on the device.

    Depends only on the library, never on what is already on the device, so the same game always
    gets the same name. Clashes are numbered per folder in sorted order.
    """
    library_paths = sorted({g.rel_path for g in scan.games} | {c for g in scan.games for c in g.companions})
    by_folder: dict[str, list[str]] = {}
    for path in library_paths:
        by_folder.setdefault(posixpath.dirname(path), []).append(path)

    folder_names: dict[str, str] = {"": ""}

    def device_folder(folder: str) -> str:
        if folder not in folder_names:
            parent = device_folder(posixpath.dirname(folder))
            folder_names[folder] = posixpath.join(parent, scrub_stem(posixpath.basename(folder)))
        return folder_names[folder]

    plan: dict[str, str] = {}
    for folder, paths in by_folder.items():
        scrubbed = scrub_batch([posixpath.basename(p) for p in paths])
        for path in paths:
            plan[path] = posixpath.join(device_folder(folder), scrubbed[posixpath.basename(path)])
    return plan
