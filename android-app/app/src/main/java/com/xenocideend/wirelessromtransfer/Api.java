package com.xenocideend.wirelessromtransfer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;

/** Talks to the library server on the PC over HTTPS, trusting only the pinned certificate. */
public final class Api {
    public static final class ApiException extends IOException {
        public final int status;

        ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    public static final class Pairing {
        public final String token;
        public final String fingerprint;
        public final String pcName;

        Pairing(String token, String fingerprint, String pcName) {
            this.token = token;
            this.fingerprint = fingerprint;
            this.pcName = pcName;
        }
    }

    /** How long to wait on an address before trying the next one. The last one gets the full time. */
    static final int QUICK_CONNECT_MS = 2500;
    static final int CONNECT_MS = 8000;
    /** The address that answered last, shared by every connection until the network changes. */
    private static volatile String working = "";

    private final List<String> addresses;
    private final String token;
    private final PinnedTrust trust;
    private final SSLContext ssl;

    public Api(String address, String token, String pin) {
        this(Collections.singletonList(address), token, pin);
    }

    public Api(List<String> addresses, String token, String pin) {
        this.addresses = new ArrayList<>(addresses);
        this.token = token == null ? "" : token;
        this.trust = new PinnedTrust(pin);
        try {
            ssl = SSLContext.getInstance("TLS");
            ssl.init(null, new TrustManager[] {trust}, new SecureRandom());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Api fromSettings(AppSettings settings) {
        return new Api(settings.pcAddresses(), settings.token(), settings.pin());
    }

    /** The address in use, or "" before anything has connected. */
    public static String workingAddress() {
        return working;
    }

    /** After a network change the home address may work again (or stop working), so start from the top. */
    public static void forgetWorkingAddress() {
        working = "";
    }

    /** The address that answered last first, then the rest in their usual order. */
    static List<String> tryOrder(List<String> addresses, String working) {
        List<String> order = new ArrayList<>();
        if (addresses.contains(working)) {
            order.add(working);
        }
        for (String address : addresses) {
            if (!order.contains(address)) {
                order.add(address);
            }
        }
        return order;
    }

    /**
     * Connects to the first address that answers with the pinned certificate. A wrong certificate counts as
     * not answering, since away from home another machine can have the PC's home address.
     */
    HttpsURLConnection open(String path, String method) throws IOException {
        return open(path, method, connection -> {});
    }

    /** Settings that have to be made before connecting, such as a body's length or a Range header. */
    interface Prepare {
        void apply(HttpsURLConnection connection) throws IOException;
    }

    HttpsURLConnection open(String path, String method, Prepare prepare) throws IOException {
        List<String> order = tryOrder(addresses, working);
        IOException last = new IOException("No address for the PC. Pair again in Settings.");
        for (int i = 0; i < order.size(); i++) {
            String address = order.get(i);
            HttpsURLConnection connection = (HttpsURLConnection) new URL("https://" + address + path).openConnection();
            connection.setSSLSocketFactory(ssl.getSocketFactory());
            // the certificate is pinned, so the name in it does not matter
            connection.setHostnameVerifier((hostname, session) -> true);
            connection.setConnectTimeout(i == order.size() - 1 ? CONNECT_MS : QUICK_CONNECT_MS);
            connection.setReadTimeout(30000);
            connection.setRequestMethod(method);
            if (!token.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            prepare.apply(connection);
            try {
                connection.connect();
                working = address;
                return connection;
            } catch (IOException e) {
                connection.disconnect();
                last = e;
            }
        }
        throw last;
    }

    private JSONObject call(String path, JSONObject body) throws IOException {
        byte[] bytes = body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection connection = open(path, body == null ? "GET" : "POST", prepared -> {
            if (bytes != null) {
                prepared.setDoOutput(true);
                prepared.setRequestProperty("Content-Type", "application/json");
                prepared.setFixedLengthStreamingMode(bytes.length);
            }
        });
        try {
            if (bytes != null) {
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int status = connection.getResponseCode();
            String text = readAll(status >= 400 ? connection.getErrorStream() : connection.getInputStream());
            JSONObject json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            if (status >= 400) {
                throw new ApiException(status, json.optString("error", "HTTP " + status));
            }
            return json;
        } catch (JSONException e) {
            throw new IOException("The PC sent something that is not JSON", e);
        } finally {
            connection.disconnect();
        }
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        }
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public Pairing pair(String code, String deviceName) throws IOException, JSONException {
        JSONObject hello = call("/api/hello", null);
        JSONObject reply = call("/api/pair", new JSONObject().put("code", code).put("device_name", deviceName));
        return new Pairing(reply.getString("token"), trust.seenFingerprint(), hello.optString("pc", "PC"));
    }

    /** Every address the PC answers on, such as its home and Tailscale ones. */
    public List<String> addresses() throws IOException, JSONException {
        JSONArray list = call("/api/addresses", null).getJSONArray("addresses");
        List<String> found = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            found.add(list.getString(i));
        }
        return found;
    }

    public JSONArray systems() throws IOException, JSONException {
        return call("/api/systems", null).getJSONArray("systems");
    }

    public JSONArray games(String system) throws IOException, JSONException {
        return call("/api/games?system=" + encode(system), null).getJSONArray("games");
    }

    public byte[] cover(String system, String key) throws IOException {
        HttpsURLConnection connection = open("/api/cover?system=" + encode(system) + "&key=" + encode(key), "GET");
        try {
            if (connection.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                return out.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    public JSONObject plan(String system, JSONArray keys, JSONObject device) throws IOException, JSONException {
        return call("/api/plan", new JSONObject().put("system", system).put("keys", keys).put("device", device));
    }

    public JSONObject status(String system, JSONObject roms, JSONObject media, JSONArray gamelistPaths) throws IOException, JSONException {
        return call("/api/status", new JSONObject().put("system", system).put("roms", roms).put("media", media)
            .put("gamelist_paths", gamelistPaths)).getJSONObject("games");
    }

    public String mergeGamelist(String existing, JSONArray entries) throws IOException, JSONException {
        JSONObject body = new JSONObject().put("entries", entries);
        body.put("existing", existing == null ? JSONObject.NULL : existing);
        return call("/api/merge-gamelist", body).getString("gamelist");
    }

    public String removeFromGamelist(String existing, JSONArray paths) throws IOException, JSONException {
        return call("/api/remove-from-gamelist", new JSONObject().put("existing", existing).put("paths", paths))
            .getString("gamelist");
    }

    /** Saves the game's preview video to target. False when the PC has no video for it. */
    public boolean video(String system, String key, File target) throws IOException {
        HttpsURLConnection connection = open("/api/video?system=" + encode(system) + "&key=" + encode(key), "GET");
        try {
            if (connection.getResponseCode() != 200) {
                return false;
            }
            File part = new File(target.getPath() + ".part");
            try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[1 << 16];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
            return part.renameTo(target);
        } finally {
            connection.disconnect();
        }
    }

    /** Opens a planned file for download, from byte offset on (so a broken download can resume). */
    public HttpsURLConnection openFile(String fileId, long offset) throws IOException {
        HttpsURLConnection connection = open("/api/file/" + encode(fileId), "GET", prepared -> {
            prepared.setReadTimeout(60000);
            if (offset > 0) {
                prepared.setRequestProperty("Range", "bytes=" + offset + "-");
            }
        });
        int status = connection.getResponseCode();
        if (status != 200 && status != 206) {
            String message = readAll(connection.getErrorStream());
            connection.disconnect();
            throw new ApiException(status, message.isEmpty() ? "HTTP " + status : message);
        }
        return connection;
    }
}
