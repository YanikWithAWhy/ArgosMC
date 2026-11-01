package dev.argos.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.PunishmentRevoked;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PunishmentCacheTest {

    private static final long NOW = 1_800_000_000_000L;

    @TempDir
    Path directory;

    private final UUID player = UUID.randomUUID();

    @Test
    void activeBanBlocksLoginUntilItEnds() {
        PunishmentCache cache = new PunishmentCache(null, new SilentLogger());
        cache.replaceAll(List.of(ban(1, PunishmentType.BAN, player, NOW + 1_000, null)));

        assertTrue(cache.loginBlock(player, null, NOW).isPresent());
        assertFalse(cache.loginBlock(player, null, NOW + 1_000).isPresent());
    }

    @Test
    void ipBanBlocksOtherAccountsOnTheSameAddress() {
        PunishmentCache cache = new PunishmentCache(null, new SilentLogger());
        cache.replaceAll(List.of(ban(1, PunishmentType.IP_BAN, player, null, "abc")));

        assertTrue(cache.loginBlock(UUID.randomUUID(), "abc", NOW).isPresent());
        assertFalse(cache.loginBlock(UUID.randomUUID(), "other", NOW).isPresent());
    }

    @Test
    void revokedBanNoLongerBlocks() {
        PunishmentCache cache = new PunishmentCache(null, new SilentLogger());
        cache.add(ban(1, PunishmentType.SECURITY_BAN, player, null, null));

        cache.remove(new PunishmentRevoked(1, player));

        assertFalse(cache.loginBlock(player, null, NOW).isPresent());
    }

    @Test
    void warningsAreNotKept() {
        PunishmentCache cache = new PunishmentCache(null, new SilentLogger());

        cache.add(ban(1, PunishmentType.WARN, player, NOW, null));

        assertFalse(cache.isLoaded());
        assertFalse(cache.loginBlock(player, null, NOW).isPresent());
    }

    @Test
    void survivesARestart() {
        Path file = directory.resolve("punishments.json");
        new PunishmentCache(file, new SilentLogger()).replaceAll(List.of(ban(7, PunishmentType.MUTE, player, null, null)));

        PunishmentCache reloaded = new PunishmentCache(file, new SilentLogger());

        assertTrue(reloaded.isLoaded());
        assertEquals(7, reloaded.mute(player, NOW).orElseThrow().id());
    }

    @Test
    void catchingUpTellsWhatWasMissed() {
        PunishmentCache cache = new PunishmentCache(null, new SilentLogger());
        cache.replaceAll(List.of(ban(1, PunishmentType.MUTE, player, null, null),
                ban(2, PunishmentType.MUTE, UUID.randomUUID(), 1_000L, null)));
        List<Long> lifted = new ArrayList<>();
        List<Long> added = new ArrayList<>();
        cache.onRevoked(punishment -> lifted.add(punishment.id()));
        cache.onAdded(punishment -> added.add(punishment.id()));

        cache.catchUp(List.of(ban(3, PunishmentType.BAN, UUID.randomUUID(), null, null)));

        assertEquals(List.of(1L), lifted, "the mute that ran out long ago was not lifted");
        assertEquals(List.of(3L), added);
        assertFalse(cache.mute(player, NOW).isPresent());
    }

    static PunishmentInfo ban(long id, PunishmentType type, UUID player, Long endsAt, String ipHash) {
        return new PunishmentInfo(id, player, "Steve", type, List.of("Hacking"), NOW - 1_000, endsAt, 3L, ipHash);
    }

    static final class SilentLogger implements ArgosLogger {

        @Override
        public void info(String message) {
        }

        @Override
        public void warn(String message) {
        }

        @Override
        public void error(String message, Throwable error) {
        }
    }
}
