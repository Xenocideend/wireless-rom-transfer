from pathlib import Path

import pytest

from wireless_rom_transfer.esde_systems import System, load_systems
from wireless_rom_transfer.gamelist import escape_xml, read_gamelist, rewrite_path
from wireless_rom_transfer.library_scanner import LibraryConfig, scan_library, scan_system

GAMELIST = """<?xml version="1.0"?>
<alternativeEmulator>
\t<label>Gearcoleco</label>
</alternativeEmulator>
<gameList>
\t<game>
\t\t<path>./Tom &amp; Jerry's Quest.gba</path>
\t\t<name>Tom &amp; Jerry's Quest</name>
\t\t<desc>Cat &amp; mouse.</desc>
\t\t<genre/>
\t</game>
\t<game>
\t\t<path>./sub/Deep Game.gba</path>
\t\t<name>Deep Game</name>
\t</game>
\t<game>
\t\t<path>./Gone.gba</path>
\t\t<name>Gone</name>
\t</game>
</gameList>
"""


def write(path: Path, data: bytes | str = b"x" * 10) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data.encode() if isinstance(data, str) else data)


@pytest.fixture
def library(tmp_path):
    roms, home, media = tmp_path / "roms", tmp_path / "home", tmp_path / "media"
    write(roms / "gba" / "Tom & Jerry's Quest.gba")
    write(roms / "gba" / "sub" / "Deep Game.gba")
    write(roms / "gba" / "Unlisted.gba")
    write(roms / "gba" / "notes.txt")
    write(roms / "gba" / "gamelist.xml")
    write(home / "gamelists" / "gba" / "gamelist.xml", "﻿" + GAMELIST)
    write(media / "gba" / "covers" / "Tom & Jerry's Quest.png")
    write(media / "gba" / "screenshots" / "Tom & Jerry's Quest.jpg")
    write(media / "gba" / "covers" / "sub" / "Deep Game.png")

    write(roms / "psx" / "Disc Game.cue", 'FILE "Disc Game (Track 1).bin" BINARY\n  TRACK 01 MODE2/2352\n')
    write(roms / "psx" / "Disc Game (Track 1).bin")
    write(roms / "psx" / "Multi.m3u", "Multi (Disc 1).chd\nMulti (Disc 2).chd\n")
    write(roms / "psx" / "Multi (Disc 1).chd")
    write(roms / "psx" / "Multi (Disc 2).chd")
    write(roms / "ps3" / "Folder Game.ps3" / "PS3_GAME" / "data.bin", b"y" * 5)
    write(roms / "md" / "Sonic.md")

    systems = {
        "gba": System("gba", "Game Boy Advance", frozenset({".gba"})),
        "psx": System("psx", "PlayStation", frozenset({".cue", ".bin", ".chd", ".m3u"})),
        "ps3": System("ps3", "PlayStation 3", frozenset({".ps3"})),
        "md": System("md", "Mega Drive", frozenset({".md"})),
        "nes": System("nes", "NES", frozenset({".nes"})),
    }
    return LibraryConfig(roms, home, media), systems


def test_games_found_including_subfolders_and_md_extension(library):
    config, systems = library
    assert {g.rel_path for g in scan_system(config, systems["gba"]).games} == {
        "Tom & Jerry's Quest.gba", "sub/Deep Game.gba", "Unlisted.gba",
    }
    assert [g.rel_path for g in scan_system(config, systems["md"]).games] == ["Sonic.md"]


def test_metadata_unescaped_and_two_root_gamelist_read(library):
    config, systems = library
    game = next(g for g in scan_system(config, systems["gba"]).games if g.rel_path.startswith("Tom"))
    assert game.display_name == "Tom & Jerry's Quest"
    assert game.metadata.fields["desc"] == "Cat & mouse."
    assert game.metadata.fields["genre"] == ""


def test_media_found_by_stem_including_subfolder(library):
    config, systems = library
    games = {g.rel_path: g for g in scan_system(config, systems["gba"]).games}
    assert set(games["Tom & Jerry's Quest.gba"].media) == {"covers", "screenshots"}
    assert games["sub/Deep Game.gba"].media == {"covers": "gba/covers/sub/Deep Game.png"}
    assert games["Unlisted.gba"].media == {}


def test_unlisted_game_has_no_metadata_and_orphan_entry_reported(library):
    config, systems = library
    scan = scan_system(config, systems["gba"])
    assert next(g for g in scan.games if g.rel_path == "Unlisted.gba").metadata is None
    assert [o.path for o in scan.orphan_entries] == ["Gone.gba"]


def test_junk_counted_not_listed(library):
    config, systems = library
    assert scan_system(config, systems["gba"]).skipped_files == 2


def test_disc_files_belong_to_their_cue_or_m3u(library):
    config, systems = library
    games = {g.rel_path: g for g in scan_system(config, systems["psx"]).games}
    assert set(games) == {"Disc Game.cue", "Multi.m3u"}
    assert games["Disc Game.cue"].companions == ["Disc Game (Track 1).bin"]
    assert games["Multi.m3u"].companions == ["Multi (Disc 1).chd", "Multi (Disc 2).chd"]


def test_folder_game_is_one_entry_with_total_size(library):
    config, systems = library
    (game,) = scan_system(config, systems["ps3"]).games
    assert (game.rel_path, game.is_folder, game.size) == ("Folder Game.ps3", True, 5)


def test_systems_without_a_folder_are_left_out(library):
    config, systems = library
    assert set(scan_library(config, systems)) == {"gba", "psx", "ps3", "md"}


def test_rewrite_path_changes_only_path_and_escapes_ampersand(library):
    config, _ = library
    entry = read_gamelist(config.esde_home / "gamelists" / "gba" / "gamelist.xml")[0]
    out = rewrite_path(entry, "Tom & Jerry's Quest (2).gba")
    assert "<path>./Tom &amp; Jerry's Quest (2).gba</path>" in out
    assert out.replace("Quest (2).gba", "Quest.gba") == entry.raw
    assert escape_xml("a'b\"c") == "a'b\"c"


def make_junction(link: Path, target: Path) -> bool:
    import subprocess
    run = subprocess.run(["cmd", "/c", "mklink", "/J", str(link), str(target)], capture_output=True, text=True)
    return run.returncode == 0


def test_a_link_leading_outside_the_library_is_not_followed(library, tmp_path):
    config, systems = library
    outside = tmp_path / "rom-variants" / "gba"
    write(outside / "Variant Only.gba")
    if not make_junction(config.roms_dir / "gba" / "sneaky", outside):
        pytest.skip("cannot create a junction here")
    scan = scan_system(config, systems["gba"])
    assert "Variant Only.gba" not in {Path(g.rel_path).name for g in scan.games}
    assert not any(g.rel_path.startswith("sneaky") for g in scan.games)


def test_a_link_inside_the_library_that_stays_inside_is_still_followed(library, tmp_path):
    config, systems = library
    if not make_junction(config.roms_dir / "gba" / "alias", config.roms_dir / "gba" / "sub"):
        pytest.skip("cannot create a junction here")
    assert any(g.rel_path == "alias/Deep Game.gba" for g in scan_system(config, systems["gba"]).games)


def test_library_inside_a_never_scan_folder_is_refused(library, tmp_path):
    config, systems = library
    blocked = LibraryConfig(config.roms_dir, config.esde_home, config.media_dir, (tmp_path,))
    with pytest.raises(ValueError, match="never to be scanned"):
        scan_system(blocked, systems["gba"])
    fine = LibraryConfig(config.roms_dir, config.esde_home, config.media_dir, (tmp_path / "rom-variants",))
    assert scan_system(fine, systems["gba"]).games


def test_media_folder_inside_a_never_scan_folder_is_refused_too(library):
    config, systems = library
    blocked = LibraryConfig(config.roms_dir, config.esde_home, config.media_dir, (config.media_dir,))
    with pytest.raises(ValueError, match="never to be scanned"):
        scan_system(blocked, systems["gba"])


def test_a_folder_that_only_starts_with_the_same_letters_is_not_inside(tmp_path):
    from wireless_rom_transfer.library_scanner import is_inside
    (tmp_path / "roms").mkdir()
    (tmp_path / "roms-variants").mkdir()
    assert is_inside(tmp_path / "roms", tmp_path / "roms")
    assert not is_inside(tmp_path / "roms-variants", tmp_path / "roms")
    assert is_inside(tmp_path / "roms" / "gba", tmp_path / "roms")


def test_a_junction_into_a_never_scan_folder_inside_the_library_is_skipped(library, tmp_path):
    config, systems = library
    variants = config.roms_dir / "gba" / "_real-variants-folder"
    write(variants / "Variant Rom.gba")
    blocked = LibraryConfig(config.roms_dir, config.esde_home, config.media_dir, (variants,))
    scan = scan_system(blocked, systems["gba"])
    assert not any("Variant Rom" in g.rel_path for g in scan.games)


def test_load_systems_later_file_overrides(tmp_path):
    a, b = tmp_path / "a.xml", tmp_path / "b.xml"
    a.write_text("<systemList><system><name>snes</name><fullname>A</fullname><extension>.sfc .SFC</extension></system></systemList>")
    b.write_text("<systemList><system><name>snes</name><fullname>B</fullname><extension>.smc</extension></system></systemList>")
    systems = load_systems(a, b, tmp_path / "missing.xml")
    assert systems["snes"].fullname == "B" and systems["snes"].extensions == {".smc"}
