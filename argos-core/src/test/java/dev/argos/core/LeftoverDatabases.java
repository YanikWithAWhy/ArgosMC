package dev.argos.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Embedded databases an earlier run left behind: when the JVM is killed rather than stopped, as a stopped dev run or an
 * aborted test run is, its PostgreSQL keeps running and its data folder stays. Over a day that fills the disk.
 *
 * <p>The embedded database holds a lock on {@code epg-lock} in its data folder while it runs, and the lock goes with
 * the JVM that held it. A folder whose lock can be taken belongs to nobody any more: its server, if still running, is
 * stopped with {@code pg_ctl}, and the folder is deleted. Folders whose lock is held are left alone, whether another
 * test run or a running dev Core holds them. The library cleans up in a similar way, but only folders in its working
 * folder and only ten minutes after they started; data folders it creates by default lie next to that folder, where it
 * never looks.
 */
final class LeftoverDatabases {

    private static final Logger log = LoggerFactory.getLogger(LeftoverDatabases.class);
    static final String LOCK_FILE = "epg-lock";
    /** A folder this young may belong to a database that is starting right now and has not locked it yet. */
    private static final Duration STARTING = Duration.ofSeconds(30);
    /** A folder without a lock file this old is from a start that failed before it got that far. */
    private static final Duration FAILED_START = Duration.ofHours(1);

    private LeftoverDatabases() {
    }

    /**
     * Stops and removes leftover databases in these folders.
     *
     * @param binaries the folder the PostgreSQL binaries are unpacked to, for {@code pg_ctl}
     * @return how many leftovers were removed
     */
    static int clean(Path binaries, List<Path> parents) {
        int removed = 0;
        for (Path parent : parents) {
            if (!Files.isDirectory(parent)) {
                continue;
            }
            try (DirectoryStream<Path> folders = Files.newDirectoryStream(parent, "epg*")) {
                for (Path folder : folders) {
                    if (Files.isDirectory(folder) && leftOver(folder)) {
                        stopServer(binaries, folder);
                        if (delete(folder)) {
                            removed++;
                        }
                    }
                }
            } catch (IOException e) {
                log.debug("Could not look for leftover test databases in {}", parent, e);
            }
        }
        if (removed > 0) {
            log.info("Removed {} test database(s) an earlier run left behind", removed);
        }
        return removed;
    }

    /** Whether nobody uses this data folder any more. */
    static boolean leftOver(Path folder) {
        Path lock = folder.resolve(LOCK_FILE);
        Instant now = Instant.now();
        if (!Files.exists(lock)) {
            return olderThan(folder, now, FAILED_START) && !Files.exists(folder.resolve("postmaster.pid"));
        }
        if (!olderThan(lock, now, STARTING)) {
            return false;
        }
        try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.WRITE)) {
            FileLock held = channel.tryLock();
            if (held == null) {
                return false;
            }
            held.release();
            return true;
        } catch (OverlappingFileLockException e) {
            return false;
        } catch (IOException e) {
            // Windows refuses some access to a file another process has locked: it is in use.
            return false;
        }
    }

    private static boolean olderThan(Path path, Instant now, Duration age) {
        try {
            return Files.getLastModifiedTime(path).toInstant().isBefore(now.minus(age));
        } catch (IOException e) {
            return false;
        }
    }

    /** Stops the server of a leftover folder, if one still runs there. */
    private static void stopServer(Path binaries, Path folder) {
        if (!Files.exists(folder.resolve("postmaster.pid"))) {
            return;
        }
        Optional<Path> pgCtl = pgCtl(binaries);
        if (pgCtl.isEmpty()) {
            log.warn("A test database left behind in {} still runs, and pg_ctl to stop it was not found", folder);
            return;
        }
        try {
            Process stop = new ProcessBuilder(pgCtl.get().toString(), "stop", "-D", folder.toString(), "-m", "immediate",
                    "-w", "-t", "20").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!stop.waitFor(30, TimeUnit.SECONDS)) {
                stop.destroyForcibly();
            }
            log.info("Stopped a test database an earlier run left running in {}", folder);
        } catch (IOException e) {
            log.warn("Could not stop the test database left running in {}", folder, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Optional<Path> pgCtl(Path binaries) {
        String name = System.getProperty("os.name").toLowerCase().contains("win") ? "pg_ctl.exe" : "pg_ctl";
        if (!Files.isDirectory(binaries)) {
            return Optional.empty();
        }
        try (Stream<Path> unpacked = Files.list(binaries)) {
            return unpacked.map(folder -> folder.resolve("bin").resolve(name)).filter(Files::isRegularFile).findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** @return whether the folder is gone; a file the stopped server still holds may keep it for now */
    private static boolean delete(Path folder) {
        try (Stream<Path> paths = Files.walk(folder)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Tried again on the next start.
                }
            });
        } catch (IOException e) {
            log.debug("Could not remove {}", folder, e);
        }
        return !Files.exists(folder);
    }
}
