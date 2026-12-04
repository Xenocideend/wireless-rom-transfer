package com.xenocideend.wirelessromtransfer;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Finds ES-DE's ROMs folder (usually on the SD card) and its home folder (usually internal storage). */
public final class StorageFinder {
    private StorageFinder() {}

    public static List<File> storageRoots(File storage) {
        List<File> roots = new ArrayList<>();
        File[] children = storage.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && !child.getName().equals("emulated") && !child.getName().equals("self")) {
                    roots.add(child);
                }
            }
        }
        roots.add(new File(storage, "emulated/0"));
        return roots;
    }

    /** The first ROMs folder found, SD cards before internal storage, or "" if there is none. */
    public static String findRomRoot(File storage) {
        return findRomRoot(storageRoots(storage));
    }

    public static String findEsdeHome(File storage) {
        return findEsdeHome(storageRoots(storage));
    }

    /** Same, over storage roots listed SD cards first and internal storage last. */
    public static String findRomRoot(List<File> roots) {
        for (File root : roots) {
            for (String name : new String[] {"ROMs", "Roms", "roms"}) {
                File candidate = new File(root, name);
                if (candidate.isDirectory()) {
                    return candidate.getAbsolutePath();
                }
            }
        }
        return "";
    }

    /** ES-DE's home folder: internal storage first, since that is where ES-DE on Android keeps it by default. */
    public static String findEsdeHome(List<File> roots) {
        for (int i = roots.size() - 1; i >= 0; i--) {
            File candidate = new File(roots.get(i), "ES-DE");
            if (new File(candidate, "gamelists").isDirectory() || new File(candidate, "downloaded_media").isDirectory()) {
                return candidate.getAbsolutePath();
            }
        }
        return "";
    }
}
