package com.xenocideend.wirelessromtransfer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The games ticked for download, kept while moving between systems. */
public final class Selection {
    /** Room left free on the card so the handheld doesn't fill up completely. */
    public static final long SPARE_BYTES = 256L * 1024 * 1024;

    private final Map<String, GameItem> picked = new LinkedHashMap<>();

    public boolean contains(GameItem game) {
        return picked.containsKey(game.id());
    }

    /** Ticks or unticks the game, true when it is now ticked. */
    public boolean toggle(GameItem game) {
        if (picked.remove(game.id()) != null) {
            return false;
        }
        picked.put(game.id(), game);
        return true;
    }

    public void addAll(Collection<GameItem> games) {
        for (GameItem game : games) {
            picked.put(game.id(), game);
        }
    }

    public void removeAll(Collection<GameItem> games) {
        for (GameItem game : games) {
            picked.remove(game.id());
        }
    }

    public boolean containsAll(Collection<GameItem> games) {
        for (GameItem game : games) {
            if (!contains(game)) {
                return false;
            }
        }
        return !games.isEmpty();
    }

    public void clear() {
        picked.clear();
    }

    /** Swaps in freshly loaded copies, so ticked games carry their new on-handheld status. */
    public void refresh(Collection<GameItem> loaded) {
        for (GameItem game : loaded) {
            if (picked.containsKey(game.id())) {
                picked.put(game.id(), game);
            }
        }
    }

    public int count() {
        return picked.size();
    }

    public List<GameItem> games() {
        return new ArrayList<>(picked.values());
    }

    /** Ticked games that aren't fully on the handheld yet. */
    public List<GameItem> toDownload() {
        return toDownload(picked.values());
    }

    public static List<GameItem> toDownload(Collection<GameItem> games) {
        List<GameItem> out = new ArrayList<>();
        for (GameItem game : games) {
            if (!game.onDevice()) {
                out.add(game);
            }
        }
        return out;
    }

    public static long totalBytes(Collection<GameItem> games) {
        long total = 0;
        for (GameItem game : games) {
            total += game.size;
        }
        return total;
    }

    public int systemCount() {
        Set<String> systems = new LinkedHashSet<>();
        for (GameItem game : picked.values()) {
            systems.add(game.system);
        }
        return systems.size();
    }

    /** E.g. "3 ticked in 2 systems  ·  1.2 GB  ·  40.1 GB free". A freeBytes below 0 leaves the free part out. */
    public String summary(long freeBytes) {
        StringBuilder out = new StringBuilder();
        if (picked.isEmpty()) {
            out.append("Nothing ticked");
        } else {
            out.append(count()).append(" ticked");
            if (systemCount() > 1) {
                out.append(" in ").append(systemCount()).append(" systems");
            }
            out.append("  ·  ").append(GameItem.humanSize(totalBytes(picked.values())));
        }
        if (freeBytes >= 0) {
            out.append("  ·  ").append(GameItem.humanSize(freeBytes)).append(" free on the card");
        }
        return out.toString();
    }

    /** Why these bytes won't fit, or null when they will. */
    public static String spaceProblem(long neededBytes, long freeBytes) {
        if (neededBytes <= freeBytes - SPARE_BYTES) {
            return null;
        }
        return "These need about " + GameItem.humanSize(neededBytes) + " but the card has "
            + GameItem.humanSize(Math.max(0, freeBytes)) + " free.";
    }
}
