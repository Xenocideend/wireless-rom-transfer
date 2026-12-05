package com.xenocideend.wirelessromtransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class LogicTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static final List<String> ROOTS = Arrays.asList("/storage/1234-ABCD/ROMs", "/storage/emulated/0/ES-DE");

    @Test public void filesInsideTheGameFoldersAreAllowed() {
        assertTrue(SafePaths.isAllowed("/storage/1234-ABCD/ROMs/gba/Pokemon Red.gba", ROOTS));
        assertTrue(SafePaths.isAllowed("/storage/emulated/0/ES-DE/downloaded_media/gba/covers/x.png", ROOTS));
    }

    @Test public void anythingElseIsRefused() {
        assertFalse(SafePaths.isAllowed("/storage/1234-ABCD/ROMs/../Android/data/x", ROOTS));
        assertFalse(SafePaths.isAllowed("/storage/1234-ABCD/ROMsX/gba/a.gba", ROOTS));
        assertFalse(SafePaths.isAllowed("/storage/1234-ABCD/ROMs", ROOTS));
        assertFalse(SafePaths.isAllowed("/storage/emulated/0/Download/a.apk", ROOTS));
        assertFalse(SafePaths.isAllowed("storage/1234-ABCD/ROMs/gba/a.gba", ROOTS));
        assertFalse(SafePaths.isAllowed("/storage/1234-ABCD/ROMs/./gba/a.gba", ROOTS));
        assertFalse(SafePaths.isAllowed(null, ROOTS));
        assertFalse(SafePaths.isAllowed("/storage/1234-ABCD/ROMs/gba/a.gba", Arrays.asList("", null)));
    }

    @Test public void fingerprintIsSha256HexAndItsShortForm() {
        String hex = Fingerprint.sha256Hex("abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hex);
        assertEquals("ba78 16bf 8f01 cfea", Fingerprint.shortForm(hex));
        assertEquals("", Fingerprint.shortForm("abc"));
    }

    private static java.security.cert.X509Certificate testCertificate() throws Exception {
        try (java.io.InputStream in = LogicTest.class.getResourceAsStream("/test-cert.pem")) {
            return (java.security.cert.X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
    }

    private static final String TEST_PIN = "b4f48decc20a2df326c1692361d7132c00d6910ec82884a6b379f4572622421c";

    @Test public void thePinnedCertificateIsTrustedAndRecorded() throws Exception {
        PinnedTrust trust = new PinnedTrust(TEST_PIN.toUpperCase());
        trust.checkServerTrusted(new java.security.cert.X509Certificate[] {testCertificate()}, "ECDHE_ECDSA");
        assertEquals(TEST_PIN, trust.seenFingerprint());
    }

    @Test public void anyOtherCertificateIsRefused() throws Exception {
        PinnedTrust trust = new PinnedTrust("00" + TEST_PIN.substring(2));
        try {
            trust.checkServerTrusted(new java.security.cert.X509Certificate[] {testCertificate()}, "ECDHE_ECDSA");
            throw new AssertionError("a certificate that does not match the pin was accepted");
        } catch (java.security.cert.CertificateException expected) {
            assertTrue(expected.getMessage().contains("changed"));
        }
    }

    @Test public void withNoPinYetTheCertificateIsAcceptedAndItsFingerprintKept() throws Exception {
        PinnedTrust trust = new PinnedTrust("");
        trust.checkServerTrusted(new java.security.cert.X509Certificate[] {testCertificate()}, "ECDHE_ECDSA");
        assertEquals(TEST_PIN, trust.seenFingerprint());
    }

    @Test public void typedAddressesGetTheDefaultPort() {
        assertEquals("192.168.1.20:8765", PairActivity.normaliseAddress(" 192.168.1.20 "));
        assertEquals("100.101.102.103:9000", PairActivity.normaliseAddress("https://100.101.102.103:9000/"));
        assertEquals("media-center:8765", PairActivity.normaliseAddress("media-center"));
        assertEquals("", PairActivity.normaliseAddress("  "));
    }

    @Test public void folderPathsLoseTrailingSlashes() {
        assertEquals("/storage/1234-ABCD/ROMs", AppSettings.trimSlash(" /storage/1234-ABCD/ROMs// "));
        assertEquals("/", AppSettings.trimSlash("/"));
    }

    @Test public void romFilesAreListedRelativeToTheSystemFolderWithoutPartFiles() throws Exception {
        File gba = temp.newFolder("ROMs", "gba");
        write(new File(gba, "Game.gba"), "1234");
        write(new File(gba, "_hacks/Hack.gba"), "12");
        write(new File(gba, "Half.gba.part"), "1");
        Map<String, Long> files = DeviceScanner.romFiles(gba);
        assertEquals(2, files.size());
        assertEquals(Long.valueOf(4), files.get("Game.gba"));
        assertEquals(Long.valueOf(2), files.get("_hacks/Hack.gba"));
    }

    @Test public void mediaKeysMatchWhatThePcExpects() throws Exception {
        File gba = temp.newFolder("downloaded_media", "gba");
        write(new File(gba, "covers/Game (USA).png"), "123");
        write(new File(gba, "covers/_hacks/Hack.v1.2.png"), "1");
        Map<String, Long> media = DeviceScanner.mediaFiles(gba);
        assertEquals(Long.valueOf(3), media.get("covers|Game (USA)"));
        assertEquals(Long.valueOf(1), media.get("covers|_hacks/Hack.v1.2"));
    }

    @Test public void gamelistPathsAreReadAndUnescaped() throws Exception {
        File gamelist = temp.newFile("gamelist.xml");
        write(gamelist, "<gameList><game><path>./Tom &amp; Jerry.gba</path></game><game><path>_hacks/X.gba</path></game></gameList>");
        assertEquals(Arrays.asList("Tom & Jerry.gba", "_hacks/X.gba"), DeviceScanner.gamelistPaths(gamelist));
        assertTrue(DeviceScanner.gamelistPaths(new File(temp.getRoot(), "missing.xml")).isEmpty());
    }

    @Test public void romsFolderOnTheCardIsFoundBeforeInternalStorage() throws Exception {
        File storage = temp.newFolder("storage");
        new File(storage, "1234-ABCD/ROMs/gba").mkdirs();
        new File(storage, "emulated/0/ROMs").mkdirs();
        new File(storage, "emulated/0/ES-DE/gamelists").mkdirs();
        assertEquals(new File(storage, "1234-ABCD/ROMs").getAbsolutePath(), StorageFinder.findRomRoot(storage));
        assertEquals(new File(storage, "emulated/0/ES-DE").getAbsolutePath(), StorageFinder.findEsdeHome(storage));
    }

    @Test public void customMediaFolderIsReadFromEsdeSettings() throws Exception {
        File settings = temp.newFile("es_settings.xml");
        write(settings, "<?xml version=\"1.0\"?>\n<string name=\"MediaDirectory\" value=\"/storage/1234-ABCD/ES-DE/downloaded_media/\" />\n");
        assertEquals("/storage/1234-ABCD/ES-DE/downloaded_media", EsdeSettings.mediaDirectory(settings));
    }

    @Test public void defaultMediaFolderWhenEsdeSettingIsEmptyRelativeOrMissing() throws Exception {
        assertEquals("", EsdeSettings.mediaDirectoryFrom("<string name=\"MediaDirectory\" value=\"\" />"));
        assertEquals("", EsdeSettings.mediaDirectoryFrom("<string name=\"MediaDirectory\" value=\"%ESPATH%/media\" />"));
        assertEquals("", EsdeSettings.mediaDirectoryFrom("<string name=\"ROMDirectory\" value=\"/storage/X/ROMs\" />"));
        assertEquals("", EsdeSettings.mediaDirectory(new File(temp.getRoot(), "missing.xml")));
        assertEquals("/a/Tom & Jerry", EsdeSettings.mediaDirectoryFrom("<string name=\"MediaDirectory\" value=\"/a/Tom &amp; Jerry\" />"));
    }

    @Test public void mediaOnTheCardIsAnAllowedFolderButNothingElseIs() {
        List<String> roots = AppSettings.gameRoots("/storage/1234-ABCD/ROMs", "/storage/emulated/0/ES-DE",
            "/storage/1234-ABCD/ES-DE/downloaded_media");
        assertTrue(SafePaths.isAllowed("/storage/1234-ABCD/ES-DE/downloaded_media/atari2600/covers/Game.png", roots));
        assertFalse(SafePaths.isAllowed("/storage/1234-ABCD/ES-DE/settings/es_settings.xml", roots));
        assertEquals(2, AppSettings.gameRoots("/r", "/e", "/e/downloaded_media").size());
    }

    @Test public void gameDetailsLineAndSearch() throws Exception {
        GameItem game = new GameItem("gba", new JSONObject().put("key", "Pokemon Red.gba").put("name", "Pokémon Red")
            .put("size", 8388608).put("releasedate", "19980928T000000").put("genre", "RPG").put("players", "1"));
        assertEquals("1998  ·  RPG  ·  1 player  ·  8.0 MB", game.metaLine());
        assertTrue(game.matches("poké"));
        assertTrue(game.matches("red.gba"));
        assertFalse(game.matches("zelda"));
        assertFalse(game.onDevice());
    }

    private static void write(File file, String text) throws Exception {
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
