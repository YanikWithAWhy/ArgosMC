package dev.argos.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Leftover embedded databases go, ones still in use stay. No database runs here; the folders only look like it. */
class LeftoverDatabasesTest {

    @TempDir
    Path parent;

    @Test
    void aFolderNobodyLocksAnyMoreIsRemoved() throws IOException {
        Path leftover = folder("epg111", Duration.ofMinutes(5), true);

        assertTrue(LeftoverDatabases.leftOver(leftover));
        assertEquals(1, LeftoverDatabases.clean(parent.resolve("binaries"), List.of(parent)));
        assertFalse(Files.exists(leftover));
    }

    @Test
    void aFolderSomeoneLocksStays() throws IOException {
        Path inUse = folder("epg222", Duration.ofMinutes(5), true);
        try (FileChannel channel = FileChannel.open(inUse.resolve(LeftoverDatabases.LOCK_FILE), StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            assertTrue(lock.isValid());
            assertFalse(LeftoverDatabases.leftOver(inUse), "the lock is held: a database runs there");
            assertEquals(0, LeftoverDatabases.clean(parent.resolve("binaries"), List.of(parent)));
        }
        assertTrue(Files.exists(inUse));
    }

    @Test
    void aFolderThatIsJustStartingStays() throws IOException {
        Path starting = folder("epg333", Duration.ofSeconds(2), true);

        assertFalse(LeftoverDatabases.leftOver(starting), "its database may not have locked it yet");
    }

    @Test
    void aFolderWithoutALockIsRemovedOnlyWhenItIsOld() throws IOException {
        Path failed = folder("epg444", Duration.ofHours(2), false);
        Path fresh = folder("epg555", Duration.ofMinutes(1), false);
        Path other = Files.createDirectory(parent.resolve("something-else"));

        assertEquals(1, LeftoverDatabases.clean(parent.resolve("binaries"), List.of(parent)));
        assertFalse(Files.exists(failed), "a start that failed before it locked the folder");
        assertTrue(Files.exists(fresh), "may still be starting");
        assertTrue(Files.exists(other), "only data folders of the embedded database are looked at");
    }

    /** A data folder of the given age, with some content and, if asked, a lock file. */
    private Path folder(String name, Duration age, boolean withLock) throws IOException {
        Path folder = Files.createDirectory(parent.resolve(name));
        Files.writeString(Files.createDirectory(folder.resolve("base")).resolve("data"), "rows");
        FileTime then = FileTime.from(Instant.now().minus(age));
        if (withLock) {
            Path lock = Files.writeString(folder.resolve(LeftoverDatabases.LOCK_FILE), "");
            Files.setLastModifiedTime(lock, then);
        }
        Files.setLastModifiedTime(folder, then);
        return folder;
    }
}
