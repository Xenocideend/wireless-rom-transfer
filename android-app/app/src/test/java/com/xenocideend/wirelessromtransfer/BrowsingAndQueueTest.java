package com.xenocideend.wirelessromtransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class BrowsingAndQueueTest {
    private static GameItem game(String system, String name, String rating, String date, String genre, String players,
                                 String region, long size, long added) throws Exception {
        return new GameItem(system, new JSONObject().put("key", name + ".bin").put("name", name).put("rating", rating)
            .put("releasedate", date).put("genre", genre).put("players", players).put("region", region)
            .put("size", size).put("added", added));
    }

    private static List<String> names(List<GameItem> games) {
        List<String> out = new ArrayList<>();
        for (GameItem game : games) {
            out.add(game.name);
        }
        return out;
    }

    private static List<GameItem> library() throws Exception {
        return Arrays.asList(
            game("snes", "Zeta", "0.9", "19950101T000000", "Action / Platform", "1-2", "USA", 300, 50),
            game("snes", "alpha", "0.5", "19920101T000000", "RPG", "1", "Japan", 100, 300),
            game("snes", "Mid", "", "", "Puzzle, Action", "4", "Europe", 200, 100),
            game("snes", "Beta", "0.75", "19990101T000000", "RPG", "1-4", "USA", 400, 200));
    }

    @Test public void starsShowTheScoreInHalves() throws Exception {
        assertEquals("★★★★½", game("x", "a", "0.9", "", "", "", "", 0, 0).stars());
        assertEquals("★★★★☆", game("x", "a", "0.8", "", "", "", "", 0, 0).stars());
        assertEquals("★★☆☆☆", game("x", "a", "0.4", "", "", "", "", 0, 0).stars());
        assertEquals("★★★★★", game("x", "a", "1", "", "", "", "", 0, 0).stars());
        assertEquals("☆☆☆☆☆", game("x", "a", "0", "", "", "", "", 0, 0).stars());
        assertEquals("", game("x", "a", "", "", "", "", "", 0, 0).stars());
        assertEquals("", game("x", "a", "n/a", "", "", "", "", 0, 0).stars());
    }

    @Test public void playersAndYearAreReadFromTheText() throws Exception {
        assertEquals(4, game("x", "a", "", "", "", "1-4", "", 0, 0).maxPlayers());
        assertEquals(2, game("x", "a", "", "", "", "2", "", 0, 0).maxPlayers());
        assertEquals(0, game("x", "a", "", "", "", "", "", 0, 0).maxPlayers());
        assertEquals(1995, game("x", "a", "", "19950101T000000", "", "", "", 0, 0).year());
        assertEquals(0, game("x", "a", "", "", "", "", "", 0, 0).year());
    }

    @Test public void sortOrders() throws Exception {
        LibraryFilter filter = new LibraryFilter();
        List<GameItem> games = library();
        assertEquals(Arrays.asList("alpha", "Beta", "Mid", "Zeta"), names(filter.apply(games, Collections.emptySet())));
        filter.sort = LibraryFilter.Sort.SCORE;
        assertEquals(Arrays.asList("Zeta", "Beta", "alpha", "Mid"), names(filter.apply(games, Collections.emptySet())));
        filter.sort = LibraryFilter.Sort.YEAR;
        assertEquals(Arrays.asList("alpha", "Zeta", "Beta", "Mid"), names(filter.apply(games, Collections.emptySet())));
        filter.sort = LibraryFilter.Sort.SIZE;
        assertEquals(Arrays.asList("Beta", "Zeta", "Mid", "alpha"), names(filter.apply(games, Collections.emptySet())));
        filter.sort = LibraryFilter.Sort.NEWEST;
        assertEquals(Arrays.asList("alpha", "Beta", "Mid", "Zeta"), names(filter.apply(games, Collections.emptySet())));
    }

    @Test public void filtersNarrowByGenrePlayersYearsAndRegion() throws Exception {
        List<GameItem> games = library();
        LibraryFilter filter = new LibraryFilter();
        filter.genre = "action";
        assertEquals(Arrays.asList("Mid", "Zeta"), names(filter.apply(games, Collections.emptySet())));
        filter.clearNarrowing();
        filter.minPlayers = 2;
        assertEquals(Arrays.asList("Beta", "Mid", "Zeta"), names(filter.apply(games, Collections.emptySet())));
        filter.clearNarrowing();
        filter.yearFrom = 1993;
        filter.yearTo = 1998;
        assertEquals(Collections.singletonList("Zeta"), names(filter.apply(games, Collections.emptySet())));
        assertEquals("1993-1998", filter.describe());
        filter.clearNarrowing();
        filter.region = "USA";
        assertEquals(Arrays.asList("Beta", "Zeta"), names(filter.apply(games, Collections.emptySet())));
        filter.clearNarrowing();
        assertFalse(filter.narrowed());
        assertEquals(Arrays.asList("Action", "Platform", "Puzzle", "RPG"), LibraryFilter.genres(games));
        assertEquals(Arrays.asList("Europe", "Japan", "USA"), LibraryFilter.regions(games));
    }

    @Test public void showChoicesUseStatusWantedAndNew() throws Exception {
        List<GameItem> games = library();
        games.get(0).status = "ON_DEVICE";
        games.get(2).isNew = true;
        LibraryFilter filter = new LibraryFilter();
        filter.show = LibraryFilter.Show.ON_DEVICE;
        assertEquals(Collections.singletonList("Zeta"), names(filter.apply(games, Collections.emptySet())));
        filter.show = LibraryFilter.Show.MISSING;
        assertEquals(Arrays.asList("alpha", "Beta", "Mid"), names(filter.apply(games, Collections.emptySet())));
        filter.show = LibraryFilter.Show.WANTED;
        assertEquals(Collections.singletonList("Beta"), names(filter.apply(games, new HashSet<>(Collections.singletonList("snes|Beta.bin")))));
        filter.show = LibraryFilter.Show.NEW;
        assertEquals(Collections.singletonList("Mid"), names(filter.apply(games, Collections.emptySet())));
        filter.show = LibraryFilter.Show.ALL;
        filter.query = "et";
        assertEquals(Arrays.asList("Beta", "Zeta"), names(filter.apply(games, Collections.emptySet())));
    }

    @Test public void ticksStayAcrossSystemsAndSumUp() throws Exception {
        Selection selection = new Selection();
        GameItem snes = game("snes", "A", "", "", "", "", "", 1024 * 1024, 0);
        GameItem gba = game("gba", "A", "", "", "", "", "", 1024 * 1024, 0);
        assertTrue(selection.toggle(snes));
        assertTrue(selection.toggle(gba));
        assertEquals("2 ticked in 2 systems  ·  2.0 MB  ·  1.0 GB free on the card", selection.summary(1024L * 1024 * 1024));
        assertFalse(selection.toggle(snes));
        assertEquals("1 ticked  ·  1.0 MB", selection.summary(-1));
        GameItem reloaded = game("gba", "A", "", "", "", "", "", 1024 * 1024, 0);
        reloaded.status = "ON_DEVICE";
        selection.refresh(Collections.singletonList(reloaded));
        assertTrue(selection.toDownload().isEmpty());
        assertEquals("Nothing ticked", new Selection().summary(-1));
    }

    @Test public void spaceCheckKeepsSomeRoomFree() {
        assertNull(Selection.spaceProblem(100, 100 + Selection.SPARE_BYTES));
        assertTrue(Selection.spaceProblem(101, 100 + Selection.SPARE_BYTES).startsWith("These need about"));
    }

    private static DownloadQueue.Item item(String key) {
        return new DownloadQueue.Item("snes", key, key, 10, DownloadQueue.Action.DOWNLOAD);
    }

    private static List<String> keys(DownloadQueue queue) {
        List<String> out = new ArrayList<>();
        for (DownloadQueue.Item item : queue.items()) {
            out.add(item.key + ":" + item.state);
        }
        return out;
    }

    @Test public void queueSkipsDuplicatesAndRunsInOrder() {
        DownloadQueue queue = new DownloadQueue();
        assertTrue(queue.add(item("a")));
        assertTrue(queue.add(item("b")));
        assertFalse(queue.add(item("a")));
        assertTrue(queue.add(new DownloadQueue.Item("snes", "a", "a", 10, DownloadQueue.Action.REMOVE)));
        DownloadQueue.Item first = queue.next();
        assertEquals("a", first.key);
        assertFalse("a running job can't be taken off without stopping it", queue.remove(first.id(), first.action));
        queue.finish(first, DownloadQueue.State.DONE, "Done");
        assertTrue(queue.add(item("a")));
        assertEquals(Arrays.asList("b:QUEUED", "a:QUEUED", "a:QUEUED"), keys(queue));
    }

    @Test public void queueMovesUpOnlyPastWaitingJobs() {
        DownloadQueue queue = new DownloadQueue();
        queue.add(item("a"));
        queue.add(item("b"));
        queue.add(item("c"));
        DownloadQueue.Item running = queue.next();
        assertTrue(queue.moveUp("snes|c", DownloadQueue.Action.DOWNLOAD));
        assertEquals(Arrays.asList("a:RUNNING", "c:QUEUED", "b:QUEUED"), keys(queue));
        assertFalse(queue.moveUp("snes|c", DownloadQueue.Action.DOWNLOAD));
        assertFalse(queue.moveUp(running.id(), running.action));
    }

    @Test public void pausedQueueHandsOutNothing() {
        DownloadQueue queue = new DownloadQueue();
        queue.add(item("a"));
        queue.setPaused(true);
        assertNull(queue.next());
        queue.setPaused(false);
        assertEquals("a", queue.next().key);
    }

    @Test public void savedQueuePutsARunningJobBackToWaiting() throws Exception {
        DownloadQueue queue = new DownloadQueue();
        queue.add(item("a"));
        queue.add(item("b"));
        queue.next();
        queue.setPaused(true);
        DownloadQueue loaded = new DownloadQueue();
        loaded.load(new JSONObject(queue.toJson().toString()));
        assertTrue(loaded.paused());
        assertEquals(Arrays.asList("a:QUEUED", "b:QUEUED"), keys(loaded));
        assertEquals(20, loaded.waitingBytes(DownloadQueue.Action.DOWNLOAD));
        loaded.dropWaiting();
        assertTrue(loaded.items().isEmpty());
    }

    @Test public void gamelistPathIsRelativeToTheSystemFolder() {
        assertEquals("./Game.gba", SafePaths.gamelistPath("/storage/X/ROMs/gba/Game.gba", "/storage/X/ROMs/gba"));
        assertEquals("./Disc/Game.m3u", SafePaths.gamelistPath("/storage/X/ROMs/psx/Disc/Game.m3u", "/storage/X/ROMs/psx/"));
        assertNull(SafePaths.gamelistPath("/storage/X/ROMs/gbax/Game.gba", "/storage/X/ROMs/gba"));
        assertNull(SafePaths.gamelistPath(null, "/storage/X/ROMs/gba"));
    }
}
