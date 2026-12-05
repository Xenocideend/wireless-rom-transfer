package com.xenocideend.wirelessromtransfer;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What this handheld remembers: the PC it is paired with and where games and ES-DE live. */
public final class AppSettings {
    private final SharedPreferences prefs;

    public AppSettings(Context context) {
        prefs = context.getSharedPreferences("wireless-rom-transfer", Context.MODE_PRIVATE);
    }

    public String address() { return prefs.getString("address", ""); }
    public String token() { return prefs.getString("token", ""); }
    public String pin() { return prefs.getString("pin", ""); }
    public String pcName() { return prefs.getString("pc_name", ""); }
    public String romRoot() { return prefs.getString("rom_root", ""); }
    public String esdeHome() { return prefs.getString("esde_home", ""); }
    public String lastSystem() { return prefs.getString("last_system", ""); }

    public boolean isPaired() {
        return !address().isEmpty() && !token().isEmpty() && !pin().isEmpty();
    }

    public void savePairing(String address, String token, String pin, String pcName) {
        // a new pairing can be a different PC, so its old addresses go
        prefs.edit().putString("address", address).putString("token", token).putString("pin", pin)
            .putString("pc_name", pcName).remove("pc_addresses").commit();
        Api.forgetWorkingAddress();
    }

    /** Where to look for the PC, home network first and Tailscale after, as the PC last reported them. */
    public List<String> pcAddresses() {
        String saved = prefs.getString("pc_addresses", "");
        List<String> reported = saved.isEmpty() ? new ArrayList<>() : Arrays.asList(saved.split("\n"));
        return PcAddresses.order(address(), reported);
    }

    public void savePcAddresses(List<String> reported) {
        prefs.edit().putString("pc_addresses", String.join("\n", reported)).apply();
    }

    public void forgetPairing() {
        prefs.edit().remove("token").remove("pin").apply();
    }

    public void saveAddress(String address) {
        prefs.edit().putString("address", address).apply();
    }

    public void saveFolders(String romRoot, String esdeHome) {
        prefs.edit().putString("rom_root", trimSlash(romRoot)).putString("esde_home", trimSlash(esdeHome)).apply();
    }

    public void saveLastSystem(String system) {
        prefs.edit().putString("last_system", system).apply();
    }

    /** Games starred to get later, as GameItem ids. */
    public Set<String> wanted() {
        return new HashSet<>(prefs.getStringSet("wanted", new HashSet<>()));
    }

    public void setWanted(String id, boolean wanted) {
        Set<String> all = wanted();
        if (wanted) {
            all.add(id);
        } else {
            all.remove(id);
        }
        prefs.edit().putStringSet("wanted", all).apply();
    }

    public boolean listView() { return prefs.getBoolean("list_view", false); }
    public void saveListView(boolean list) { prefs.edit().putBoolean("list_view", list).apply(); }

    public String sort() { return prefs.getString("sort", "NAME"); }
    public void saveSort(String sort) { prefs.edit().putString("sort", sort).apply(); }

    public String show() { return prefs.getString("show", "ALL"); }
    public void saveShow(String show) { prefs.edit().putString("show", show).apply(); }

    public UiSize uiSize() { return UiSize.parse(prefs.getString("ui_size", "NORMAL")); }
    public void saveUiSize(UiSize size) { prefs.edit().putString("ui_size", size.name()).commit(); }

    /** When this system's list was last loaded, in seconds (0 if never). */
    public long lastSeen(String system) { return prefs.getLong("seen_" + system, 0); }
    public void saveLastSeen(String system, long seconds) { prefs.edit().putLong("seen_" + system, seconds).apply(); }

    public String gamelistRoot() {
        return esdeHome().isEmpty() ? "" : esdeHome() + "/gamelists";
    }

    /** ES-DE's media folder: its MediaDirectory setting if one is set, otherwise downloaded_media in its home. */
    public String mediaRoot() {
        if (esdeHome().isEmpty()) {
            return "";
        }
        String custom = EsdeSettings.mediaDirectory(new java.io.File(esdeHome(), "settings/es_settings.xml"));
        return custom.isEmpty() ? esdeHome() + "/downloaded_media" : custom;
    }

    /** The folders downloads may write into and removals may delete from. */
    public List<String> gameRoots() {
        return gameRoots(romRoot(), esdeHome(), mediaRoot());
    }

    static List<String> gameRoots(String romRoot, String esdeHome, String mediaRoot) {
        List<String> roots = new ArrayList<>(Arrays.asList(romRoot, esdeHome));
        if (!mediaRoot.isEmpty() && !SafePaths.isAllowed(mediaRoot, roots)) {
            roots.add(mediaRoot);
        }
        return roots;
    }

    static String trimSlash(String path) {
        String trimmed = path == null ? "" : path.trim();
        while (trimmed.length() > 1 && trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
