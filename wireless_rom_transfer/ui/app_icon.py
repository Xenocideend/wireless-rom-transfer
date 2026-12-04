"""The app's icon, drawn in code: a purple tile with a download arrow under Wi-Fi waves."""
from PySide6.QtCore import QPointF, QRectF, Qt
from PySide6.QtGui import QColor, QIcon, QPainter, QPainterPath, QPen, QPixmap

ACCENT = QColor("#B388FF")
DARK = QColor("#2A1B4A")


def draw(size: int) -> QPixmap:
    pixmap = QPixmap(size, size)
    pixmap.fill(Qt.transparent)
    painter = QPainter(pixmap)
    painter.setRenderHint(QPainter.Antialiasing)
    s = size / 64
    painter.setBrush(DARK)
    painter.setPen(Qt.NoPen)
    painter.drawRoundedRect(QRectF(2 * s, 2 * s, 60 * s, 60 * s), 12 * s, 12 * s)
    pen = QPen(ACCENT, 4.5 * s, Qt.SolidLine, Qt.RoundCap)
    painter.setPen(pen)
    painter.setBrush(Qt.NoBrush)
    for radius in (22, 14):
        painter.drawArc(QRectF((32 - radius) * s, (26 - radius) * s, 2 * radius * s, 2 * radius * s), 45 * 16, 90 * 16)
    painter.drawLine(QPointF(32 * s, 22 * s), QPointF(32 * s, 46 * s))
    arrow = QPainterPath(QPointF(22 * s, 38 * s))
    arrow.lineTo(32 * s, 48 * s)
    arrow.lineTo(42 * s, 38 * s)
    painter.drawPath(arrow)
    painter.end()
    return pixmap


def app_icon() -> QIcon:
    icon = QIcon()
    for size in (16, 24, 32, 48, 64, 128, 256):
        icon.addPixmap(draw(size))
    return icon
