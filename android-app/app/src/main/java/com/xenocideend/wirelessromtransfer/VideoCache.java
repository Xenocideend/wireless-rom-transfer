package com.xenocideend.wirelessromtransfer;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;

/** Keeps the last few preview videos from the PC in the app's cache folder. */
public final class VideoCache {
    private static final long MAX_BYTES = 300L * 1024 * 1024;

    private final File folder;
    private volatile Api api;

    public VideoCache(File cacheDir) {
        folder = new File(cacheDir, "videos");
    }

    public void setApi(Api api) {
        this.api = api;
    }

    /** The video file for the game, fetched if needed, or null when there is none or the PC can't be reached. */
    public File fetch(GameItem game) {
        Api current = api;
        if (!game.hasVideo || current == null) {
            return null;
        }
        folder.mkdirs();
        File file = new File(folder, Fingerprint.sha256Hex(game.id().getBytes(StandardCharsets.UTF_8)).substring(0, 32) + ".mp4");
        if (file.isFile()) {
            file.setLastModified(System.currentTimeMillis());
            return file;
        }
        try {
            if (!current.video(game.system, game.key, file)) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
        trim();
        return file;
    }

    private void trim() {
        File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        long total = 0;
        for (File file : files) {
            total += file.length();
            if (total > MAX_BYTES) {
                file.delete();
            }
        }
    }
}
