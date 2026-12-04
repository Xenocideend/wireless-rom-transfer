"""The main window: the server, pairing, paired handhelds, the library scan and the request log."""
import time

from PySide6.QtCore import QTimer, Qt
from PySide6.QtGui import QAction, QCloseEvent
from PySide6.QtWidgets import (
    QApplication, QHBoxLayout, QLabel, QListWidget, QListWidgetItem, QMainWindow, QMenu, QMessageBox, QPlainTextEdit,
    QPushButton, QSystemTrayIcon, QVBoxLayout, QWidget,
)

from ..takeover import Takeover
from .about_dialog import AboutDialog
from .app_icon import app_icon
from .controller import Controller
from .setup_wizard import SetupWizard


class MainWindow(QMainWindow):
    def __init__(self, controller: Controller) -> None:
        super().__init__()
        self.controller = controller
        self.quitting = False
        self.told_about_tray = False
        self.setWindowTitle("Wireless ROM Transfer Tool")
        self.setWindowIcon(app_icon())
        self.resize(760, 620)

        self.status = QLabel()
        self.status.setWordWrap(True)
        self.addresses = QLabel()
        self.addresses.setWordWrap(True)
        self.addresses.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.start_button = QPushButton("Start server")
        self.stop_button = QPushButton("Stop server")
        self.code_button = QPushButton("Show a pairing code")
        self.code = QLabel()
        self.code.setStyleSheet("font-size: 28px; font-weight: bold;")
        self.code.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.library = QLabel()
        self.library.setWordWrap(True)
        self.scan_button = QPushButton("Scan library again")
        self.devices = QListWidget()
        self.remove_button = QPushButton("Remove handheld")
        self.setup_button = QPushButton("Settings and setup…")
        self.about_button = QPushButton("About and credits")
        self.log = QPlainTextEdit()
        self.log.setReadOnly(True)
        self.log.setMaximumBlockCount(500)

        server_row = QHBoxLayout()
        for widget in (self.start_button, self.stop_button, self.setup_button, self.about_button):
            server_row.addWidget(widget)
        server_row.addStretch()
        code_row = QHBoxLayout()
        code_row.addWidget(self.code_button)
        code_row.addWidget(self.code, 1)
        library_row = QHBoxLayout()
        library_row.addWidget(self.library, 1)
        library_row.addWidget(self.scan_button)
        layout = QVBoxLayout()
        layout.addLayout(server_row)
        layout.addWidget(self.status)
        layout.addWidget(self.addresses)
        layout.addLayout(code_row)
        layout.addLayout(library_row)
        layout.addWidget(QLabel("Paired handhelds"))
        layout.addWidget(self.devices)
        layout.addWidget(self.remove_button, 0, Qt.AlignLeft)
        layout.addWidget(QLabel("Requests"))
        layout.addWidget(self.log, 1)
        body = QWidget()
        body.setLayout(layout)
        self.setCentralWidget(body)

        self.start_button.clicked.connect(self.start_server)
        self.stop_button.clicked.connect(controller.stop_server)
        self.code_button.clicked.connect(self.show_code)
        self.scan_button.clicked.connect(controller.scan_library)
        self.remove_button.clicked.connect(self.remove_device)
        self.setup_button.clicked.connect(lambda: self.run_setup(Takeover()))
        self.about_button.clicked.connect(lambda: AboutDialog(self).exec())
        controller.changed.connect(self.refresh)
        controller.request_logged.connect(self.log.appendPlainText)
        controller.scan_progress.connect(self.library.setText)
        controller.scan_finished.connect(self.scan_finished)

        self.tray = QSystemTrayIcon(app_icon(), self)
        self.tray.setToolTip("Wireless ROM Transfer Tool")
        menu = QMenu()
        menu.addAction(QAction("Open", self, triggered=self.bring_up))
        menu.addAction(QAction("Show a pairing code", self, triggered=lambda: (self.bring_up(), self.show_code())))
        self.tray_server = QAction("Stop server", self, triggered=self.toggle_server)
        menu.addAction(self.tray_server)
        menu.addSeparator()
        menu.addAction(QAction("Quit", self, triggered=self.quit))
        self.tray.setContextMenu(menu)
        self.tray.activated.connect(lambda reason: self.bring_up() if reason == QSystemTrayIcon.Trigger else None)
        self.tray.show()

        self.timer = QTimer(self)
        self.timer.timeout.connect(self._tick)
        self.timer.start(1000)
        self.refresh()

    # server

    def start_server(self) -> None:
        problem = self.controller.start_server()
        if problem:
            QMessageBox.warning(self, "Server", problem)

    def toggle_server(self) -> None:
        if self.controller.running:
            self.controller.stop_server()
        else:
            self.start_server()

    def show_code(self) -> None:
        if not self.controller.running:
            self.start_server()
        if self.controller.running:
            self.code.setText(self.controller.pairing.new_code())
            self._tick()

    def refresh(self) -> None:
        running = self.controller.running
        self.start_button.setEnabled(not running)
        self.stop_button.setEnabled(running)
        self.tray_server.setText("Stop server" if running else "Start server")
        if running:
            self.status.setText(f"The server is running on port {self.controller.server.port}. This PC stays awake "
                                f"while it runs. Certificate {self.controller.fingerprint()} (the handheld shows the "
                                "same when it pairs).")
            self.addresses.setText("Address to type on the handheld: " + "  or  ".join(self.controller.addresses()))
        else:
            self.status.setText("The server is off, so handhelds can't reach this PC.")
            self.addresses.setText("")
            self.code.setText("")
        store = self.controller.store
        self.scan_button.setEnabled(not self.controller.scanning)
        if not self.controller.scanning:
            systems = len([s for s in store.scans.values() if s.games])
            when = time.strftime("%d %b %Y %H:%M", time.localtime(store.scanned_at)) if store.scanned_at else "never"
            self.library.setText(f"Library: {store.game_count()} games in {systems} systems. Last scanned {when}.")
        self.refresh_devices()

    def scan_finished(self, _count: int, problem: str) -> None:
        if problem:
            QMessageBox.warning(self, "Library scan", f"The scan stopped: {problem}")
        self.refresh()

    # handhelds

    def refresh_devices(self) -> None:
        self.devices.clear()
        for device in self.controller.pairing.devices():
            seen = f", last used {device.last_seen[:16].replace('T', ' ')}" if device.last_seen else ""
            item = QListWidgetItem(f"{device.name}  (paired {device.paired_at[:10]}{seen})")
            item.setData(Qt.UserRole, device.id)
            self.devices.addItem(item)
        self.remove_button.setEnabled(self.devices.count() > 0)

    def remove_device(self) -> None:
        item = self.devices.currentItem()
        if item is None:
            return
        name = item.text().split("  (")[0]
        if QMessageBox.question(self, "Remove handheld", f"Remove {name}? It will need pairing again.") == QMessageBox.Yes:
            self.controller.pairing.revoke(item.data(Qt.UserRole))
            self.refresh_devices()

    def _tick(self) -> None:
        left = self.controller.pairing.code_seconds_left()
        if self.code.text() and not left:
            self.code.setText("")
        self.code_button.setText(f"New pairing code ({left // 60}:{left % 60:02d} left on this one)" if left
                                 else "Show a pairing code")
        if self.devices.count() != len(self.controller.pairing.devices()):
            self.refresh_devices()

    # setup, tray and quitting

    def run_setup(self, takeover: Takeover) -> bool:
        wizard = SetupWizard(self.controller, takeover, self if self.isVisible() else None)
        wizard.setWindowIcon(app_icon())
        accepted = wizard.exec() == SetupWizard.Accepted
        self.refresh()
        return accepted

    def bring_up(self) -> None:
        self.showNormal()
        self.raise_()
        self.activateWindow()

    def closeEvent(self, event: QCloseEvent) -> None:
        if self.quitting or not QSystemTrayIcon.isSystemTrayAvailable():
            self.controller.shutdown()
            event.accept()
            return
        event.ignore()
        self.hide()
        if not self.told_about_tray:
            self.told_about_tray = True
            self.tray.showMessage("Still running", "The server keeps running in the tray. Right-click the icon to quit.",
                                  app_icon(), 4000)

    def quit(self) -> None:
        self.quitting = True
        self.controller.shutdown()
        self.tray.hide()
        QApplication.quit()
