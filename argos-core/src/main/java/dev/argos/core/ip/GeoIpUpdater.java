package dev.argos.core.ip;

import com.maxmind.db.Reader;
import dev.argos.core.CoreProperties;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Downloads MaxMind's databases into {@code data/geoip} and replaces each one once it is older than the update
 * interval: GeoLite2 is published twice a week, and its licence asks for the current copy. Runs only with a MaxMind
 * account ID and license key. A download must match MaxMind's SHA-256 sum and open as the database it claims to be
 * before it replaces the old copy.
 */
@Service
public class GeoIpUpdater {

    private static final Logger log = LoggerFactory.getLogger(GeoIpUpdater.class);
    static final URI DOWNLOADS = URI.create("https://download.maxmind.com/geoip/databases/");
    /** After a failed download, the next try waits this long, so a wrong key does not use up the daily limit. */
    static final Duration RETRY = Duration.ofHours(6);
    /** GeoLite2 City, the largest, has about 70 MB; anything far larger is not a database. */
    static final long MAX_BYTES = 512L * 1024 * 1024;
    private static final Pattern EDITION = Pattern.compile("[A-Za-z0-9-]{1,64}");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final CoreProperties.Geoip settings;
    private final GeoIp geoIp;
    private final URI downloads;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            // Redirects are followed by hand, so the credentials only go to MaxMind.
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final Map<String, Instant> failedAt = new ConcurrentHashMap<>();
    private final Map<String, String> errors = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean();

    @Autowired
    GeoIpUpdater(CoreProperties properties, GeoIp geoIp) {
        this(properties.geoip(), geoIp, DOWNLOADS);
    }

    GeoIpUpdater(CoreProperties.Geoip settings, GeoIp geoIp, URI downloads) {
        this.settings = settings;
        this.geoIp = geoIp;
        this.downloads = downloads;
    }

    @EventListener(ApplicationReadyEvent.class)
    void afterStart() {
        start();
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 3_600_000)
    void hourly() {
        start();
    }

    /** Downloads take a while; they do not hold up the Core's other scheduled work. */
    private void start() {
        if (settings.downloads()) {
            Thread.ofVirtual().name("argos-geoip").start(this::updateDue);
        }
    }

    /** Whether the Core downloads the databases itself. */
    public boolean downloads() {
        return settings.downloads();
    }

    /** What went wrong with the last try of each database that failed, or {@code null}. */
    public String error() {
        return errors.isEmpty() ? null : String.join("; ", new TreeMap<>(errors).entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue()).toList());
    }

    /** @return whether any database was replaced */
    boolean updateDue() {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        try {
            boolean replaced = false;
            for (String edition : settings.editions()) {
                Instant now = Instant.now();
                if (!due(edition, now)) {
                    continue;
                }
                try {
                    download(edition);
                    failedAt.remove(edition);
                    errors.remove(edition);
                    replaced = true;
                } catch (IOException | IllegalArgumentException e) {
                    failedAt.put(edition, now);
                    errors.put(edition, e.getMessage());
                    log.warn("Could not download the GeoIP database {}: {}", edition, e.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (replaced) {
                geoIp.reload();
            }
            return replaced;
        } finally {
            running.set(false);
        }
    }

    private boolean due(String edition, Instant now) {
        Instant failed = failedAt.get(edition);
        if (failed != null && failed.isAfter(now.minus(RETRY))) {
            return false;
        }
        Path file = file(edition);
        try {
            return Files.notExists(file)
                    || Files.getLastModifiedTime(file).toInstant().isBefore(now.minus(settings.updateInterval()));
        } catch (IOException e) {
            return true;
        }
    }

    Path file(String edition) {
        return settings.directory().resolve(edition + ".mmdb");
    }

    void download(String edition) throws IOException, InterruptedException {
        if (!EDITION.matcher(edition).matches()) {
            throw new IllegalArgumentException("Not a MaxMind edition: " + edition);
        }
        String expected;
        try (InputStream body = open(edition, "tar.gz.sha256")) {
            expected = checksum(new String(body.readNBytes(1024), StandardCharsets.US_ASCII));
        }
        Path directory = settings.directory();
        Files.createDirectories(directory);
        Path archive = Files.createTempFile(directory, edition + "-", ".tar.gz.part");
        Path database = Files.createTempFile(directory, edition + "-", ".mmdb.part");
        try {
            String actual;
            try (InputStream body = open(edition, "tar.gz")) {
                actual = save(body, archive);
            }
            if (!actual.equalsIgnoreCase(expected)) {
                throw new IOException("The download does not match MaxMind's SHA-256 sum");
            }
            if (!extract(archive, ".mmdb", database, MAX_BYTES)) {
                throw new IOException("The download holds no database");
            }
            String type;
            try (Reader reader = new Reader(database.toFile(), Reader.FileMode.MEMORY)) {
                type = reader.getMetadata().databaseType();
            }
            if (!edition.equals(type)) {
                throw new IOException("The download is a " + type + " database, not " + edition);
            }
            Files.move(database, file(edition), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            log.info("Downloaded the current GeoIP database {}", edition);
        } finally {
            Files.deleteIfExists(archive);
            Files.deleteIfExists(database);
        }
    }

    /**
     * Asks MaxMind for a file. MaxMind answers with a redirect to its storage, which gets no credentials: they are
     * meant for MaxMind only, and the storage refuses requests that carry them.
     */
    private InputStream open(String edition, String suffix) throws IOException, InterruptedException {
        URI uri = downloads.resolve(edition + "/download?suffix=" + suffix);
        String credentials = settings.accountId() + ":" + settings.licenseKey();
        HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(uri).timeout(TIMEOUT)
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                        credentials.getBytes(StandardCharsets.UTF_8)))
                .GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            response.body().close();
            String location = response.headers().firstValue("Location")
                    .orElseThrow(() -> new IOException("MaxMind answered " + status + " without saying where to"));
            URI target = uri.resolve(location);
            if (!downloads.getScheme().equalsIgnoreCase(target.getScheme())) {
                throw new IOException("MaxMind redirected to an unencrypted address");
            }
            response = http.send(HttpRequest.newBuilder(target).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
        }
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException(switch (response.statusCode()) {
                case 401 -> "MaxMind refused the account ID or license key (401)";
                case 403 -> "The MaxMind account may not download this database (403)";
                case 429 -> "MaxMind's daily download limit is reached (429)";
                default -> "MaxMind answered " + response.statusCode();
            });
        }
        return response.body();
    }

    /** The sum in MaxMind's {@code .sha256} file: 64 hex digits, then the file name. */
    static String checksum(String text) throws IOException {
        String sum = text.strip().split("\\s+", 2)[0];
        if (!sum.matches("[0-9a-fA-F]{64}")) {
            throw new IOException("MaxMind's SHA-256 sum is not readable");
        }
        return sum;
    }

    /** @return the SHA-256 sum of what was saved */
    private static String save(InputStream body, Path target) throws IOException {
        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
        try (InputStream in = new DigestInputStream(body, sha256); OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            for (int read; (read = in.read(buffer)) >= 0; ) {
                total += read;
                if (total > MAX_BYTES) {
                    throw new IOException("The download is larger than " + MAX_BYTES / 1024 / 1024 + " MB");
                }
                out.write(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(sha256.digest());
    }

    /**
     * Copies the first file whose name ends with {@code suffix} out of a {@code .tar.gz} archive. Only plain tar
     * headers are read, which is what MaxMind's archives use; the name in the archive never becomes a path here.
     *
     * @return whether such a file was found
     */
    static boolean extract(Path archive, String suffix, Path target, long maxBytes) throws IOException {
        try (InputStream in = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
            byte[] header = new byte[512];
            while (in.readNBytes(header, 0, header.length) == header.length) {
                if (header[0] == 0) {
                    // Two empty blocks end the archive.
                    return false;
                }
                String name = text(header, 0, 100);
                long size = octal(header, 124, 12);
                byte type = header[156];
                if ((type == '0' || type == 0) && name.endsWith(suffix)) {
                    if (size > maxBytes) {
                        throw new IOException("The database in the download is larger than " + maxBytes / 1024 / 1024
                                + " MB");
                    }
                    copy(in, target, size);
                    return true;
                }
                in.skipNBytes((size + 511) / 512 * 512);
            }
            return false;
        }
    }

    private static void copy(InputStream in, Path target, long size) throws IOException {
        try (OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            for (long left = size; left > 0; ) {
                int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (read < 0) {
                    throw new IOException("The download ends in the middle of the database");
                }
                out.write(buffer, 0, read);
                left -= read;
            }
        }
    }

    private static String text(byte[] header, int offset, int length) {
        int end = offset;
        while (end < offset + length && header[end] != 0) {
            end++;
        }
        return new String(header, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static long octal(byte[] header, int offset, int length) throws IOException {
        String digits = text(header, offset, length).strip();
        if (!digits.matches("[0-7]{1,11}")) {
            throw new IOException("The download is not a readable archive");
        }
        return Long.parseLong(digits, 8);
    }
}
