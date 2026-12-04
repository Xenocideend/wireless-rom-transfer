package com.xenocideend.wirelessromtransfer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Which games of a system to show, and in what order. */
public final class LibraryFilter {
    public enum Show {
        ALL("All games"), MISSING("Not on handheld"), ON_DEVICE("On handheld"), WANTED("Wanted"), NEW("New on PC");

        public final String label;

        Show(String label) {
            this.label = label;
        }
    }

    public enum Sort {
        NAME("By name"), SCORE("Best score first"), YEAR("Oldest first"), SIZE("Biggest first"), NEWEST("Newest on PC first");

        public final String label;

        Sort(String label) {
            this.label = label;
        }
    }

    public String query = "";
    public Show show = Show.ALL;
    public Sort sort = Sort.NAME;
    public String genre = "";
    public int minPlayers;
    public int yearFrom;
    public int yearTo;
    public String region = "";

    public boolean narrowed() {
        return !genre.isEmpty() || minPlayers > 0 || yearFrom > 0 || yearTo > 0 || !region.isEmpty();
    }

    public void clearNarrowing() {
        genre = "";
        minPlayers = 0;
        yearFrom = 0;
        yearTo = 0;
        region = "";
    }

    /** The genre, players, years and region in use, e.g. "RPG · 2+ players · 1995-2000". */
    public String describe() {
        List<String> parts = new ArrayList<>();
        if (!genre.isEmpty()) {
            parts.add(genre);
        }
        if (minPlayers > 0) {
            parts.add(minPlayers + "+ players");
        }
        if (yearFrom > 0 && yearTo > 0) {
            parts.add(yearFrom == yearTo ? String.valueOf(yearFrom) : yearFrom + "-" + yearTo);
        } else if (yearFrom > 0) {
            parts.add(yearFrom + " on");
        } else if (yearTo > 0) {
            parts.add("up to " + yearTo);
        }
        if (!region.isEmpty()) {
            parts.add(region);
        }
        return String.join("  ·  ", parts);
    }

    public List<GameItem> apply(Collection<GameItem> games, Set<String> wanted) {
        List<GameItem> out = new ArrayList<>();
        for (GameItem game : games) {
            if (keeps(game, wanted)) {
                out.add(game);
            }
        }
        out.sort(order());
        return out;
    }

    boolean keeps(GameItem game, Set<String> wanted) {
        if (!game.matches(query.trim())) {
            return false;
        }
        switch (show) {
            case MISSING:
                if (game.onDevice()) return false;
                break;
            case ON_DEVICE:
                if (!game.onDevice()) return false;
                break;
            case WANTED:
                if (!wanted.contains(game.id())) return false;
                break;
            case NEW:
                if (!game.isNew) return false;
                break;
            default:
                break;
        }
        if (!genre.isEmpty() && !genreParts(game.genre).contains(genre)) {
            return false;
        }
        if (minPlayers > 0 && game.maxPlayers() < minPlayers) {
            return false;
        }
        int year = game.year();
        if ((yearFrom > 0 || yearTo > 0) && year == 0) {
            return false;
        }
        if (yearFrom > 0 && year < yearFrom || yearTo > 0 && year > yearTo) {
            return false;
        }
        return region.isEmpty() || region.equals(game.region);
    }

    private Comparator<GameItem> order() {
        Comparator<GameItem> byName = Comparator.comparing(g -> g.name.toLowerCase(Locale.ROOT));
        switch (sort) {
            case SCORE:
                // best first, games with no score last
                return Comparator.<GameItem>comparingDouble(g -> -g.score()).thenComparing(byName);
            case YEAR:
                return Comparator.<GameItem>comparingInt(g -> g.year() == 0 ? Integer.MAX_VALUE : g.year()).thenComparing(byName);
            case SIZE:
                return Comparator.<GameItem>comparingLong(g -> -g.size).thenComparing(byName);
            case NEWEST:
                return Comparator.<GameItem>comparingLong(g -> -g.added).thenComparing(byName);
            default:
                return byName;
        }
    }

    /** "Action / Platform, Puzzle" gives Action, Platform and Puzzle. */
    public static Set<String> genreParts(String genre) {
        Set<String> parts = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String part : genre.split("[/,;]")) {
            if (!part.trim().isEmpty()) {
                parts.add(part.trim());
            }
        }
        return parts;
    }

    public static List<String> genres(Collection<GameItem> games) {
        Set<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (GameItem game : games) {
            all.addAll(genreParts(game.genre));
        }
        return new ArrayList<>(all);
    }

    public static List<String> regions(Collection<GameItem> games) {
        Set<String> all = new TreeSet<>();
        for (GameItem game : games) {
            if (!game.region.isEmpty()) {
                all.add(game.region);
            }
        }
        return new ArrayList<>(all);
    }

    public static List<Integer> years(Collection<GameItem> games) {
        Set<Integer> all = new TreeSet<>();
        for (GameItem game : games) {
            if (game.year() > 0) {
                all.add(game.year());
            }
        }
        return new ArrayList<>(all);
    }
}
