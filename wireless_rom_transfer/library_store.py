"""The scanned library the server shows, kept on disk so a restart doesn't need a full rescan."""
import pickle
import threading
import time
from pathlib import Path
from typing import Callable

from .esde_systems import System, load_systems
from .library_scanner import SystemScan, scan_system
from .server_settings import ServerSettings

CACHE_VERSION = 1


class LibraryStore:
    def __init__(self, data_dir: Path, settings: Callable[[], ServerSettings]) -> None:
        self.data_dir = data_dir
        self.settings = settings
        self.scans: dict[str, SystemScan] = {}
        self.scanned_at = 0.0
        self._scan_lock = threading.Lock()
        self.load()

    @property
    def cache_file(self) -> Path:
        return self.data_dir / "library-cache.pickle"

    def load(self) -> None:
        if not self.cache_file.is_file():
            return
        try:
            version, scanned_at, scans = pickle.loads(self.cache_file.read_bytes())
        except Exception:
            return
        if version == CACHE_VERSION:
            self.scans, self.scanned_at = scans, scanned_at

    def _save(self) -> None:
        self.data_dir.mkdir(parents=True, exist_ok=True)
        temp = self.cache_file.with_suffix(".tmp")
        temp.write_bytes(pickle.dumps((CACHE_VERSION, self.scanned_at, self.scans)))
        temp.replace(self.cache_file)

    def systems(self) -> dict[str, System]:
        return load_systems(*(Path(p) for p in self.settings().systems_files))

    def fullnames(self) -> dict[str, str]:
        return {name: system.fullname for name, system in self.systems().items()}

    def game_count(self) -> int:
        return sum(len(scan.games) for scan in self.scans.values())

    def scan(self, report: Callable[[str], None] = lambda _line: None) -> int:
        """Rescans every system with a folder under the ROM folder. Returns the number of games found."""
        with self._scan_lock:
            config, systems = self.settings().library_config(), self.systems()
            names = sorted(n for n in systems if (config.roms_dir / n).is_dir())
            scans = {}
            for index, name in enumerate(names, 1):
                report(f"Scanning {systems[name].fullname} ({index} of {len(names)})")
                scans[name] = scan_system(config, systems[name])
            # one swap, so the server never sees a half-finished library
            self.scans, self.scanned_at = scans, time.time()
            self._save()
            return self.game_count()
