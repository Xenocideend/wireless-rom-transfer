"""Owns the server, the paired devices and the library scan, for the window, the setup wizard and the tray."""
import threading
from pathlib import Path

from PySide6.QtCore import QObject, Signal

from ..library_server import LibraryServer, LibraryService, PairingStore, local_addresses
from ..library_store import LibraryStore
from ..server_settings import ServerSettings, load_settings, save_settings
from ..takeover import DEVICES


class Controller(QObject):
    changed = Signal()
    request_logged = Signal(str)
    scan_progress = Signal(str)
    scan_finished = Signal(int, str)

    def __init__(self, data_dir: Path) -> None:
        super().__init__()
        self.data_dir = data_dir
        self.settings: ServerSettings = load_settings(data_dir)
        self.store = LibraryStore(data_dir, lambda: self.settings)
        self.pairing = PairingStore(data_dir / DEVICES)
        self.library = LibraryService(lambda: self.store.scans, lambda: self.settings.library_config(), self.store.fullnames)
        self.server: LibraryServer | None = None
        self.scanning = False

    def save_settings(self) -> None:
        save_settings(self.settings, self.data_dir)
        self.changed.emit()

    @property
    def running(self) -> bool:
        return bool(self.server and self.server.running)

    def start_server(self) -> str:
        """Starts the server. Returns why it couldn't, or an empty string."""
        if self.running:
            return ""
        self.server = LibraryServer(self.library, self.pairing, self.data_dir, port=self.settings.port,
                                    log=self.request_logged.emit)
        try:
            self.server.start()
        except OSError as error:
            self.server = None
            self.changed.emit()
            # Windows reports a port another program holds as 10048, or 10013 when that program holds it exclusively
            if getattr(error, "winerror", None) in (10013, 10048) or getattr(error, "errno", None) in (98, 10048):
                return (f"Port {self.settings.port} is already in use. If ROCKNIX Sync's Handheld app server is "
                        "running, stop it there, or pick another port in Settings.")
            return f"Couldn't start the server: {error}"
        self.changed.emit()
        return ""

    def stop_server(self) -> None:
        if self.server:
            self.server.stop()
            self.server = None
        self.changed.emit()

    def addresses(self) -> list[str]:
        port = self.server.port if self.server else self.settings.port
        return [f"{address}:{port}" for address in local_addresses()]

    def fingerprint(self) -> str:
        print_ = self.server.fingerprint if self.server else ""
        return " ".join(print_[i:i + 4] for i in range(0, 16, 4)) if print_ else ""

    def scan_library(self) -> bool:
        """Rescans in the background. False if a scan is already running."""
        if self.scanning:
            return False
        self.scanning = True
        self.changed.emit()

        def work() -> None:
            problem, count = "", 0
            try:
                count = self.store.scan(self.scan_progress.emit)
            except Exception as error:
                problem = str(error)
            self.scanning = False
            self.scan_finished.emit(count, problem)
            self.changed.emit()

        threading.Thread(target=work, daemon=True).start()
        return True

    def shutdown(self) -> None:
        self.stop_server()
