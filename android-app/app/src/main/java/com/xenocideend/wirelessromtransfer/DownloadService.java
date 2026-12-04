package com.xenocideend.wirelessromtransfer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.net.ssl.HttpsURLConnection;

/** Works through the download queue one game at a time, in the background, with resume and notifications. */
public class DownloadService extends Service {
    private static final String CHANNEL = "downloads";
    private static final String DONE_CHANNEL = "downloads-done";
    private static final int NOTIFICATION_ID = 1;
    private static final int DONE_NOTIFICATION_ID = 2;

    /** What the screens show about the downloads. */
    public static final class Snapshot {
        public final boolean running;
        public final boolean paused;
        public final String current;
        public final long bytesDone;
        public final long bytesTotal;
        public final int waiting;
        public final int finishedCount;
        public final List<DownloadQueue.Item> items;
        public final String lastLine;

        Snapshot(boolean running, String current, long bytesDone, long bytesTotal) {
            this.running = running;
            this.paused = QUEUE.paused();
            this.current = current;
            this.bytesDone = bytesDone;
            this.bytesTotal = bytesTotal;
            this.waiting = QUEUE.waiting();
            this.finishedCount = finished;
            this.items = QUEUE.items();
            this.lastLine = DownloadService.lastLine;
        }
    }

    public interface Listener {
        void onDownloads(Snapshot snapshot);
    }

    private enum Stop { NONE, PAUSE, CANCEL }

    private static final DownloadQueue QUEUE = new DownloadQueue();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static File saveFile;
    private static volatile Stop stop = Stop.NONE;
    private static volatile boolean running;
    private static volatile String runningId = "";
    private static volatile int finished;
    private static volatile String lastLine = "";
    private static volatile Snapshot snapshot;

    private Thread worker;
    private long lastNotify;

    /** Loads the saved queue the first time the app needs it. */
    public static synchronized void init(Context context) {
        if (saveFile != null) {
            return;
        }
        saveFile = new File(context.getFilesDir(), "download-queue.json");
        try {
            if (saveFile.isFile()) {
                QUEUE.load(new JSONObject(new String(Files.readAllBytes(saveFile.toPath()), StandardCharsets.UTF_8)));
            }
        } catch (IOException | JSONException e) {
            lastLine = "Couldn't read the saved download list: " + e.getMessage();
        }
        snapshot = new Snapshot(false, "", 0, 0);
        watchNetworks(context.getApplicationContext());
    }

    /**
     * Joining or leaving a wifi network can change which of the PC's addresses works, so the next request tries
     * the home one first again. Only real networks count, not Tailscale's VPN, which stays up through the change.
     */
    private static void watchNetworks(Context context) {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        NetworkRequest real = new NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build();
        connectivity.registerNetworkCallback(real, new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                Api.forgetWorkingAddress();
            }

            @Override
            public void onLost(Network network) {
                Api.forgetWorkingAddress();
            }
        });
    }

    private static synchronized void save() {
        if (saveFile == null) {
            return;
        }
        try {
            File temp = new File(saveFile.getPath() + ".part");
            Files.write(temp.toPath(), QUEUE.toJson().toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temp.toPath(), saveFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JSONException e) {
            lastLine = "Couldn't save the download list: " + e.getMessage();
        }
    }

    /** Queues the games and starts working. Returns how many were new to the queue. */
    public static int enqueue(Context context, Collection<GameItem> games, DownloadQueue.Action action) {
        init(context);
        int added = 0;
        for (GameItem game : games) {
            if (QUEUE.add(new DownloadQueue.Item(game.system, game.key, game.name, game.size, action))) {
                added++;
            }
        }
        // picking games is a clear go, and a pause left on from earlier would hold them with no sign why
        if (added > 0) {
            QUEUE.setPaused(false);
        }
        changed();
        start(context);
        return added;
    }

    public static boolean isQueued(GameItem game, DownloadQueue.Action action) {
        return QUEUE.isWaitingOrRunning(game.id(), action);
    }

    public static long waitingDownloadBytes() {
        return QUEUE.waitingBytes(DownloadQueue.Action.DOWNLOAD);
    }

    private static void start(Context context) {
        if (!QUEUE.paused() && QUEUE.waiting() > 0) {
            context.startForegroundService(new Intent(context, DownloadService.class));
        }
    }

    public static void pause() {
        QUEUE.setPaused(true);
        if (running) {
            stop = Stop.PAUSE;
        }
        changed();
    }

    public static void resume(Context context) {
        QUEUE.setPaused(false);
        changed();
        start(context);
    }

    /** Drops every waiting job and stops the running one (a half-done file carries on next time). */
    public static void cancelAll() {
        QUEUE.dropWaiting();
        if (running) {
            stop = Stop.CANCEL;
        }
        changed();
    }

    /** Takes a job off the list, stopping it first if it is the one running. */
    public static void remove(DownloadQueue.Item item) {
        if (item.id().equals(runningId) && item.state == DownloadQueue.State.RUNNING) {
            stop = Stop.CANCEL;
        } else {
            QUEUE.remove(item.id(), item.action);
        }
        changed();
    }

    public static void moveUp(DownloadQueue.Item item) {
        QUEUE.moveUp(item.id(), item.action);
        changed();
    }

    public static void clearFinished() {
        QUEUE.clearFinished();
        changed();
    }

    public static void addListener(Listener listener) {
        LISTENERS.add(listener);
        if (snapshot != null) {
            listener.onDownloads(snapshot);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    private static void changed() {
        save();
        Snapshot old = snapshot;
        publish(running, old == null ? "" : old.current, old == null ? 0 : old.bytesDone, old == null ? 0 : old.bytesTotal);
    }

    private static void publish(boolean isRunning, String current, long done, long total) {
        Snapshot copy = new Snapshot(isRunning, current, done, total);
        snapshot = copy;
        MAIN.post(() -> {
            for (Listener listener : LISTENERS) {
                listener.onDownloads(copy);
            }
        });
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        init(this);
        startForeground(NOTIFICATION_ID, progressNotification("Getting ready…", 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (worker == null || !worker.isAlive()) {
            running = true;
            worker = new Thread(this::work, "downloads");
            worker.start();
        }
        return START_NOT_STICKY;
    }

    private void work() {
        PowerManager.WakeLock wake = ((PowerManager) getSystemService(POWER_SERVICE))
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wirelessromtransfer:downloads");
        WifiManager.WifiLock wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE))
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "wirelessromtransfer:downloads");
        wake.acquire(12 * 60 * 60 * 1000L);
        wifi.acquire();
        int got = 0;
        int removed = 0;
        int failed = 0;
        try {
            DownloadQueue.Item item;
            while ((item = QUEUE.next()) != null) {
                stop = Stop.NONE;
                runningId = item.id();
                changed();
                String problem;
                try {
                    problem = item.action == DownloadQueue.Action.REMOVE ? removeGame(item) : downloadGame(item);
                } catch (IOException | JSONException e) {
                    problem = "Stopped: " + e.getMessage();
                }
                runningId = "";
                if (stop == Stop.PAUSE) {
                    QUEUE.finish(item, DownloadQueue.State.QUEUED, "Paused");
                } else if (stop == Stop.CANCEL) {
                    QUEUE.finish(item, DownloadQueue.State.FAILED, "Cancelled");
                    QUEUE.remove(item.id(), item.action);
                } else if (problem == null || problem.startsWith("Done")) {
                    QUEUE.finish(item, DownloadQueue.State.DONE, problem == null ? "Done" : problem);
                    if (item.action == DownloadQueue.Action.REMOVE) {
                        removed++;
                    } else {
                        got++;
                    }
                    finished++;
                } else {
                    QUEUE.finish(item, DownloadQueue.State.FAILED, problem);
                    failed++;
                    finished++;
                }
                lastLine = item.name + ": " + item.message;
                changed();
            }
        } finally {
            running = false;
            wifi.release();
            wake.release();
            publish(false, "", 0, 0);
            if (got + removed + failed > 0 && !QUEUE.paused()) {
                notifyDone(got, removed, failed);
            }
            MAIN.post(this::restartOrStop);
        }
    }

    /** A game queued just as the worker was finishing would otherwise wait until the next one is added. */
    private synchronized void restartOrStop() {
        if (worker != null && worker.isAlive()) {
            return;
        }
        if (!QUEUE.paused() && QUEUE.waiting() > 0) {
            running = true;
            worker = new Thread(this::work, "downloads");
            worker.start();
            return;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private JSONObject planFor(Api api, AppSettings settings, DownloadQueue.Item item) throws IOException, JSONException {
        JSONObject device = new JSONObject().put("rom_root", settings.romRoot())
            .put("gamelist_root", settings.gamelistRoot()).put("media_root", settings.mediaRoot());
        return api.plan(item.system, new JSONArray().put(item.key), device);
    }

    /** Gets one game. Returns null when it all arrived, "Done, but ..." for a missing picture, else the problem. */
    private String downloadGame(DownloadQueue.Item item) throws IOException, JSONException {
        AppSettings settings = new AppSettings(this);
        Api api = Api.fromSettings(settings);
        JSONObject plan = planFor(api, settings, item);
        JSONArray games = plan.getJSONArray("games");
        if (games.length() == 0) {
            return "The PC doesn't have this game any more";
        }
        JSONObject game = games.getJSONObject(0);
        List<String> roots = Arrays.asList(settings.romRoot(), settings.esdeHome());
        JSONArray files = game.getJSONArray("files");
        long total = 0;
        long romBytes = 0;
        for (int f = 0; f < files.length(); f++) {
            JSONObject file = files.getJSONObject(f);
            total += file.getLong("size");
            if (!"media".equals(file.optString("kind")) && !new File(file.getString("device_path")).isFile()) {
                romBytes += file.getLong("size");
            }
        }
        String space = Selection.spaceProblem(romBytes, freeBytes(settings.romRoot()));
        if (space != null) {
            return "Not enough space. " + space;
        }
        long[] done = {0};
        String mediaProblem = null;
        for (int f = 0; f < files.length(); f++) {
            if (stop != Stop.NONE) {
                return "Stopped";
            }
            JSONObject file = files.getJSONObject(f);
            String path = file.getString("device_path");
            if (!SafePaths.isAllowed(path, roots)) {
                return "Skipped a file outside this handheld's game folders (" + path + ")";
            }
            String problem = downloadFile(api, file, item.name, done, total);
            if (problem != null) {
                if (!"media".equals(file.optString("kind"))) {
                    return problem;
                }
                mediaProblem = problem;
            }
        }
        if (!game.isNull("gamelist_entry")) {
            String path = plan.getString("gamelist_file");
            String entry = game.getString("gamelist_entry");
            changeGamelist(settings, path, existing -> api.mergeGamelist(existing, new JSONArray().put(entry)), true);
        }
        return mediaProblem == null ? null : "Done, but a picture or video didn't come: " + mediaProblem;
    }

    /** Deletes the game's ROM, discs, pictures and video, then takes it out of ES-DE's gamelist. */
    private String removeGame(DownloadQueue.Item item) throws IOException, JSONException {
        AppSettings settings = new AppSettings(this);
        Api api = Api.fromSettings(settings);
        JSONObject plan = planFor(api, settings, item);
        JSONArray games = plan.getJSONArray("games");
        if (games.length() == 0) {
            return "The PC doesn't have this game any more, so this app can't tell which files are its";
        }
        JSONObject game = games.getJSONObject(0);
        List<String> roots = Arrays.asList(settings.romRoot(), settings.esdeHome());
        String systemFolder = settings.romRoot() + "/" + item.system;
        JSONArray files = game.getJSONArray("files");
        File gameFolder = new File(game.optString("device_path"));
        boolean folderGame = gameFolder.isDirectory();
        int deleted = 0;
        List<String> failures = new ArrayList<>();
        for (int f = 0; f < files.length(); f++) {
            String path = files.getJSONObject(f).getString("device_path");
            if (!SafePaths.isAllowed(path, roots)) {
                failures.add("left " + path + " alone (outside this handheld's game folders)");
                continue;
            }
            for (File file : new File[] {new File(path), new File(path + ".part")}) {
                if (file.isFile()) {
                    if (file.delete()) {
                        deleted++;
                    } else {
                        failures.add("couldn't delete " + file.getName());
                    }
                }
            }
        }
        if (folderGame && SafePaths.isAllowed(gameFolder.getPath(), roots)) {
            SafePaths.removeEmptyFolders(gameFolder, new File(systemFolder));
        }
        String listed = SafePaths.gamelistPath(game.optString("device_path"), systemFolder);
        String gamelistFile = plan.optString("gamelist_file");
        if (listed != null && !gamelistFile.isEmpty() && new File(gamelistFile).isFile()) {
            changeGamelist(settings, gamelistFile, existing -> api.removeFromGamelist(existing, new JSONArray().put(listed)), false);
        }
        if (!failures.isEmpty()) {
            return String.join("; ", failures);
        }
        return "Done, removed " + deleted + (deleted == 1 ? " file" : " files");
    }

    private static long freeBytes(String folder) {
        try {
            return new StatFs(folder).getAvailableBytes();
        } catch (IllegalArgumentException e) {
            return Long.MAX_VALUE;
        }
    }

    /** Copies one planned file into place through a .part file. Returns a problem, or null when it is there. */
    private String downloadFile(Api api, JSONObject file, String name, long[] done, long total) throws IOException, JSONException {
        File target = new File(file.getString("device_path"));
        long size = file.getLong("size");
        if (target.isFile()) {
            done[0] += size;
            return target.length() == size ? null : "a different file with the same name is already there, so it was left alone";
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return "could not create " + parent;
        }
        File part = new File(target.getPath() + ".part");
        long offset = part.isFile() ? part.length() : 0;
        if (offset > size) {
            part.delete();
            offset = 0;
        }
        HttpsURLConnection connection = api.openFile(file.getString("id"), offset);
        try {
            boolean resumed = connection.getResponseCode() == 206;
            if (!resumed) {
                offset = 0;
            }
            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(part, resumed)) {
                byte[] buffer = new byte[1 << 16];
                long written = offset;
                done[0] += offset;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (stop != Stop.NONE) {
                        return "stopped part way (it will carry on from here next time)";
                    }
                    out.write(buffer, 0, read);
                    written += read;
                    done[0] += read;
                    progress(name, done[0], total);
                }
                out.getFD().sync();
                if (written != size) {
                    return "the download stopped early; try again and it will carry on";
                }
            }
        } finally {
            connection.disconnect();
        }
        if (!part.renameTo(target)) {
            return "could not move the finished file into place";
        }
        return null;
    }

    private interface GamelistChange {
        String apply(String existing) throws IOException, JSONException;
    }

    /** Rewrites a gamelist in one step, keeping a copy of how it was before this app first touched it. */
    private void changeGamelist(AppSettings settings, String path, GamelistChange change, boolean create) throws IOException, JSONException {
        if (!SafePaths.isAllowed(path, Arrays.asList(settings.esdeHome()))) {
            throw new IOException("the gamelist " + path + " is outside ES-DE's folder");
        }
        File gamelist = new File(path);
        String existing = gamelist.isFile() ? new String(Files.readAllBytes(gamelist.toPath()), StandardCharsets.UTF_8) : null;
        if (existing == null && !create) {
            return;
        }
        if (existing != null) {
            File backup = new File(path + ".before-sync");
            if (!backup.exists()) {
                Files.copy(gamelist.toPath(), backup.toPath());
            }
        }
        String changed = change.apply(existing);
        if (changed.equals(existing)) {
            return;
        }
        File parent = gamelist.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        File temp = new File(path + ".part");
        Files.write(temp.toPath(), changed.getBytes(StandardCharsets.UTF_8));
        Files.move(temp.toPath(), gamelist.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private void progress(String name, long done, long total) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotify < 400 && done < total) {
            return;
        }
        lastNotify = now;
        publish(true, name, done, total);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION_ID, progressNotification(name, done, total));
    }

    private NotificationManager channels() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Download progress", NotificationManager.IMPORTANCE_LOW));
        }
        if (manager.getNotificationChannel(DONE_CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(DONE_CHANNEL, "Downloads finished", NotificationManager.IMPORTANCE_DEFAULT));
        }
        return manager;
    }

    private PendingIntent openDownloads() {
        return PendingIntent.getActivity(this, 0, new Intent(this, DownloadsActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification progressNotification(String text, long done, long total) {
        channels();
        int percent = total > 0 ? (int) (done * 100 / total) : 0;
        String more = QUEUE.waiting() > 0 ? " (" + QUEUE.waiting() + " more waiting)" : "";
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading from your PC")
            .setContentText(text + more)
            .setProgress(100, percent, total == 0)
            .setOngoing(true)
            .setContentIntent(openDownloads())
            .build();
    }

    private void notifyDone(int got, int removed, int failed) {
        List<String> parts = new ArrayList<>();
        if (got > 0) {
            parts.add("Got " + got + (got == 1 ? " game" : " games"));
        }
        if (removed > 0) {
            parts.add("removed " + removed);
        }
        if (failed > 0) {
            parts.add(failed + " didn't work");
        }
        String joined = String.join(", ", parts);
        String text = Character.toUpperCase(joined.charAt(0)) + joined.substring(1) + ". Restart ES-DE to see the changes.";
        channels().notify(DONE_NOTIFICATION_ID, new Notification.Builder(this, DONE_CHANNEL)
            .setSmallIcon(failed > 0 ? android.R.drawable.stat_notify_error : android.R.drawable.stat_sys_download_done)
            .setContentTitle("Downloads finished")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openDownloads())
            .build());
    }
}
