package com.xenocideend.wirelessromtransfer;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/** The PC says where each file goes; only places inside the folders set on this handheld are accepted. */
public final class SafePaths {
    private SafePaths() {}

    public static boolean isAllowed(String devicePath, List<String> roots) {
        if (devicePath == null || !devicePath.startsWith("/") || devicePath.contains("\u0000")) {
            return false;
        }
        for (String part : devicePath.split("/")) {
            if (part.equals("..") || part.equals(".")) {
                return false;
            }
        }
        for (String root : roots) {
            if (root == null || root.isEmpty()) {
                continue;
            }
            String base = root.endsWith("/") ? root : root + "/";
            if (devicePath.startsWith(base) && devicePath.length() > base.length()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Deletes a game's own folder and the folders under it, but only the ones left empty, and only when it sits
     * inside the system folder. Shared folders like _translations are never passed in, so they stay. Returns how many went.
     */
    public static int removeEmptyFolders(File gameFolder, File systemFolder) {
        Path game = gameFolder.toPath().toAbsolutePath().normalize();
        Path system = systemFolder.toPath().toAbsolutePath().normalize();
        if (!gameFolder.isDirectory() || !game.startsWith(system) || game.equals(system)) {
            return 0;
        }
        int removed = 0;
        File[] children = gameFolder.listFiles();
        for (File child : children == null ? new File[0] : children) {
            if (child.isDirectory()) {
                removed += removeEmptyFolders(child, systemFolder);
            }
        }
        String[] left = gameFolder.list();
        if (left != null && left.length == 0 && gameFolder.delete()) {
            removed++;
        }
        return removed;
    }

    /** The path as a gamelist writes it ("./sub/Game.zip") when it is inside folder, else null. */
    public static String gamelistPath(String devicePath, String folder) {
        String base = folder.endsWith("/") ? folder : folder + "/";
        if (devicePath == null || !devicePath.startsWith(base) || devicePath.length() == base.length()) {
            return null;
        }
        return "./" + devicePath.substring(base.length());
    }
}
