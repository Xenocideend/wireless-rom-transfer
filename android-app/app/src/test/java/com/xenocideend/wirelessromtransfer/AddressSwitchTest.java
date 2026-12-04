package com.xenocideend.wirelessromtransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/** The app against real local HTTPS servers: switching addresses, and requests that need setting up before connecting. */
public class AddressSwitchTest {
    private static final char[] PASSWORD = "test-only".toCharArray();

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private final List<ServerSocket> servers = new ArrayList<>();
    private final List<String> rangesSeen = Collections.synchronizedList(new ArrayList<>());
    private volatile String bodySeen = "";

    @Before
    public void startFresh() {
        Api.forgetWorkingAddress();
    }

    @After
    public void stopServers() throws IOException {
        for (ServerSocket server : servers) {
            server.close();
        }
        Api.forgetWorkingAddress();
    }

    private File keystore(String name) throws Exception {
        File file = new File(temp.getRoot(), name + ".p12");
        String keytool = System.getProperty("java.home") + File.separator + "bin" + File.separator + "keytool";
        Process run = new ProcessBuilder(keytool, "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1",
            "-alias", "pc", "-dname", "CN=" + name, "-validity", "2", "-storetype", "PKCS12",
            "-keystore", file.getPath(), "-storepass", new String(PASSWORD), "-keypass", new String(PASSWORD))
            .redirectErrorStream(true).start();
        assertEquals("keytool failed", 0, run.waitFor());
        return file;
    }

    private static KeyStore load(File keystore) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keystore)) {
            store.load(in, PASSWORD);
        }
        return store;
    }

    private static String fingerprint(File keystore) throws Exception {
        return Fingerprint.sha256Hex(load(keystore).getCertificate("pc").getEncoded());
    }

    /** A tiny HTTPS server that answers the few requests these tests make, the way the PC app does. */
    private int serve(File keystore) throws Exception {
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(load(keystore), PASSWORD);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(keys.getKeyManagers(), null, null);
        SSLServerSocket server = (SSLServerSocket) ssl.getServerSocketFactory()
            .createServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        servers.add(server);
        Thread accept = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    answer(client);
                } catch (IOException e) {
                    // a closed server, or a client that hung up, such as one refusing the certificate
                }
            }
        });
        accept.setDaemon(true);
        accept.start();
        return server.getLocalPort();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1 && b != '\n') {
            if (b != '\r') {
                line.write(b);
            }
        }
        return line.toString("ISO-8859-1");
    }

    private void answer(Socket client) throws IOException {
        InputStream in = client.getInputStream();
        String[] request = readLine(in).split(" ");
        Map<String, String> headers = new HashMap<>();
        for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
        }
        byte[] body = new byte[Integer.parseInt(headers.getOrDefault("content-length", "0"))];
        int read = 0;
        while (read < body.length) {
            read += in.read(body, read, body.length - read);
        }
        String path = request[1];
        OutputStream out = client.getOutputStream();
        if (path.startsWith("/api/merge-gamelist")) {
            bodySeen = new String(body, StandardCharsets.UTF_8);
            send(out, 200, "application/json", "{\"gamelist\": \"<gameList/>\"}".getBytes(StandardCharsets.UTF_8));
        } else if (path.startsWith("/api/file/")) {
            rangesSeen.add(headers.getOrDefault("range", "none"));
            send(out, 206, "application/octet-stream", "EFGHIJ".getBytes(StandardCharsets.UTF_8));
        } else {
            send(out, 200, "application/json", "{\"systems\": []}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void send(OutputStream out, int status, String type, byte[] body) throws IOException {
        String head = "HTTP/1.1 " + status + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
            + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private static int closedPort() throws Exception {
        try (ServerSocket probe = new ServerSocket(0)) {
            return probe.getLocalPort();
        }
    }

    @Test
    public void postingDataWorks() throws Exception {
        File pc = keystore("pc");
        Api api = new Api("127.0.0.1:" + serve(pc), "token", fingerprint(pc));
        assertEquals("<gameList/>", api.mergeGamelist("<gameList></gameList>", new JSONArray()));
        assertTrue(bodySeen, new JSONObject(bodySeen).has("entries"));
    }

    @Test
    public void aResumedDownloadAsksForTheRestOfTheFile() throws Exception {
        File pc = keystore("pc");
        Api api = new Api("127.0.0.1:" + serve(pc), "token", fingerprint(pc));
        HttpsURLConnection connection = api.openFile("abc", 4);
        try {
            assertEquals(206, connection.getResponseCode());
            assertEquals("EFGHIJ", Api.readAll(connection.getInputStream()));
        } finally {
            connection.disconnect();
        }
        assertEquals(Collections.singletonList("bytes=4-"), rangesSeen);
    }

    @Test
    public void whenHomeDoesNotAnswerTheNextAddressIsUsedAndRemembered() throws Exception {
        File pc = keystore("pc");
        String home = "127.0.0.1:" + closedPort();
        String tailscale = "127.0.0.1:" + serve(pc);
        new Api(Arrays.asList(home, tailscale), "token", fingerprint(pc)).systems();
        assertEquals(tailscale, Api.workingAddress());
        assertEquals(Arrays.asList(tailscale, home), Api.tryOrder(Arrays.asList(home, tailscale), Api.workingAddress()));
    }

    @Test
    public void aMachineWithTheWrongCertificateIsSkipped() throws Exception {
        File pc = keystore("pc");
        File stranger = keystore("stranger");
        String strangerAddress = "127.0.0.1:" + serve(stranger);
        String pcAddress = "127.0.0.1:" + serve(pc);
        new Api(Arrays.asList(strangerAddress, pcAddress), "token", fingerprint(pc)).systems();
        assertEquals(pcAddress, Api.workingAddress());
    }

    @Test(expected = IOException.class)
    public void withNoGoodAddressTheLastProblemIsReported() throws Exception {
        File pc = keystore("pc");
        new Api(Arrays.asList("127.0.0.1:" + closedPort(), "127.0.0.1:" + closedPort()), "token", fingerprint(pc)).systems();
    }
}
