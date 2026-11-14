package dev.argos.core.ip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.argos.core.CoreProperties;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Downloads from a stand-in for MaxMind that redirects to a storage refusing credentials, as the real one does. */
class GeoIpUpdaterTest {

    private static final String AUTHORIZATION = "Basic "
            + Base64.getEncoder().encodeToString("123456:secret-key".getBytes(StandardCharsets.UTF_8));

    @TempDir
    Path directory;

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private byte[] archive;
    private String sum;
    private int status = 302;

    @BeforeEach
    void start() throws IOException {
        archive = tarGz(Map.of(
                "GeoLite2-ASN_20261110/COPYRIGHT.txt", "Database and Contents Copyright (c) MaxMind".getBytes(),
                "GeoLite2-ASN_20261110/GeoLite2-ASN.mmdb", new MmdbWriter("GeoLite2-ASN")
                        .add("5.6.7.0/24", Map.of("autonomous_system_number", 3320L,
                                "autonomous_system_organization", "Deutsche Telekom AG"))
                        .bytes()));
        sum = sha256(archive) + "  GeoLite2-ASN_20261110.tar.gz\n";
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/geoip/databases/", exchange -> {
            requests.add("maxmind " + exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
            if (!AUTHORIZATION.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                answer(exchange, 401, new byte[0]);
            } else if (status != 302) {
                answer(exchange, status, new byte[0]);
            } else {
                String suffix = exchange.getRequestURI().getQuery().replace("suffix=", "");
                exchange.getResponseHeaders().add("Location", "/storage/GeoLite2-ASN." + suffix + "?signature=abc");
                answer(exchange, 302, new byte[0]);
            }
        });
        server.createContext("/storage/", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requests.add("storage " + exchange.getRequestURI().getPath() + " " + authorization);
            if (authorization != null) {
                answer(exchange, 400, "Only one auth mechanism allowed".getBytes());
            } else if (exchange.getRequestURI().getPath().endsWith(".sha256")) {
                answer(exchange, 200, sum.getBytes(StandardCharsets.US_ASCII));
            } else {
                answer(exchange, 200, archive);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void downloadsChecksAndInstallsTheDatabase() throws IOException {
        GeoIp geoIp = new GeoIp(directory, new HostingNetworks(List.of()));
        GeoIpUpdater updater = updater(geoIp, "secret-key");

        assertTrue(updater.updateDue());

        assertTrue(Files.exists(directory.resolve("GeoLite2-ASN.mmdb")));
        assertEquals("Deutsche Telekom AG", geoIp.lookup(InetAddress.ofLiteral("5.6.7.8")).provider());
        assertNull(updater.error());
        assertTrue(requests.stream().filter(request -> request.startsWith("maxmind"))
                .allMatch(request -> request.endsWith(AUTHORIZATION)), "MaxMind gets the credentials");
        assertTrue(requests.stream().filter(request -> request.startsWith("storage"))
                .allMatch(request -> request.endsWith("null")), "the storage does not");
        assertEquals(List.of("GeoLite2-ASN.mmdb"), files(), "no leftovers of the download");
    }

    @Test
    void aCurrentDatabaseIsNotDownloadedAgain() {
        GeoIpUpdater updater = updater(new GeoIp(directory, new HostingNetworks(List.of())), "secret-key");
        assertTrue(updater.updateDue());
        int asked = requests.size();

        assertFalse(updater.updateDue());
        assertEquals(asked, requests.size());
    }

    @Test
    void aDownloadThatDoesNotMatchItsSumIsThrownAway() throws IOException {
        sum = "0".repeat(64) + "  GeoLite2-ASN_20261110.tar.gz\n";
        GeoIpUpdater updater = updater(new GeoIp(directory, new HostingNetworks(List.of())), "secret-key");

        assertFalse(updater.updateDue());

        assertTrue(updater.error().contains("SHA-256"), updater.error());
        assertEquals(List.of(), files());
    }

    @Test
    void aRefusedKeyIsReportedAndNotTriedAgainAtOnce() {
        GeoIpUpdater updater = updater(new GeoIp(directory, new HostingNetworks(List.of())), "wrong-key");

        assertFalse(updater.updateDue());
        assertTrue(updater.error().contains("401"), updater.error());
        int asked = requests.size();

        assertFalse(updater.updateDue());
        assertEquals(asked, requests.size(), "waits " + GeoIpUpdater.RETRY + " before the next try");
    }

    @Test
    void theDailyLimitIsNamed() {
        status = 429;
        GeoIpUpdater updater = updater(new GeoIp(directory, new HostingNetworks(List.of())), "secret-key");

        assertFalse(updater.updateDue());
        assertTrue(updater.error().contains("limit"), updater.error());
    }

    @Test
    void onlyEditionNamesReachTheAddress() {
        GeoIpUpdater updater = updater(new GeoIp(directory, new HostingNetworks(List.of())), "secret-key");

        assertThrows(IllegalArgumentException.class, () -> updater.download("../../account"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void readsMaxMindsSumFiles() throws IOException {
        String hex = "a".repeat(64);
        assertEquals(hex, GeoIpUpdater.checksum(hex + "  GeoLite2-ASN_20261110.tar.gz\n"));
        assertThrows(IOException.class, () -> GeoIpUpdater.checksum("<html>Not found</html>"));
    }

    private GeoIpUpdater updater(GeoIp geoIp, String key) {
        CoreProperties.Geoip settings = new CoreProperties.Geoip(directory, "123456", key, List.of("GeoLite2-ASN"),
                Duration.ofDays(3), List.of());
        return new GeoIpUpdater(settings, geoIp,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/geoip/databases/"));
    }

    private List<String> files() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    private static void answer(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A {@code .tar.gz} with plain ustar headers, as MaxMind's archives have. */
    private static byte[] tarGz(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> file : files.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey()).toList()) {
                byte[] header = new byte[512];
                put(header, 0, file.getKey());
                put(header, 100, "0000644");
                put(header, 108, "0000000");
                put(header, 116, "0000000");
                put(header, 124, String.format("%011o", file.getValue().length));
                put(header, 136, String.format("%011o", 1_762_000_000L));
                header[156] = '0';
                put(header, 257, "ustar");
                put(header, 263, "00");
                java.util.Arrays.fill(header, 148, 156, (byte) ' ');
                int checksum = 0;
                for (byte b : header) {
                    checksum += b & 0xff;
                }
                put(header, 148, String.format("%06o", checksum));
                header[154] = 0;
                out.write(header);
                out.write(file.getValue());
                out.write(new byte[(512 - file.getValue().length % 512) % 512]);
            }
            out.write(new byte[1024]);
        }
        return bytes.toByteArray();
    }

    private static void put(byte[] header, int offset, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, header, offset, bytes.length);
    }
}
