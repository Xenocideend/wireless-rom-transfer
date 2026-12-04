package com.xenocideend.wirelessromtransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

public class RemovalFoldersTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void emptyGameFolderAndItsEmptySubfoldersGo() throws Exception {
        File system = temp.newFolder("ROMs", "ps3");
        File game = new File(system, "Some Game (USA).ps3");
        assertTrue(new File(game, "PS3_GAME/USRDIR").mkdirs());
        assertEquals(3, SafePaths.removeEmptyFolders(game, system));
        assertFalse(game.exists());
        assertTrue(system.isDirectory());
    }

    @Test
    public void gameFolderWithSomethingLeftStays() throws Exception {
        File system = temp.newFolder("ROMs", "ps3");
        File game = new File(system, "Some Game (USA).ps3");
        assertTrue(new File(game, "saves").mkdirs());
        assertTrue(new File(game, "saves/slot1.sav").createNewFile());
        assertEquals(0, SafePaths.removeEmptyFolders(game, system));
        assertTrue(new File(game, "saves/slot1.sav").isFile());
    }

    @Test
    public void theSystemFolderItselfIsNeverRemoved() throws Exception {
        File system = temp.newFolder("ROMs", "gamegear");
        assertEquals(0, SafePaths.removeEmptyFolders(system, system));
        assertTrue(system.isDirectory());
    }

    @Test
    public void aFolderOutsideTheSystemFolderIsNeverRemoved() throws Exception {
        File system = temp.newFolder("ROMs", "gamegear");
        File elsewhere = temp.newFolder("ROMs", "gb", "_translations");
        assertEquals(0, SafePaths.removeEmptyFolders(elsewhere, system));
        assertTrue(elsewhere.isDirectory());
    }

    @Test
    public void aFileIsNotAFolderGame() throws Exception {
        File system = temp.newFolder("ROMs", "gamegear");
        File shared = new File(system, "_translations");
        assertTrue(shared.mkdirs());
        File rom = new File(shared, "Game.zip");
        assertTrue(rom.createNewFile());
        assertEquals(0, SafePaths.removeEmptyFolders(rom, system));
        assertTrue(rom.delete());
        assertTrue("a shared folder left empty by a removed game stays", shared.isDirectory());
    }
}
