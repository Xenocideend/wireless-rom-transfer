"""HTTPS server that lets paired handhelds browse the ROM library and download games from this PC.

Read-only: a client can list the library, fetch covers, ask for a download plan and download the
files in that plan. It cannot write, delete or read anything outside the library.
"""
import ctypes
import datetime
import hashlib
import hmac
import ipaddress
import json
import os
import posixpath
import re
import secrets
import socket
import ssl
import subprocess
import threading
import time
from dataclasses import asdict, dataclass, field
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Callable
from urllib.parse import parse_qs, unquote, urlparse

from .device_manifest import DeviceManifest
from .device_naming import plan_device_paths
from .device_profiles import DeviceProfile
from .device_status import game_statuses
from .gamelist_merge import merge_entries, remove_entries
from .library_scanner import Game, LibraryConfig, SystemScan
from .media_layout import duplicated_media_stems
from .transfer_plan import build_game_plan

API_VERSION = 1
DEFAULT_PORT = 8765
PAIRING_CODE_SECONDS = 300
PAIRING_ATTEMPTS = 5
FILE_ID_SECONDS = 24 * 3600
COVER_KINDS = ("covers", "miximages", "screenshots")
METADATA_FIELDS = ("desc", "rating", "releasedate", "developer", "publisher", "genre", "players")
MAX_BODY = 32 * 1024 * 1024
DEVICE_PATH = re.compile(r"^/[^\x00]*$")


# pairing and tokens


@dataclass
class PairedDevice:
    id: str
    name: str
    token_hash: str
    paired_at: str
    last_seen: str = ""


class PairingStore:
    """Paired devices in a JSON file. Only a hash of each token is kept, so the file cannot be used to log in."""

    def __init__(self, file: Path, clock: Callable[[], float] = time.time) -> None:
        self.file = file
        self.clock = clock
        self._lock = threading.Lock()
        self._code: str | None = None
        self._code_expires = 0.0
        self._code_attempts = 0

    @staticmethod
    def _hash(token: str) -> str:
        return hashlib.sha256(token.encode()).hexdigest()

    def devices(self) -> list[PairedDevice]:
        if not self.file.is_file():
            return []
        return [PairedDevice(**item) for item in json.loads(self.file.read_text(encoding="utf-8"))]

    def _save(self, devices: list[PairedDevice]) -> None:
        self.file.parent.mkdir(parents=True, exist_ok=True)
        temp = self.file.with_suffix(".tmp")
        temp.write_text(json.dumps([asdict(d) for d in devices], indent=2), encoding="utf-8")
        temp.replace(self.file)

    def new_code(self) -> str:
        """A fresh 6-digit code that works once, for a few minutes. Any older code stops working."""
        with self._lock:
            self._code = f"{secrets.randbelow(1_000_000):06d}"
            self._code_expires = self.clock() + PAIRING_CODE_SECONDS
            self._code_attempts = 0
            return self._code

    def code_seconds_left(self) -> int:
        return max(0, int(self._code_expires - self.clock())) if self._code else 0

    def pair(self, code: str, device_name: str) -> str | None:
        """Exchange the current code for a long-lived token. Too many wrong guesses cancel the code."""
        with self._lock:
            if not self._code or self.clock() > self._code_expires:
                self._code = None
                return None
            if not hmac.compare_digest(code.strip(), self._code):
                self._code_attempts += 1
                if self._code_attempts >= PAIRING_ATTEMPTS:
                    self._code = None
                return None
            self._code = None
            token = secrets.token_urlsafe(32)
            now = datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds")
            name = (device_name or "Handheld").strip()[:60] or "Handheld"
            devices = self.devices()
            devices.append(PairedDevice(secrets.token_hex(6), name, self._hash(token), now))
            self._save(devices)
            return token

    def check(self, token: str) -> PairedDevice | None:
        if not token:
            return None
        wanted = self._hash(token)
        with self._lock:
            devices = self.devices()
            for device in devices:
                if hmac.compare_digest(device.token_hash, wanted):
                    device.last_seen = datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds")
                    self._save(devices)
                    return device
        return None

    def revoke(self, device_id: str) -> bool:
        with self._lock:
            devices = self.devices()
            kept = [d for d in devices if d.id != device_id]
            self._save(kept)
            return len(kept) != len(devices)


# certificate


def ensure_certificate(folder: Path) -> tuple[Path, Path, str]:
    """A self-signed certificate for this PC (made once). Returns cert path, key path and its SHA-256 fingerprint."""
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID

    cert_path, key_path = folder / "library-server-cert.pem", folder / "library-server-key.pem"
    if not (cert_path.is_file() and key_path.is_file()):
        folder.mkdir(parents=True, exist_ok=True)
        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, f"Wireless ROM Transfer Tool on {socket.gethostname()}")])
        now = datetime.datetime.now(datetime.timezone.utc)
        cert = (
            x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - datetime.timedelta(days=1)).not_valid_after(now + datetime.timedelta(days=3650))
            .sign(key, hashes.SHA256())
        )
        key_path.write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
        cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    der = ssl.PEM_cert_to_DER_cert(cert_path.read_text())
    return cert_path, key_path, hashlib.sha256(der).hexdigest()


# keeping the PC awake


ES_CONTINUOUS, ES_SYSTEM_REQUIRED = 0x80000000, 0x00000001


def keep_awake(on: bool) -> bool:
    """Stop Windows sleeping while the server runs (the display may still turn off). Returns False off Windows."""
    if os.name != "nt":
        return False
    flags = ES_CONTINUOUS | (ES_SYSTEM_REQUIRED if on else 0)
    return ctypes.windll.kernel32.SetThreadExecutionState(flags) != 0


# the library side

REGION_WORDS = {
    "usa": "USA", "us": "USA", "canada": "USA", "europe": "Europe", "eu": "Europe", "uk": "Europe", "germany": "Europe",
    "france": "Europe", "spain": "Europe", "italy": "Europe", "netherlands": "Europe", "sweden": "Europe",
    "australia": "Europe", "japan": "Japan", "jp": "Japan", "world": "World", "korea": "Asia", "asia": "Asia",
    "china": "Asia", "taiwan": "Asia", "hong kong": "Asia", "brazil": "Other",
}


def region_of(rel_path: str) -> str:
    """Region from No-Intro style tags such as "(USA, Europe)": World, USA, Europe, Japan, Asia, Other, or ""."""
    name = posixpath.basename(rel_path)
    for group in re.findall(r"\(([^()]*)\)", name):
        words = [w.strip().lower() for w in group.split(",")]
        regions = [REGION_WORDS[w] for w in words if w in REGION_WORDS]
        if regions and len(regions) == len(words):
            if "World" in regions or ("USA" in regions and "Europe" in regions and "Japan" in regions):
                return "World"
            return regions[0]
    return ""


@dataclass
class FileEntry:
    size: int
    local_path: Path | None = None
    data: bytes | None = None
    expires: float = 0.0


@dataclass
class LibraryService:
    """What the server can see: the scanned library, and nothing else."""

    scans: Callable[[], dict[str, SystemScan]]
    config: Callable[[], LibraryConfig]
    fullnames: Callable[[], dict[str, str]] = lambda: {}
    clock: Callable[[], float] = time.time
    _files: dict[str, FileEntry] = field(default_factory=dict)
    _lock: threading.Lock = field(default_factory=threading.Lock)

    def systems(self) -> list[dict]:
        names = self.fullnames()
        return [
            {"name": name, "fullname": names.get(name, name), "games": len(scan.games)}
            for name, scan in sorted(self.scans().items()) if scan.games
        ]

    def _game(self, system: str, key: str) -> Game | None:
        scan = self.scans().get(system)
        return next((g for g in scan.games if g.rel_path == key), None) if scan else None

    def games(self, system: str) -> list[dict] | None:
        scan = self.scans().get(system)
        if scan is None:
            return None
        roms = self.config().roms_dir / system
        listed = []
        for game in scan.games:
            fields = game.metadata.fields if game.metadata else {}
            try:
                info = (roms / game.rel_path).stat()
                # a copied file keeps its old modified time, so the time it arrived on this PC counts too
                added = int(max(info.st_mtime, getattr(info, "st_birthtime", 0)))
            except OSError:
                added = 0
            listed.append({
                "key": game.rel_path,
                "name": game.display_name,
                "size": game.size + sum(game.companion_sizes.values()),
                "has_cover": any(kind in game.media for kind in COVER_KINDS),
                "has_video": "videos" in game.media,
                "media": sorted(game.media),
                "added": added,
                "region": region_of(game.rel_path),
                **{name: fields.get(name, "") for name in METADATA_FIELDS},
            })
        return listed

    def video(self, system: str, key: str) -> Path | None:
        game = self._game(system, key)
        return self.config().media_dir / game.media["videos"] if game and "videos" in game.media else None

    def cover(self, system: str, key: str) -> Path | None:
        game = self._game(system, key)
        if game is None:
            return None
        for kind in COVER_KINDS:
            if kind in game.media:
                return self.config().media_dir / game.media[kind]
        return None

    def _register(self, entry: FileEntry) -> str:
        file_id = secrets.token_urlsafe(18)
        entry.expires = self.clock() + FILE_ID_SECONDS
        with self._lock:
            now = self.clock()
            for old in [k for k, v in self._files.items() if v.expires < now]:
                del self._files[old]
            self._files[file_id] = entry
        return file_id

    def file(self, file_id: str) -> FileEntry | None:
        with self._lock:
            entry = self._files.get(file_id)
        return entry if entry and entry.expires >= self.clock() else None

    def plan(self, system: str, keys: list[str], device: dict) -> dict | None:
        """What to download for each game and where it goes on the handheld, plus each game's gamelist entry."""
        scan = self.scans().get(system)
        if scan is None:
            return None
        for name in ("rom_root", "gamelist_root", "media_root"):
            value = device.get(name, "")
            if value and not DEVICE_PATH.match(value):
                raise ValueError(f"{name} must be an absolute device path")
        profile = DeviceProfile(
            name="handheld", host="-", rom_root=device.get("rom_root") or "/storage/emulated/0/ROMs",
            gamelist_root=device.get("gamelist_root", ""), media_root=device.get("media_root", ""),
            media_layout="esde-folder" if device.get("media_root") else "none",
        )
        path_plan = plan_device_paths(scan)
        shared = duplicated_media_stems(scan, path_plan)
        wanted = set(keys)
        games = []
        for game in scan.games:
            if game.rel_path not in wanted:
                continue
            plan = build_game_plan(self.config(), profile, game, path_plan, shared)
            files = [
                {
                    "id": self._register(FileEntry(op.size, op.local_path, op.data)),
                    "device_path": op.remote_path, "size": op.size, "kind": op.kind,
                }
                for op in plan.ops
            ]
            games.append({
                "key": game.rel_path, "name": game.display_name, "device_path": posixpath.join(profile.rom_root, system, plan.device_rel),
                "files": files, "gamelist_entry": plan.gamelist_entry, "warnings": plan.warnings,
            })
        return {"system": system, "gamelist_file": profile.gamelist_file(system), "games": games}

    def status(self, system: str, roms: dict[str, int], media: dict[str, int], gamelist_paths: list[str]) -> dict | None:
        scan = self.scans().get(system)
        if scan is None:
            return None
        manifest = DeviceManifest("handheld", "now", roms={system: roms}, media={system: media}, gamelist={system: {p: "" for p in gamelist_paths}})
        return {
            key: {"status": s.status.name, "label": s.status.value, "device_path": s.device_path, "has_metadata": s.has_device_metadata, "media": list(s.device_media_types)}
            for key, s in game_statuses(scan, manifest).items()
        }


# HTTP


class _Handler(BaseHTTPRequestHandler):
    server_version = "WirelessRomTransfer/1"
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args) -> None:
        if self.server.log:
            self.server.log(f"{self.client_address[0]} {fmt % args}")

    # helpers

    def _send_json(self, value, status=HTTPStatus.OK) -> None:
        body = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _error(self, status: HTTPStatus, message: str) -> None:
        self._send_json({"error": message}, status)

    def _body(self) -> dict | None:
        length = int(self.headers.get("Content-Length") or 0)
        if length > MAX_BODY:
            self._error(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, "request too large")
            return None
        try:
            value = json.loads(self.rfile.read(length) or b"{}")
        except ValueError:
            self._error(HTTPStatus.BAD_REQUEST, "body is not JSON")
            return None
        if not isinstance(value, dict):
            self._error(HTTPStatus.BAD_REQUEST, "body must be a JSON object")
            return None
        return value

    def _device(self) -> PairedDevice | None:
        header = self.headers.get("Authorization", "")
        token = header[7:] if header.startswith("Bearer ") else ""
        device = self.server.pairing.check(token)
        if device is None:
            self._error(HTTPStatus.UNAUTHORIZED, "not paired")
        return device

    def _send_path(self, path: Path, content_type: str) -> None:
        if not path.is_file():
            self._error(HTTPStatus.NOT_FOUND, "no such file")
            return
        self._send_file(lambda: open(path, "rb"), path.stat().st_size, content_type)

    def _send_file(self, opener, size: int, content_type: str) -> None:
        """Whole file, or one byte range of it so a broken download can resume."""
        start, end = 0, size - 1
        ranged = self.headers.get("Range", "")
        match = re.fullmatch(r"bytes=(\d+)-(\d*)", ranged.strip()) if ranged else None
        if ranged and (match is None or int(match.group(1)) >= max(size, 1)):
            self.send_response(HTTPStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
            self.send_header("Content-Range", f"bytes */{size}")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if match:
            start = int(match.group(1))
            end = min(int(match.group(2)), size - 1) if match.group(2) else size - 1
        length = max(0, end - start + 1)
        self.send_response(HTTPStatus.PARTIAL_CONTENT if match else HTTPStatus.OK)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(length))
        self.send_header("Accept-Ranges", "bytes")
        if match:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()
        with opener() as handle:
            handle.seek(start)
            left = length
            while left > 0:
                chunk = handle.read(min(1 << 20, left))
                if not chunk:
                    break
                self.wfile.write(chunk)
                left -= len(chunk)

    # routes

    def do_GET(self) -> None:
        url = urlparse(self.path)
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        if url.path == "/api/hello":
            self._send_json({"app": "Wireless ROM Transfer Tool", "api": API_VERSION, "pc": socket.gethostname()})
            return
        device = self._device()
        if device is None:
            return
        library = self.server.library
        if url.path == "/api/systems":
            self._send_json({"systems": library.systems(), "device": device.name})
        elif url.path == "/api/addresses":
            # every address this PC answers on, so a handheld can switch between home wifi and Tailscale
            port = self.server.server_address[1]
            self._send_json({"addresses": [f"{address}:{port}" for address in local_addresses()]})
        elif url.path == "/api/games":
            games = library.games(query.get("system", ""))
            self._send_json({"games": games}) if games is not None else self._error(HTTPStatus.NOT_FOUND, "no such system")
        elif url.path == "/api/cover":
            cover = library.cover(query.get("system", ""), query.get("key", ""))
            if cover is None:
                self._error(HTTPStatus.NOT_FOUND, "no cover")
            else:
                self._send_path(cover, "image/jpeg" if cover.suffix.lower() in (".jpg", ".jpeg") else "image/png")
        elif url.path == "/api/video":
            video = library.video(query.get("system", ""), query.get("key", ""))
            if video is None:
                self._error(HTTPStatus.NOT_FOUND, "no video")
            else:
                self._send_path(video, "video/mp4")
        elif url.path.startswith("/api/file/"):
            entry = library.file(unquote(url.path[len("/api/file/"):]))
            if entry is None:
                self._error(HTTPStatus.NOT_FOUND, "unknown or expired file id")
            elif entry.data is not None:
                import io
                self._send_file(lambda: io.BytesIO(entry.data), entry.size, "application/octet-stream")
            else:
                self._send_path(entry.local_path, "application/octet-stream")
        else:
            self._error(HTTPStatus.NOT_FOUND, "no such endpoint")

    def do_POST(self) -> None:
        url = urlparse(self.path)
        body = self._body()
        if body is None:
            return
        if url.path == "/api/pair":
            token = self.server.pairing.pair(str(body.get("code", "")), str(body.get("device_name", "")))
            if token is None:
                self._error(HTTPStatus.FORBIDDEN, "wrong or expired pairing code")
            else:
                self._send_json({"token": token})
            return
        if self._device() is None:
            return
        library = self.server.library
        try:
            if url.path == "/api/plan":
                plan = library.plan(str(body.get("system", "")), [str(k) for k in body.get("keys", [])], body.get("device") or {})
                self._send_json(plan) if plan is not None else self._error(HTTPStatus.NOT_FOUND, "no such system")
            elif url.path == "/api/status":
                status = library.status(
                    str(body.get("system", "")),
                    {str(k): int(v) for k, v in (body.get("roms") or {}).items()},
                    {str(k): int(v) for k, v in (body.get("media") or {}).items()},
                    [str(p) for p in body.get("gamelist_paths") or []],
                )
                self._send_json({"games": status}) if status is not None else self._error(HTTPStatus.NOT_FOUND, "no such system")
            elif url.path == "/api/merge-gamelist":
                existing = body.get("existing")
                merged = merge_entries(existing if isinstance(existing, str) else None, [str(e) for e in body.get("entries") or []])
                self._send_json({"gamelist": merged})
            elif url.path == "/api/remove-from-gamelist":
                existing = body.get("existing")
                if not isinstance(existing, str):
                    raise ValueError("existing gamelist text is required")
                self._send_json({"gamelist": remove_entries(existing, [str(p) for p in body.get("paths") or []])})
            else:
                self._error(HTTPStatus.NOT_FOUND, "no such endpoint")
        except (ValueError, TypeError) as error:
            self._error(HTTPStatus.BAD_REQUEST, str(error))


class LibraryServer:
    """Runs the HTTPS server on a background thread."""

    def __init__(self, library: LibraryService, pairing: PairingStore, cert_folder: Path, host: str = "0.0.0.0",
                 port: int = DEFAULT_PORT, log: Callable[[str], None] | None = None, stay_awake: bool = True) -> None:
        self.library, self.pairing, self.cert_folder = library, pairing, cert_folder
        self.host, self.port, self.log, self.stay_awake = host, port, log, stay_awake
        self.fingerprint = ""
        self._httpd: ThreadingHTTPServer | None = None
        self._thread: threading.Thread | None = None

    @property
    def running(self) -> bool:
        return self._httpd is not None

    def start(self) -> None:
        cert, key, self.fingerprint = ensure_certificate(self.cert_folder)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        context.load_cert_chain(cert, key)
        httpd = ThreadingHTTPServer((self.host, self.port), _Handler)
        httpd.daemon_threads = True
        httpd.socket = context.wrap_socket(httpd.socket, server_side=True)
        httpd.library, httpd.pairing, httpd.log = self.library, self.pairing, self.log
        self.port = httpd.server_address[1]
        self._httpd = httpd
        self._thread = threading.Thread(target=httpd.serve_forever, daemon=True)
        self._thread.start()
        if self.stay_awake:
            keep_awake(True)

    def stop(self) -> None:
        if self._httpd:
            self._httpd.shutdown()
            self._httpd.server_close()
            self._httpd = None
        if self.stay_awake:
            keep_awake(False)


TAILSCALE_RANGE = ipaddress.ip_network("100.64.0.0/10")
ADAPTER_QUERY = (
    "Get-NetAdapter -IncludeHidden | Where-Object Status -eq Up | ForEach-Object { $a = $_; "
    "Get-NetIPAddress -InterfaceIndex $a.ifIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue | "
    "ForEach-Object { \"$($_.IPAddress)|$($a.HardwareInterface)\" } }"
)


def reachable_addresses(adapters: list[tuple[str, bool]]) -> list[str]:
    """Addresses a handheld can use: ones on real network hardware, and Tailscale's.

    Other virtual adapters, like a VPN's own tunnel or Hyper-V's, are left out, since a handheld can't reach
    the PC through them and would only wait on them before trying an address that works.
    """
    kept = []
    for address, hardware in adapters:
        try:
            ip = ipaddress.ip_address(address)
        except ValueError:
            continue
        if ip.is_loopback or ip.is_link_local or ip.version != 4:
            continue
        if (hardware or ip in TAILSCALE_RANGE) and address not in kept:
            kept.append(address)
    # home network first, then Tailscale, the order a handheld tries them in
    return sorted(kept, key=lambda a: (ipaddress.ip_address(a) in TAILSCALE_RANGE, ipaddress.ip_address(a)))


def _windows_adapters() -> list[tuple[str, bool]] | None:
    try:
        listed = subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ADAPTER_QUERY],
                                capture_output=True, text=True, timeout=15, creationflags=0x08000000)
    except (OSError, subprocess.SubprocessError):
        return None
    adapters = []
    for line in listed.stdout.splitlines():
        address, _, hardware = line.strip().partition("|")
        if address:
            adapters.append((address, hardware == "True"))
    return adapters or None


ADDRESS_CACHE_SECONDS = 60
_address_cache: tuple[float, list[str]] = (0.0, [])


def local_addresses() -> list[str]:
    """IPv4 addresses of this PC a handheld can reach: home network ones first, then Tailscale's 100.x.

    Asking Windows takes a second or so, and the window asks on every refresh, so the answer is kept a minute.
    """
    global _address_cache
    checked, addresses = _address_cache
    if addresses and time.monotonic() - checked < ADDRESS_CACHE_SECONDS:
        return list(addresses)
    addresses = _find_addresses()
    _address_cache = (time.monotonic(), addresses)
    return list(addresses)


def _find_addresses() -> list[str]:
    adapters = _windows_adapters() if os.name == "nt" else None
    if adapters is None:
        # without adapter details every address counts as reachable
        found = set()
        try:
            for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
                found.add(info[4][0])
        except OSError:
            pass
        adapters = [(address, True) for address in found]
    return reachable_addresses(adapters)
