"""First-run setup: the library folders, the network, a first library scan, and pairing a handheld."""
from PySide6.QtCore import QTimer, Qt
from PySide6.QtWidgets import (
    QCheckBox, QFileDialog, QFormLayout, QHBoxLayout, QLabel, QLineEdit, QPlainTextEdit, QPushButton, QSpinBox,
    QVBoxLayout, QWidget, QWizard, QWizardPage,
)

from ..esde_finder import find_esde
from ..takeover import Takeover
from .. import windows_integration as windows
from .controller import Controller


def _label(text: str) -> QLabel:
    label = QLabel(text)
    label.setWordWrap(True)
    return label


class WelcomePage(QWizardPage):
    def __init__(self, takeover: Takeover) -> None:
        super().__init__()
        self.setTitle("Wireless ROM Transfer Tool")
        layout = QVBoxLayout(self)
        layout.addWidget(_label(
            "This app shares the ROM library on this PC with your Android handhelds over Wi-Fi. On the handheld, "
            "the Wireless ROM Transfer Tool app browses the library and downloads games, with their pictures, videos "
            "and ES-DE game list entries.\n\n"
            "Setup takes four short steps: where your library is, the network, a first scan of the library, and "
            "pairing a handheld."))
        if takeover:
            took = []
            if "library-server-cert.pem" in takeover.copied:
                took.append("its certificate")
            if any(name.endswith("devices.json") for name in takeover.copied):
                took.append("its paired handhelds")
            if takeover.folders_found:
                took.append("its library folders")
            layout.addWidget(_label(
                "Found ROCKNIX Sync's handheld server and took over " + ", ".join(took) + ". ROCKNIX Sync's own "
                "files weren't changed."))
        layout.addStretch()


class FoldersPage(QWizardPage):
    def __init__(self, controller: Controller) -> None:
        super().__init__()
        self.controller = controller
        self.setTitle("Where your library is")
        self.setSubTitle("ES-DE's folders. They're filled in when ES-DE can be found on this PC.")
        self.roms = QLineEdit()
        self.esde = QLineEdit()
        self.media = QLineEdit()
        self.systems = QPlainTextEdit()
        self.systems.setMaximumHeight(70)
        self.problems = _label("")
        self.problems.setStyleSheet("color: #E65100;")
        find = QPushButton("Find ES-DE automatically")
        find.clicked.connect(self.find)
        form = QFormLayout()
        form.addRow("ROM folder", self._with_browse(self.roms))
        form.addRow("ES-DE folder", self._with_browse(self.esde))
        form.addRow("Media folder", self._with_browse(self.media))
        form.addRow("Systems files\n(one per line)", self.systems)
        layout = QVBoxLayout(self)
        layout.addLayout(form)
        layout.addWidget(find, 0, Qt.AlignLeft)
        layout.addWidget(self.problems)
        layout.addStretch()

    def _with_browse(self, edit: QLineEdit) -> QWidget:
        box = QWidget()
        row = QHBoxLayout(box)
        row.setContentsMargins(0, 0, 0, 0)
        button = QPushButton("Browse…")
        button.clicked.connect(lambda: self._browse(edit))
        row.addWidget(edit, 1)
        row.addWidget(button)
        return box

    def _browse(self, edit: QLineEdit) -> None:
        chosen = QFileDialog.getExistingDirectory(self, "Choose a folder", edit.text())
        if chosen:
            edit.setText(chosen)

    def initializePage(self) -> None:
        settings = self.controller.settings
        if not settings.roms_dir:
            self.find()
            return
        self.roms.setText(settings.roms_dir)
        self.esde.setText(settings.esde_home)
        self.media.setText(settings.media_dir)
        self.systems.setPlainText("\n".join(settings.systems_files))

    def find(self) -> None:
        found = find_esde()
        self.roms.setText(found.roms_dir)
        self.esde.setText(found.esde_home)
        self.media.setText(found.media_dir)
        self.systems.setPlainText("\n".join(found.systems_files))
        self.problems.setText("" if found.esde_home else "ES-DE wasn't found. Choose its folders with Browse.")

    def validatePage(self) -> bool:
        settings = self.controller.settings
        settings.roms_dir = self.roms.text().strip()
        settings.esde_home = self.esde.text().strip()
        settings.media_dir = self.media.text().strip() or f"{settings.esde_home}/downloaded_media"
        settings.systems_files = [line.strip() for line in self.systems.toPlainText().splitlines() if line.strip()]
        problems = settings.folder_problems()
        self.problems.setText("\n".join(problems))
        if not problems:
            self.controller.save_settings()
        return not problems


class NetworkPage(QWizardPage):
    def __init__(self, controller: Controller) -> None:
        super().__init__()
        self.controller = controller
        self.setTitle("Network")
        self.setSubTitle("Handhelds on your home Wi-Fi, or on Tailscale when you're away, reach this PC on this port.")
        self.port = QSpinBox()
        self.port.setRange(1024, 65535)
        self.firewall = _label("")
        self.firewall_button = QPushButton("Add the firewall rule")
        self.firewall_button.clicked.connect(self.add_rule)
        self.with_windows = QCheckBox("Start with Windows (hidden in the tray)")
        self.serve_on_open = QCheckBox("Start the server when the app opens")
        form = QFormLayout()
        form.addRow("Port", self.port)
        layout = QVBoxLayout(self)
        layout.addLayout(form)
        layout.addWidget(self.firewall)
        layout.addWidget(self.firewall_button, 0, Qt.AlignLeft)
        layout.addWidget(self.with_windows)
        layout.addWidget(self.serve_on_open)
        layout.addStretch()

    def initializePage(self) -> None:
        self.port.setValue(self.controller.settings.port)
        self.with_windows.setChecked(windows.starts_with_windows() or not self.controller.settings.setup_done)
        self.serve_on_open.setChecked(self.controller.settings.start_server_on_open)
        self._show_firewall()

    def _show_firewall(self) -> None:
        there = windows.firewall_rule_exists()
        self.firewall.setText(
            "The Windows firewall lets handhelds in (private networks and Tailscale only)." if there else
            "The Windows firewall has no rule for this app yet, so handhelds can't connect. The installer adds one; "
            "if it's missing, add it here (Windows asks for permission).")
        self.firewall_button.setVisible(not there)

    def add_rule(self) -> None:
        if windows.add_firewall_rule():
            QTimer.singleShot(3000, self._show_firewall)

    def validatePage(self) -> bool:
        settings = self.controller.settings
        if settings.port != self.port.value() and self.controller.running:
            self.controller.stop_server()
        settings.port = self.port.value()
        settings.start_server_on_open = self.serve_on_open.isChecked()
        self.controller.save_settings()
        windows.set_start_with_windows(self.with_windows.isChecked())
        return True


class ScanPage(QWizardPage):
    def __init__(self, controller: Controller) -> None:
        super().__init__()
        self.controller = controller
        self.done = False
        self.setTitle("Scanning your library")
        self.setSubTitle("Reads every system's folder, game list and media. A big library takes a few minutes.")
        self.progress = _label("")
        self.again = QPushButton("Scan again")
        self.again.clicked.connect(self.start)
        layout = QVBoxLayout(self)
        layout.addWidget(self.progress)
        layout.addWidget(self.again, 0, Qt.AlignLeft)
        layout.addStretch()
        controller.scan_progress.connect(self.progress.setText)
        controller.scan_finished.connect(self.finished)

    def initializePage(self) -> None:
        self.start()

    def start(self) -> None:
        self.done = False
        self.again.setEnabled(False)
        self.completeChanged.emit()
        if not self.controller.scan_library():
            self.progress.setText("A scan is already running…")

    def finished(self, count: int, problem: str) -> None:
        self.again.setEnabled(True)
        if problem:
            self.progress.setText(f"The scan stopped: {problem}\nGo back to check the folders, or scan again.")
            return
        systems = len([s for s in self.controller.store.scans.values() if s.games])
        self.progress.setText(f"Found {count} games in {systems} systems.")
        self.done = True
        self.completeChanged.emit()

    def isComplete(self) -> bool:
        return self.done


class PairPage(QWizardPage):
    def __init__(self, controller: Controller) -> None:
        super().__init__()
        self.controller = controller
        self.setTitle("Pair a handheld")
        self.setSubTitle("Optional now. You can pair more handhelds from the main window at any time.")
        self.status = _label("")
        self.addresses = _label("")
        self.addresses.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.code = QLabel("")
        self.code.setStyleSheet("font-size: 32px; font-weight: bold;")
        self.code.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.code_button = QPushButton("Show a pairing code")
        self.code_button.clicked.connect(lambda: self.code.setText(controller.pairing.new_code()))
        self.paired = _label("")
        layout = QVBoxLayout(self)
        layout.addWidget(_label(
            "On the handheld, install and open the Wireless ROM Transfer Tool app. Its setup asks for this PC's "
            "address and a pairing code."))
        layout.addWidget(self.status)
        layout.addWidget(self.addresses)
        row = QHBoxLayout()
        row.addWidget(self.code_button)
        row.addWidget(self.code, 1)
        layout.addLayout(row)
        layout.addWidget(self.paired)
        layout.addStretch()
        self.timer = QTimer(self)
        self.timer.timeout.connect(self._refresh)

    def initializePage(self) -> None:
        problem = self.controller.start_server()
        self.status.setText(problem or f"The server is running. Certificate {self.controller.fingerprint()} "
                                        "(the handheld shows the same when it pairs).")
        self.code_button.setEnabled(not problem)
        self.addresses.setText("Address to type on the handheld: " + "  or  ".join(self.controller.addresses()))
        self.timer.start(1000)
        self._refresh()

    def cleanupPage(self) -> None:
        self.timer.stop()

    def _refresh(self) -> None:
        if self.code.text() and not self.controller.pairing.code_seconds_left():
            self.code.setText("")
        names = [d.name for d in self.controller.pairing.devices()]
        self.paired.setText("Paired: " + ", ".join(names) if names else "No handhelds paired yet.")


class SetupWizard(QWizard):
    def __init__(self, controller: Controller, takeover: Takeover, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.controller = controller
        self.setWindowTitle("Set up Wireless ROM Transfer Tool")
        self.setWizardStyle(QWizard.ModernStyle)
        self.setMinimumSize(640, 480)
        for page in (WelcomePage(takeover), FoldersPage(controller), NetworkPage(controller), ScanPage(controller),
                     PairPage(controller)):
            self.addPage(page)

    def accept(self) -> None:
        self.controller.settings.setup_done = True
        self.controller.save_settings()
        super().accept()
