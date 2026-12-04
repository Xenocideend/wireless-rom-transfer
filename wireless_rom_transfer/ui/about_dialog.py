"""About and credits: the version, CREDITS.md and the licence, shown from the app's own copies."""
import sys
from pathlib import Path

from PySide6.QtWidgets import QDialog, QDialogButtonBox, QLabel, QTextBrowser, QVBoxLayout, QWidget

from .. import __version__


def bundled_file(name: str) -> Path:
    """A file shipped next to the app: inside the packaged app, or at the top of the repo when run from source."""
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parents[2]))
    return base / name


def credits_text() -> str:
    file = bundled_file("CREDITS.md")
    return file.read_text(encoding="utf-8") if file.is_file() else "CREDITS.md is missing from this copy of the app."


class AboutDialog(QDialog):
    def __init__(self, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle("About and credits")
        self.resize(720, 640)
        heading = QLabel(f"<b>Wireless ROM Transfer Tool {__version__}</b><br>"
                         "Free software under the GNU General Public License v3.0. It comes with no warranty.<br>"
                         '<a href="https://github.com/Xenocideend/wireless-rom-transfer">'
                         "github.com/Xenocideend/wireless-rom-transfer</a>")
        heading.setOpenExternalLinks(True)
        self.credits = QTextBrowser()
        self.credits.setOpenExternalLinks(True)
        self.credits.setMarkdown(credits_text())
        buttons = QDialogButtonBox(QDialogButtonBox.Close)
        licence = buttons.addButton("Show the licence", QDialogButtonBox.ActionRole)
        licence.clicked.connect(self.show_licence)
        buttons.rejected.connect(self.reject)
        layout = QVBoxLayout(self)
        layout.addWidget(heading)
        layout.addWidget(self.credits, 1)
        layout.addWidget(buttons)

    def show_licence(self) -> None:
        file = bundled_file("LICENSE")
        self.credits.setPlainText(file.read_text(encoding="utf-8") if file.is_file() else "LICENSE is missing.")
