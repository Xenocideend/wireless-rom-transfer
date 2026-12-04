"""Start with: python -m wireless_rom_transfer  (add --tray to start hidden in the tray)."""
import sys

from PySide6.QtNetwork import QLocalServer, QLocalSocket
from PySide6.QtWidgets import QApplication

from .device_profiles import default_data_dir, rocknix_sync_data_dir
from .takeover import take_over

INSTANCE_NAME = "wireless-rom-transfer"


def already_running() -> bool:
    """Asks a copy that's already open to show its window. True if there was one."""
    socket = QLocalSocket()
    socket.connectToServer(INSTANCE_NAME)
    if not socket.waitForConnected(500):
        return False
    socket.write(b"show")
    socket.waitForBytesWritten(500)
    socket.disconnectFromServer()
    return True


def main() -> int:
    data_dir = default_data_dir()
    data_dir.mkdir(parents=True, exist_ok=True)
    if sys.stderr is None or sys.stdout is None:
        log = open(data_dir / "app.log", "a", encoding="utf-8", buffering=1)
        sys.stdout = sys.stdout or log
        sys.stderr = sys.stderr or log
    app = QApplication(sys.argv)
    app.setApplicationName("Wireless ROM Transfer Tool")
    app.setStyle("Fusion")
    app.setQuitOnLastWindowClosed(False)
    if already_running():
        return 0
    QLocalServer.removeServer(INSTANCE_NAME)
    instance = QLocalServer()
    instance.listen(INSTANCE_NAME)

    from .ui.controller import Controller
    from .ui.main_window import MainWindow

    controller = Controller(data_dir)
    takeover = take_over(rocknix_sync_data_dir(), data_dir, controller.settings)
    if takeover:
        controller.save_settings()
    window = MainWindow(controller)
    instance.newConnection.connect(lambda: (instance.nextPendingConnection(), window.bring_up()))
    if not controller.settings.setup_done and not window.run_setup(takeover):
        window.quit()
        return 0
    if controller.settings.start_server_on_open and not controller.running:
        problem = controller.start_server()
        if problem:
            window.status.setText(problem)
    if "--tray" not in sys.argv:
        window.bring_up()
    return app.exec()


if __name__ == "__main__":
    sys.exit(main())
