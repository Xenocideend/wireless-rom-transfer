package com.xenocideend.wirelessromtransfer;

import org.json.JSONObject;

import java.util.Locale;

/** One game in the PC library, plus whether this handheld already has it. */
public final class GameItem {
    public final String system;
    public final String key;
    public final String name;
    public final long size;
    public final boolean hasCover;
    public final boolean hasVideo;
    public final String desc;
    public final String genre;
    public final String players;
    public final String releaseDate;
    public final String developer;
    public final String publisher;
    public final String rating;
    public final String region;
    public final long added;
    public String status = "";
    public String statusLabel = "";
    public boolean isNew;

    public GameItem(String system, JSONObject json) {
        this.system = system;
        key = json.optString("key");
        name = json.optString("name", key);
        size = json.optLong("size");
        hasCover = json.optBoolean("has_cover");
        hasVideo = json.optBoolean("has_video");
        desc = json.optString("desc");
        genre = json.optString("genre");
        players = json.optString("players");
        releaseDate = json.optString("releasedate");
        developer = json.optString("developer");
        publisher = json.optString("publisher");
        rating = json.optString("rating");
        region = json.optString("region");
        added = json.optLong("added");
    }

    /** System and key together, e.g. "gba|Pokemon Red.gba", unique across the whole library. */
    public String id() {
        return idOf(system, key);
    }

    public static String idOf(String system, String key) {
        return system + "|" + key;
    }

    public boolean onDevice() {
        return "ON_DEVICE".equals(status);
    }

    /** ES-DE stores scores from 0 to 1. Gives -1 when the game has none. */
    public float score() {
        try {
            float value = Float.parseFloat(rating);
            return value < 0 ? -1 : Math.min(value, 1f);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The score as five stars in halves, e.g. "★★★★½", or "" when there is no score. */
    public String stars() {
        float score = score();
        if (score < 0) {
            return "";
        }
        int halves = Math.round(score * 10);
        int full = halves / 2;
        int half = halves % 2;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < full; i++) {
            out.append('★');
        }
        if (half == 1) {
            out.append('½');
        }
        for (int i = full + half; i < 5; i++) {
            out.append('☆');
        }
        return out.toString();
    }

    public int year() {
        if (releaseDate.length() >= 4) {
            try {
                return Integer.parseInt(releaseDate.substring(0, 4));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** The most players the game supports: "1-4" gives 4, "2" gives 2, unknown gives 0. */
    public int maxPlayers() {
        int best = 0;
        for (String part : players.split("[^0-9]+")) {
            if (!part.isEmpty()) {
                try {
                    best = Math.max(best, Integer.parseInt(part));
                } catch (NumberFormatException ignored) {
                    // a huge number is not a real player count
                }
            }
        }
        return best;
    }

    public boolean matches(String query) {
        if (query == null || query.isEmpty()) {
            return true;
        }
        String needle = query.toLowerCase(Locale.ROOT);
        return name.toLowerCase(Locale.ROOT).contains(needle) || key.toLowerCase(Locale.ROOT).contains(needle);
    }

    /** Year, genre, players, developer, region and size, whichever are known, on one line. */
    public String metaLine() {
        StringBuilder out = new StringBuilder();
        if (year() > 0) {
            append(out, String.valueOf(year()));
        }
        append(out, genre);
        if (!players.isEmpty()) {
            append(out, players + (players.equals("1") ? " player" : " players"));
        }
        append(out, developer);
        append(out, region);
        append(out, humanSize(size));
        return out.toString();
    }

    private static void append(StringBuilder out, String part) {
        if (part == null || part.isEmpty()) {
            return;
        }
        if (out.length() > 0) {
            out.append("  ·  ");
        }
        out.append(part);
    }

    public static String humanSize(long bytes) {
        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return unit == 0 ? bytes + " B" : String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }
}
