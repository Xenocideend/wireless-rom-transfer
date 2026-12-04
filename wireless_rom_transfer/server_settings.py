"""The server app's settings, saved as JSON in its data folder."""
import json
from dataclasses import asdict, dataclass, field, fields
from pathlib import Path

from .library_scanner import LibraryConfig, excluded_folder_holding
from .library_server import DEFAULT_PORT


@dataclass
class ServerSettings:
    roms_dir: str = ""
    esde_home: str = ""
    media_dir: str = ""
    systems_files: list[str] = field(default_factory=list)
    never_scan_folders: list[str] = field(default_factory=list)
    port: int = DEFAULT_PORT
    start_server_on_open: bool = True
    setup_done: bool = False

    def library_config(self) -> LibraryConfig:
        return LibraryConfig(
            Path(self.roms_dir), Path(self.esde_home), Path(self.media_dir),
            tuple(Path(p) for p in self.never_scan_folders),
        )

    def folder_problems(self) -> list[str]:
        """Why the library can't be served as set, or an empty list when it can."""
        problems = []
        if not self.roms_dir or not Path(self.roms_dir).is_dir():
            problems.append("The ROM folder doesn't exist.")
        if not self.esde_home or not Path(self.esde_home).is_dir():
            problems.append("The ES-DE folder doesn't exist.")
        if not any(Path(f).is_file() for f in self.systems_files):
            problems.append("No ES-DE systems file (es_systems.xml) was found, so no game types are known.")
        if self.roms_dir and self.esde_home:
            config = self.library_config()
            for label, path in (("ROM folder", config.roms_dir), ("Media folder", config.media_dir)):
                held_by = excluded_folder_holding(path, config.excluded_folders)
                if held_by:
                    problems.append(f"{label} {path} is inside {held_by}, which is set never to be scanned.")
        return problems


def load_settings(data_dir: Path) -> ServerSettings:
    file = data_dir / "settings.json"
    if not file.is_file():
        return ServerSettings()
    saved = json.loads(file.read_text(encoding="utf-8"))
    known = {f.name for f in fields(ServerSettings)}
    return ServerSettings(**{k: v for k, v in saved.items() if k in known})


def save_settings(settings: ServerSettings, data_dir: Path) -> None:
    data_dir.mkdir(parents=True, exist_ok=True)
    temp = data_dir / "settings.json.tmp"
    temp.write_text(json.dumps(asdict(settings), indent=2), encoding="utf-8")
    temp.replace(data_dir / "settings.json")
