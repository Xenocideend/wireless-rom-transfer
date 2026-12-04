import hashlib
import json
import os
import socket
import ssl
import urllib.error
import urllib.request
from pathlib import Path

import pytest

from wireless_rom_transfer.esde_systems import System
from wireless_rom_transfer.library_scanner import LibraryConfig, scan_system
from wireless_rom_transfer.library_server import (
    PAIRING_ATTEMPTS, LibraryServer, LibraryService, PairingStore, ensure_certificate,
)


def write(path: Path, data=b"x"):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data.encode("utf-8") if isinstance(data, str) else data)


@pytest.fixture
def library(tmp_path):
    roms, home, media = tmp_path / "roms", tmp_path / "home", tmp_path / "media"
    write(roms / "gba" / "Pokémon Red.gba", b"G" * 1000)
    write(roms / "gba" / "Other Game.gba", b"O" * 7)
    write(home / "gamelists" / "gba" / "gamelist.xml",
          "<gameList><game><path>./Pokémon Red.gba</path><name>Pokémon Red</name><desc>Catch &amp; train.</desc>"
          "<genre>RPG</genre></game></gameList>")
    write(media / "gba" / "covers" / "Pokémon Red.png", b"PNGDATA")
    write(media / "gba" / "videos" / "Pokémon Red.mp4", b"VIDEO")
    write(media / "gba" / "videos" / "Other Game.mp4", b"VIDEO-ONLY")
    (roms / "nes").mkdir(parents=True)
    write(roms / "psx" / "Disc Game.m3u", "Disc Game (Disc 1).chd\nDisc Game (Disc 2).chd\n")
    write(roms / "psx" / "Disc Game (Disc 1).chd", b"1" * 10)
    write(roms / "psx" / "Disc Game (Disc 2).chd", b"2" * 12)
    config = LibraryConfig(roms, home, media)
    scans = {
        "gba": scan_system(config, System("gba", "Game Boy Advance", frozenset({".gba"}))),
        "psx": scan_system(config, System("psx", "PlayStation", frozenset({".m3u", ".chd"}))),
        "nes": scan_system(config, System("nes", "NES", frozenset({".nes"}))),
    }
    return LibraryService(lambda: scans, lambda: config, lambda: {"gba": "Game Boy Advance", "psx": "PlayStation"})


@pytest.fixture
def server(tmp_path, library):
    pairing = PairingStore(tmp_path / "data" / "phone-devices.json")
    running = LibraryServer(library, pairing, tmp_path / "data", host="127.0.0.1", port=0, stay_awake=False)
    running.start()
    yield running
    running.stop()


def call(server, path, body=None, token=None, headers=None, pin=True):
    """Request over HTTPS, accepting only the server's own certificate (as the app pins it)."""
    context = ssl.create_default_context()
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    request = urllib.request.Request(f"https://127.0.0.1:{server.port}{path}", method="POST" if body is not None else "GET")
    if body is not None:
        request.data = json.dumps(body).encode()
        request.add_header("Content-Type", "application/json")
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    for name, value in (headers or {}).items():
        request.add_header(name, value)
    try:
        with urllib.request.urlopen(request, context=context, timeout=10) as response:
            if pin:
                der = response.fp.raw._sock.getpeercert(binary_form=True)
                assert hashlib.sha256(der).hexdigest() == server.fingerprint
            return response.status, response.read(), dict(response.headers)
    except urllib.error.HTTPError as error:
        return error.code, error.read(), dict(error.headers)


def pair(server):
    code = server.pairing.new_code()
    status, body, _ = call(server, "/api/pair", {"code": code, "device_name": "Test Duo"})
    assert status == 200
    return json.loads(body)["token"]


def test_hello_needs_no_login_and_says_nothing_about_the_library(server):
    status, body, _ = call(server, "/api/hello")
    assert status == 200 and json.loads(body)["api"] == 1 and "systems" not in json.loads(body)


def test_a_paired_handheld_gets_every_address_with_the_port(server, monkeypatch):
    from wireless_rom_transfer import library_server
    monkeypatch.setattr(library_server, "local_addresses", lambda: ["192.168.1.20", "100.101.102.103"])
    status, body, _ = call(server, "/api/addresses", token=pair(server))
    assert status == 200
    assert json.loads(body)["addresses"] == [f"192.168.1.20:{server.port}", f"100.101.102.103:{server.port}"]


def test_only_hardware_and_tailscale_addresses_are_handed_out():
    from wireless_rom_transfer.library_server import reachable_addresses
    adapters = [
        ("10.2.0.2", False),          # a VPN's own tunnel
        ("192.168.1.20", True),       # Ethernet
        ("100.101.102.103", False),    # Tailscale's adapter isn't hardware, but its range is kept
        ("172.20.144.1", False),      # Hyper-V
        ("127.0.0.1", True),
        ("169.254.10.10", True),      # no address from the router
        ("192.168.1.30", True),       # Wi-Fi as well as Ethernet
        ("192.168.1.20", True),       # listed twice
        ("not an address", True),
    ]
    assert reachable_addresses(adapters) == ["192.168.1.20", "192.168.1.30", "100.101.102.103"]
    assert reachable_addresses([]) == []


def test_everything_else_needs_a_paired_token(server):
    for path in ("/api/systems", "/api/addresses", "/api/games?system=gba", "/api/cover?system=gba&key=x",
                 "/api/file/abc"):
        assert call(server, path)[0] == 401
        assert call(server, path, token="made-up")[0] == 401
    assert call(server, "/api/plan", {"system": "gba", "keys": []})[0] == 401


def test_pairing_code_works_once_and_gives_a_token_that_is_not_stored_in_plain(server, tmp_path):
    code = server.pairing.new_code()
    status, body, _ = call(server, "/api/pair", {"code": code, "device_name": "Test Duo"})
    token = json.loads(body)["token"]
    assert status == 200 and len(token) > 30
    assert call(server, "/api/pair", {"code": code, "device_name": "again"})[0] == 403
    saved = (tmp_path / "data" / "phone-devices.json").read_text()
    assert token not in saved and "Test Duo" in saved
    assert call(server, "/api/systems", token=token)[0] == 200


def test_wrong_guesses_cancel_the_code(server):
    code = server.pairing.new_code()
    wrong = "000000" if code != "000000" else "111111"
    for _ in range(PAIRING_ATTEMPTS):
        assert call(server, "/api/pair", {"code": wrong})[0] == 403
    assert call(server, "/api/pair", {"code": code})[0] == 403


def test_an_expired_code_is_refused(tmp_path):
    now = [1000.0]
    store = PairingStore(tmp_path / "p.json", clock=lambda: now[0])
    code = store.new_code()
    now[0] += 301
    assert store.pair(code, "x") is None and store.code_seconds_left() == 0


def test_a_revoked_device_is_locked_out(server):
    token = pair(server)
    (device,) = server.pairing.devices()
    assert server.pairing.revoke(device.id)
    assert call(server, "/api/systems", token=token)[0] == 401


def test_systems_and_games_list_names_sizes_covers_and_metadata(server):
    token = pair(server)
    systems = json.loads(call(server, "/api/systems", token=token)[1])["systems"]
    assert systems == [
        {"name": "gba", "fullname": "Game Boy Advance", "games": 2},
        {"name": "psx", "fullname": "PlayStation", "games": 1},
    ]
    games = {g["key"]: g for g in json.loads(call(server, "/api/games?system=gba", token=token)[1])["games"]}
    red = games["Pokémon Red.gba"]
    assert (red["name"], red["size"], red["has_cover"], red["desc"], red["genre"]) == ("Pokémon Red", 1000, True, "Catch & train.", "RPG")
    assert games["Other Game.gba"]["has_cover"] is False
    disc = json.loads(call(server, "/api/games?system=psx", token=token)[1])["games"][0]
    assert disc["size"] == 22 + len("Disc Game (Disc 1).chd\nDisc Game (Disc 2).chd\n")
    assert call(server, "/api/games?system=nope", token=token)[0] == 404


def test_cover_is_served_and_only_for_known_games(server):
    token = pair(server)
    status, body, headers = call(server, "/api/cover?system=gba&key=Pok%C3%A9mon%20Red.gba", token=token)
    assert status == 200 and body == b"PNGDATA" and headers["Content-Type"] == "image/png"
    assert call(server, "/api/cover?system=gba&key=Other%20Game.gba", token=token)[0] == 404
    assert call(server, "/api/cover?system=gba&key=..%2F..%2Fsecret", token=token)[0] == 404


DUO = {"rom_root": "/storage/1234-ABCD/ROMs", "gamelist_root": "/storage/emulated/0/ES-DE/gamelists",
       "media_root": "/storage/emulated/0/ES-DE/downloaded_media"}


def test_plan_puts_the_rom_media_and_gamelist_entry_where_es_de_on_android_looks(server):
    token = pair(server)
    plan = json.loads(call(server, "/api/plan", {"system": "gba", "keys": ["Pokémon Red.gba"], "device": DUO}, token=token)[1])
    assert plan["gamelist_file"] == "/storage/emulated/0/ES-DE/gamelists/gba/gamelist.xml"
    (game,) = plan["games"]
    paths = {f["device_path"]: f for f in game["files"]}
    assert set(paths) == {
        "/storage/1234-ABCD/ROMs/gba/Pokemon Red.gba",
        "/storage/emulated/0/ES-DE/downloaded_media/gba/covers/Pokemon Red.png",
        "/storage/emulated/0/ES-DE/downloaded_media/gba/videos/Pokemon Red.mp4",
    }
    assert "<path>./Pokemon Red.gba</path>" in game["gamelist_entry"] and "Pokémon Red" in game["gamelist_entry"]
    rom = paths["/storage/1234-ABCD/ROMs/gba/Pokemon Red.gba"]
    status, body, _ = call(server, f"/api/file/{rom['id']}", token=token)
    assert status == 200 and body == b"G" * 1000 and rom["size"] == 1000


def test_plan_for_a_multi_disc_game_sends_the_discs_and_the_rewritten_playlist(server):
    token = pair(server)
    plan = json.loads(call(server, "/api/plan", {"system": "psx", "keys": ["Disc Game.m3u"], "device": DUO}, token=token)[1])
    files = {f["device_path"].rsplit("/", 1)[1]: f for f in plan["games"][0]["files"]}
    assert set(files) == {"Disc Game.m3u", "Disc Game (Disc 1).chd", "Disc Game (Disc 2).chd"}
    body = call(server, f"/api/file/{files['Disc Game.m3u']['id']}", token=token)[1]
    assert body == b"Disc Game (Disc 1).chd\nDisc Game (Disc 2).chd\n"


def test_a_download_can_resume_from_any_byte(server):
    token = pair(server)
    plan = json.loads(call(server, "/api/plan", {"system": "gba", "keys": ["Pokémon Red.gba"], "device": DUO}, token=token)[1])
    rom = next(f for f in plan["games"][0]["files"] if f["kind"] == "rom")
    status, body, headers = call(server, f"/api/file/{rom['id']}", token=token, headers={"Range": "bytes=990-"})
    assert status == 206 and body == b"G" * 10 and headers["Content-Range"] == "bytes 990-999/1000"
    status, body, _ = call(server, f"/api/file/{rom['id']}", token=token, headers={"Range": "bytes=5-9"})
    assert status == 206 and body == b"G" * 5
    assert call(server, f"/api/file/{rom['id']}", token=token, headers={"Range": "bytes=5000-"})[0] == 416


def test_file_ids_are_only_the_ones_a_plan_handed_out(server):
    token = pair(server)
    assert call(server, "/api/file/..%2F..%2FWindows%2Fwin.ini", token=token)[0] == 404
    assert call(server, "/api/file/" + "A" * 24, token=token)[0] == 404


def test_file_ids_stop_working_after_a_day(library):
    now = [5000.0]
    library.clock = lambda: now[0]
    plan = library.plan("gba", ["Other Game.gba"], DUO)
    file_id = plan["games"][0]["files"][0]["id"]
    assert library.file(file_id) is not None
    now[0] += 24 * 3600 + 1
    assert library.file(file_id) is None


def test_device_paths_must_be_absolute(server):
    token = pair(server)
    bad = dict(DUO, rom_root="ROMs")
    assert call(server, "/api/plan", {"system": "gba", "keys": ["Pokémon Red.gba"], "device": bad}, token=token)[0] == 400


def test_status_marks_what_the_handheld_already_has(server):
    token = pair(server)
    body = {"system": "gba", "roms": {"Pokemon Red.gba": 1000, "Other Game.gba": 3}, "media": {"covers|Pokemon Red": 7},
            "gamelist_paths": ["Pokemon Red.gba"]}
    games = json.loads(call(server, "/api/status", body, token=token)[1])["games"]
    assert games["Pokémon Red.gba"]["status"] == "ON_DEVICE" and games["Pokémon Red.gba"]["has_metadata"] is True
    assert games["Pokémon Red.gba"]["media"] == ["covers"]
    assert games["Other Game.gba"]["status"] == "SIZE_DIFFERS"


def test_gamelist_merge_adds_and_replaces_entries(server):
    token = pair(server)
    existing = "<?xml version=\"1.0\"?>\n<gameList>\n\t<game><path>./Old.gba</path><name>Old</name></game>\n</gameList>\n"
    body = {"existing": existing, "entries": ["<game><path>./New.gba</path><name>New</name></game>"]}
    merged = json.loads(call(server, "/api/merge-gamelist", body, token=token)[1])["gamelist"]
    assert "./Old.gba" in merged and "./New.gba" in merged and merged.count("<gameList>") == 1


def test_games_carry_region_date_added_and_video_flag(server, library):
    token = pair(server)
    games = {g["key"]: g for g in json.loads(call(server, "/api/games?system=gba", token=token)[1])["games"]}
    assert games["Pokémon Red.gba"]["has_video"] is True and games["Pokémon Red.gba"]["added"] > 1_000_000_000
    assert games["Other Game.gba"]["has_video"] is True


@pytest.mark.skipif(not hasattr(os.stat_result, "st_birthtime"), reason="no file creation time here")
def test_added_counts_when_an_old_file_arrived(server, tmp_path):
    rom = tmp_path / "roms" / "gba" / "Pokémon Red.gba"
    os.utime(rom, (978307200, 978307200))
    token = pair(server)
    games = {g["key"]: g for g in json.loads(call(server, "/api/games?system=gba", token=token)[1])["games"]}
    assert games["Pokémon Red.gba"]["added"] > 978307200 + 86400


def test_video_is_served_with_resume_and_only_for_known_games(server):
    token = pair(server)
    status, body, headers = call(server, "/api/video?system=gba&key=Pok%C3%A9mon%20Red.gba", token=token, headers={"Range": "bytes=1-"})
    assert status == 206 and body == b"IDEO" and headers["Content-Type"] == "video/mp4"
    assert call(server, "/api/video?system=psx&key=Disc%20Game.m3u", token=token)[0] == 404


def test_regions_are_read_from_the_file_name():
    from wireless_rom_transfer.library_server import region_of
    assert region_of("Game (USA).gba") == "USA"
    assert region_of("Game (Europe) (En,Fr,De).gba") == "Europe"
    assert region_of("Game (USA, Europe).gba") == "USA"
    assert region_of("Game (Japan, USA, Europe).gba") == "World"
    assert region_of("Game (World).zip") == "World"
    assert region_of("_translations/Game (Japan) [T-En by X].gba") == "Japan"
    assert region_of("Game (Proto) (USA).gba") == "USA"
    assert region_of("Homebrew Game.gba") == ""


def test_entries_can_be_removed_from_a_gamelist(server):
    token = pair(server)
    existing = ("<?xml version=\"1.0\"?>\n<gameList>\n\t<game>\n\t\t<path>./Keep.gba</path>\n\t</game>\n"
                "\t<game>\n\t\t<path>./_hacks/Gone.gba</path>\n\t</game>\n</gameList>\n")
    body = {"existing": existing, "paths": ["_hacks/GONE.gba"]}
    result = json.loads(call(server, "/api/remove-from-gamelist", body, token=token)[1])["gamelist"]
    assert result == "<?xml version=\"1.0\"?>\n<gameList>\n\t<game>\n\t\t<path>./Keep.gba</path>\n\t</game>\n</gameList>\n"
    as_the_app_sends = {"existing": existing, "paths": ["./Keep.gba"]}
    result = json.loads(call(server, "/api/remove-from-gamelist", as_the_app_sends, token=token)[1])["gamelist"]
    assert "Keep.gba" not in result and "./_hacks/Gone.gba" in result
    assert call(server, "/api/remove-from-gamelist", {"paths": ["x"]}, token=token)[0] == 400


def test_bad_json_is_a_400_not_a_crash(server):
    token = pair(server)
    context = ssl.create_default_context()
    context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
    request = urllib.request.Request(f"https://127.0.0.1:{server.port}/api/plan", data=b"{nope", method="POST",
                                     headers={"Authorization": f"Bearer {token}"})
    with pytest.raises(urllib.error.HTTPError) as error:
        urllib.request.urlopen(request, context=context, timeout=10)
    assert error.value.code == 400
    assert call(server, "/api/systems", token=token)[0] == 200


def test_plain_http_is_refused(server):
    with socket.create_connection(("127.0.0.1", server.port), timeout=5) as raw:
        raw.sendall(b"GET /api/hello HTTP/1.1\r\nHost: x\r\n\r\n")
        raw.settimeout(5)
        try:
            reply = raw.recv(100)
        except (ConnectionResetError, socket.timeout):
            reply = b""
    assert not reply.startswith(b"HTTP/1.1 200")


def test_certificate_is_made_once_and_kept(tmp_path):
    first = ensure_certificate(tmp_path)
    second = ensure_certificate(tmp_path)
    assert first == second and len(first[2]) == 64
