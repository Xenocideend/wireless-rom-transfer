package com.xenocideend.wirelessromtransfer;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads what this handheld already has for a system, in the form the PC's status check expects. */
public final class DeviceScanner {
    private static final Pattern GAMELIST_PATH = Pattern.compile("<path>\\s*(?:\\./)?(.*?)\\s*</path>", Pattern.DOTALL);
    private static final int MAX_DEPTH = 6;

    private DeviceScanner() {}

    /** Every file under the system's ROM folder, as {path relative to it: size}. */
    public static Map<String, Long> romFiles(File systemFolder) {
        Map<String, Long> files = new LinkedHashMap<>();
        walk(systemFolder, "", files, 0);
        return files;
    }

    /** ES-DE media as {"covers|Game (USA)": size}, the kind folder then the path without its extension. */
    public static Map<String, Long> mediaFiles(File systemMediaFolder) {
        Map<String, Long> media = new LinkedHashMap<>();
        File[] kinds = systemMediaFolder.listFiles(File::isDirectory);
        if (kinds == null) {
            return media;
        }
        for (File kind : kinds) {
            Map<String, Long> inside = new LinkedHashMap<>();
            walk(kind, "", inside, 0);
            for (Map.Entry<String, Long> entry : inside.entrySet()) {
                media.put(kind.getName() + "|" + withoutExtension(entry.getKey()), entry.getValue());
            }
        }
        return media;
    }

    /** The game paths listed in a gamelist.xml, as written relative to the ROM folder. */
    public static List<String> gamelistPaths(File gamelist) {
        List<String> paths = new ArrayList<>();
        if (!gamelist.isFile()) {
            return paths;
        }
        try {
            String text = new String(Files.readAllBytes(gamelist.toPath()), StandardCharsets.UTF_8);
            Matcher matcher = GAMELIST_PATH.matcher(text);
            while (matcher.find()) {
                paths.add(unescape(matcher.group(1)));
            }
        } catch (IOException ignored) {
            // an unreadable gamelist just means no game shows as having metadata yet
        }
        return paths;
    }

    static String unescape(String text) {
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&#39;", "'").replace("&amp;", "&");
    }

    static String withoutExtension(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        return dot > slash + 1 ? path.substring(0, dot) : path;
    }

    private static void walk(File folder, String prefix, Map<String, Long> out, int depth) {
        File[] children = folder.listFiles();
        if (children == null || depth > MAX_DEPTH) {
            return;
        }
        for (File child : children) {
            String rel = prefix.isEmpty() ? child.getName() : prefix + "/" + child.getName();
            if (child.isDirectory()) {
                walk(child, rel, out, depth + 1);
            } else if (!child.getName().endsWith(".part")) {
                out.put(rel, child.length());
            }
        }
    }
}
