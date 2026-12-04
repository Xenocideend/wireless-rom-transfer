import json
import pickle
import socket
import ssl
import urllib.request
from pathlib import Path

import pytest

from wireless_rom_transfer.esde_finder import find_esde
from wireless_rom_transfer.library_store import CACHE_VERSION, LibraryStore
from wireless_rom_transfer.server_settings import ServerSettings, load_settings, save_settings
from wireless_rom_transfer.takeover import DEVICES, take_over
from wireless_rom_transfer.windows_integration import firewall_add_arguments, launch_command

SYSTEMS_XML = ("<systemList><system><name>gba</name><fullname>Game Boy Advance</fullname>"
               "<extension>.gba .zip</extension></system><system><name>nes</name><fullname>NES</fullname>"
               "<extension>.nes</extension></system></systemList>")


def write(path: Path, data="x"):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data.encode() if isinstance(data, str) else data)
    return path


@pytest.fixture
def library(tmp_path):
    roms, home = tmp_path / "roms", tmp_path / "ES-DE"
    write(roms / "gba" / "Game One.gba", b"1" * 100)
    write(roms / "gba" / "Game Two.zip", b"2" * 50)
    write(roms / "nes" / "readme.txt")
    systems = write(tmp_path / "es_systems.xml", SYSTEMS_XML)
    (home / "gamelists").mkdir(parents=True)
    return ServerSettings(str(roms), str(home), str(home / "downloaded_media"), [str(systems)])


# settings


def test_settings_round_trip_and_ignore_unknown_keys(tmp_path):
    settings = ServerSettings(roms_dir="D:/Roms", port=9000, setup_done=True)
    save_settings(settings, tmp_path)
    saved = json.loads((tmp_path / "settings.json").read_text())
    saved["from_an_older_version"] = 1
    (tmp_path / "settings.json").write_text(json.dumps(saved))
    assert load_settings(tmp_path) == settings
    assert load_settings(tmp_path / "missing") == ServerSettings()


def test_folder_problems_name_what_is_missing(tmp_path, library):
    assert library.folder_problems() == []
    empty = ServerSettings()
    problems = empty.folder_problems()
    assert len(problems) == 3 and "ROM folder" in problems[0]
    library.never_scan_folders = [library.roms_dir]
    assert any("never to be scanned" in p for p in library.folder_problems())


# finding ES-DE


def test_find_esde_reads_its_settings(tmp_path):
    home, install = tmp_path / "home", tmp_path / "Program Files" / "ES-DE"
    write(home / "ES-DE" / "settings" / "es_settings.xml",
          '<string name="MediaDirectory" value="D:/ES-DE/downloaded_media" />\n'
          '<string name="ROMDirectory" value="D:\\Roms" />')
    write(home / "ES-DE" / "custom_systems" / "es_systems.xml", SYSTEMS_XML)
    write(install / "resources" / "systems" / "windows" / "es_systems.xml", SYSTEMS_XML)
    found = find_esde(home, [install])
    assert found.esde_home.endswith("home/ES-DE")
    assert found.roms_dir == "D:/Roms"
    assert found.media_dir == "D:/ES-DE/downloaded_media"
    assert [Path(f).parent.name for f in found.systems_files] == ["windows", "custom_systems"]


def test_find_esde_defaults_when_settings_say_nothing(tmp_path):
    home = tmp_path / "home"
    (home / "ES-DE" / "gamelists").mkdir(parents=True)
    found = find_esde(home, [])
    assert found.roms_dir == str(home / "ROMs").replace("\\", "/")
    assert found.media_dir.endswith("ES-DE/downloaded_media")
    assert found.systems_files == []


def test_find_esde_finds_nothing_without_esde(tmp_path):
    found = find_esde(tmp_path, [])
    assert (found.esde_home, found.roms_dir, found.systems_files) == ("", "", [])


# taking over from ROCKNIX Sync


def make_old(old: Path):
    write(old / "library-server-cert.pem", "CERT")
    write(old / "library-server-key.pem", "KEY")
    write(old / "handheld-app-devices.json", '[{"id": "a", "name": "Duo", "token_hash": "h", "paired_at": "t"}]')
    write(old / "settings.json", json.dumps({
        "roms_dir": "D:/Roms", "esde_home": "C:/ES-DE", "media_dir": "D:/media", "systems_files": ["s.xml"],
        "never_scan_folders": ["D:/rom-variants"], "handheld_app_port": 8770, "bios_dir": "ignored"}))


def test_takeover_copies_certificate_devices_and_folders(tmp_path):
    old, new = tmp_path / "old", tmp_path / "new"
    make_old(old)
    settings = ServerSettings()
    done = take_over(old, new, settings)
    assert done and done.folders_found
    assert (new / "library-server-cert.pem").read_text() == "CERT"
    assert (new / "library-server-key.pem").read_text() == "KEY"
    assert json.loads((new / DEVICES).read_text())[0]["name"] == "Duo"
    assert (settings.roms_dir, settings.port, settings.never_scan_folders) == ("D:/Roms", 8770, ["D:/rom-variants"])
    assert sorted(p.name for p in old.iterdir()) == sorted(
        ["library-server-cert.pem", "library-server-key.pem", "handheld-app-devices.json", "settings.json"]), \
        "ROCKNIX Sync's files stay where they were"


def test_takeover_never_overwrites_what_this_app_has(tmp_path):
    old, new = tmp_path / "old", tmp_path / "new"
    make_old(old)
    write(new / "library-server-cert.pem", "MINE")
    write(new / "library-server-key.pem", "MINE-KEY")
    write(new / DEVICES, "[]")
    settings = ServerSettings(roms_dir="E:/Games")
    done = take_over(old, new, settings)
    assert not done
    assert (new / "library-server-cert.pem").read_text() == "MINE"
    assert (new / DEVICES).read_text() == "[]"
    assert settings.roms_dir == "E:/Games"


def test_takeover_skips_half_a_certificate(tmp_path):
    old, new = tmp_path / "old", tmp_path / "new"
    write(old / "library-server-cert.pem", "CERT")
    take_over(old, new, ServerSettings())
    assert not (new / "library-server-cert.pem").exists()


def test_takeover_without_rocknix_sync_does_nothing(tmp_path):
    assert not take_over(tmp_path / "nothing", tmp_path / "new", ServerSettings())


# the library store


def test_scan_finds_games_and_survives_a_restart(tmp_path, library):
    store = LibraryStore(tmp_path / "data", lambda: library)
    lines = []
    assert store.scan(lines.append) == 2
    assert [g.rel_path for g in store.scans["gba"].games] == ["Game One.gba", "Game Two.zip"]
    assert lines == ["Scanning Game Boy Advance (1 of 2)", "Scanning NES (2 of 2)"]
    again = LibraryStore(tmp_path / "data", lambda: library)
    assert again.game_count() == 2 and again.scanned_at == store.scanned_at
    assert again.fullnames()["gba"] == "Game Boy Advance"


def test_a_cache_from_another_version_is_ignored(tmp_path, library):
    data = tmp_path / "data"
    data.mkdir()
    (data / "library-cache.pickle").write_bytes(pickle.dumps((CACHE_VERSION + 1, 1.0, {"gba": None})))
    assert LibraryStore(data, lambda: library).scans == {}
    (data / "library-cache.pickle").write_bytes(b"not a pickle")
    assert LibraryStore(data, lambda: library).scans == {}


def test_a_failed_scan_keeps_the_old_library(tmp_path, library):
    store = LibraryStore(tmp_path / "data", lambda: library)
    store.scan()
    library.never_scan_folders = [library.roms_dir]
    with pytest.raises(ValueError):
        store.scan()
    assert store.game_count() == 2


# Windows


def test_launch_command_starts_hidden_in_the_tray():
    assert launch_command(True, "C:/Apps/WRT/WirelessRomTransfer.exe") == '"C:/Apps/WRT/WirelessRomTransfer.exe" --tray'
    source = launch_command(False, "C:/Python312/python.exe")
    assert source.endswith('pythonw.exe" -m wireless_rom_transfer --tray')


def test_firewall_rule_is_private_and_limited_to_home_and_tailscale():
    rule = firewall_add_arguments("C:/x/app.exe")
    assert 'program="C:/x/app.exe"' in rule
    assert "profile=private" in rule and "remoteip=LocalSubnet,100.64.0.0/10" in rule
    assert "dir=in" in rule and "protocol=TCP" in rule


# the window and the wizard


def free_port():
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


@pytest.fixture
def qapp():
    from PySide6.QtWidgets import QApplication
    return QApplication.instance() or QApplication([])


def call(port, path, body=None, token=""):
    context = ssl.create_default_context()
    context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
    request = urllib.request.Request(f"https://127.0.0.1:{port}{path}", method="POST" if body is not None else "GET",
                                     data=json.dumps(body).encode() if body is not None else None,
                                     headers={"Content-Type": "application/json", "Authorization": f"Bearer {token}"})
    with urllib.request.urlopen(request, context=context, timeout=10) as response:
        return json.loads(response.read())


def wait_for(qapp, condition, seconds=20):
    import time
    end = time.time() + seconds
    while not condition() and time.time() < end:
        qapp.processEvents()
        time.sleep(0.02)
    return condition()


def test_wizard_sets_up_scans_and_a_handheld_pairs(qapp, tmp_path, library, monkeypatch):
    from wireless_rom_transfer import windows_integration
    from wireless_rom_transfer.takeover import Takeover
    from wireless_rom_transfer.ui import setup_wizard
    from wireless_rom_transfer.ui.controller import Controller
    from wireless_rom_transfer.ui.setup_wizard import SetupWizard

    started_with_windows = []
    monkeypatch.setattr(windows_integration, "set_start_with_windows", started_with_windows.append)
    monkeypatch.setattr(windows_integration, "starts_with_windows", lambda: False)
    monkeypatch.setattr(windows_integration, "firewall_rule_exists", lambda: True)
    monkeypatch.setattr(setup_wizard, "find_esde", lambda: pytest.fail("folders were already known"))
    controller = Controller(tmp_path / "data")
    controller.settings = library
    controller.settings.port = free_port()
    roms = library.roms_dir
    wizard = SetupWizard(controller, Takeover())
    wizard.show()
    try:
        wizard.next()                                   # welcome to folders
        folders = wizard.currentPage()
        assert folders.roms.text() == library.roms_dir
        folders.roms.setText(str(tmp_path / "no-such-folder"))
        wizard.next()
        assert wizard.currentPage() is folders and "ROM folder" in folders.problems.text()
        folders.roms.setText(roms)
        wizard.next()                                   # to network
        assert wizard.currentPage() is not folders, folders.problems.text()
        wizard.next()                                   # to scan
        scan = wizard.currentPage()
        assert wait_for(qapp, scan.isComplete), scan.progress.text()
        assert scan.progress.text() == "Found 2 games in 1 systems."
        assert started_with_windows == [True]
        wizard.next()                                   # to pairing, which starts the server
        assert controller.running
        port = controller.server.port
        assert call(port, "/api/hello")["app"] == "Wireless ROM Transfer Tool"
        code = controller.pairing.new_code()
        token = call(port, "/api/pair", {"code": code, "device_name": "Test Duo"})["token"]
        systems = call(port, "/api/systems", token=token)["systems"]
        assert systems == [{"name": "gba", "fullname": "Game Boy Advance", "games": 2}]
        page = wizard.currentPage()
        page._refresh()
        assert page.paired.text() == "Paired: Test Duo"
        wizard.accept()
        assert load_settings(tmp_path / "data").setup_done
    finally:
        controller.shutdown()
        wizard.close()


def test_about_shows_the_credits_and_the_licence(qapp):
    from wireless_rom_transfer.ui.about_dialog import AboutDialog

    dialog = AboutDialog()
    text = dialog.credits.toPlainText()
    assert "Not affiliated" in text and "ES-DE" in text and "Tailscale" in text and "Syncthing" in text
    dialog.show_licence()
    assert "GNU GENERAL PUBLIC LICENSE" in dialog.credits.toPlainText()


def test_a_port_in_use_says_so(qapp, tmp_path, library):
    from wireless_rom_transfer.ui.controller import Controller

    with socket.socket() as busy:
        busy.bind(("0.0.0.0", 0))
        busy.listen()
        controller = Controller(tmp_path / "data")
        controller.settings = library
        controller.settings.port = busy.getsockname()[1]
        problem = controller.start_server()
    assert "already in use" in problem and not controller.running


def test_main_window_closes_to_the_tray_and_quits_from_it(qapp, tmp_path, library, monkeypatch):
    from PySide6.QtWidgets import QApplication
    from wireless_rom_transfer.ui.controller import Controller
    from wireless_rom_transfer.ui.main_window import MainWindow

    monkeypatch.setattr(QApplication, "quit", lambda: None)
    controller = Controller(tmp_path / "data")
    controller.settings = library
    controller.settings.port = free_port()
    window = MainWindow(controller)
    window.bring_up()
    window.show_code()
    assert controller.running and len(window.code.text()) == 6
    assert window.addresses.text().startswith("Address to type on the handheld")
    window.close()
    if window.tray.isSystemTrayAvailable():
        assert controller.running and not window.isVisible()
    window.quit()
    assert not controller.running
