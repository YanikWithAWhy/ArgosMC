package dev.argos.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.PunishmentType;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoginGuardTest {

    @TempDir
    Path directory;

    @Test
    void letsPlayersInWhileNothingIsKnownUnlessConfiguredOtherwise() {
        PunishmentCache empty = new PunishmentCache(null, new PunishmentCacheTest.SilentLogger());

        assertTrue(guard(empty, true).check(UUID.randomUUID(), null, true).isEmpty());
        assertFalse(guard(empty, false).check(UUID.randomUUID(), null, true).isEmpty());
    }

    @Test
    void bannedPlayerGetsTheBanMessage() {
        UUID player = UUID.randomUUID();
        PunishmentCache cache = new PunishmentCache(null, new PunishmentCacheTest.SilentLogger());
        cache.replaceAll(List.of(PunishmentCacheTest.ban(5, PunishmentType.BAN, player, null, null)));

        String message = guard(cache, true).check(player, null, true).orElseThrow();

        assertTrue(message.contains("Hacking") && message.contains("#5"), message);
    }

    @Test
    void banScreenOffersACodeOnlyWhenTheCoreCanTakeIt() {
        UUID player = UUID.randomUUID();
        PunishmentCache cache = new PunishmentCache(null, new PunishmentCacheTest.SilentLogger());
        cache.replaceAll(List.of(PunishmentCacheTest.ban(5, PunishmentType.BAN, player, null, null)));
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());
        LoginGuard guard = new LoginGuard(cache, messages, true);

        assertFalse(guard.check(player, null, true).orElseThrow().contains("ppeal"), "appeals are off");

        messages.useAppealPage("https://argos.example.net/appeal");
        String offline = guard.check(player, null, true).orElseThrow();
        assertTrue(offline.contains("https://argos.example.net/appeal") && offline.contains("Join again"), offline);
        assertFalse(offline.contains("Your code"), offline);
    }

    @Test
    void banScreenShowsNoWayToAppealWithoutProofOfTheAccount() {
        UUID player = UUID.randomUUID();
        PunishmentCache cache = new PunishmentCache(null, new PunishmentCacheTest.SilentLogger());
        cache.replaceAll(List.of(PunishmentCacheTest.ban(5, PunishmentType.BAN, player, null, null)));
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());
        messages.useAppealPage("https://argos.example.net/appeal");

        String denial = new LoginGuard(cache, messages, true).check(player, null, false).orElseThrow();

        assertFalse(denial.contains("ppeal"), denial);
    }

    @Test
    void someoneElsesIpBanSaysWhoCanAppealIt() {
        Messages messages = Messages.load(directory, new PunishmentCacheTest.SilentLogger());
        messages.useAppealPage("https://argos.example.net/appeal");
        LoginGuard guard = new LoginGuard(new PunishmentCache(null, new PunishmentCacheTest.SilentLogger()), messages,
                true);
        var ban = PunishmentCacheTest.ban(5, PunishmentType.IP_BAN, UUID.randomUUID(), null, "hash");

        assertTrue(guard.denial(UUID.randomUUID(), ban).contains("another account"));
        assertFalse(guard.denial(ban.playerId(), ban).contains("another account"));
    }

    @Test
    void sessionDataNeverHasAnAddressWithoutBeingAsked() throws Exception {
        PunishmentCache cache = new PunishmentCache(null, new PunishmentCacheTest.SilentLogger());

        var data = guard(cache, true).sessionData(UUID.randomUUID(), null, -1, null);

        assertFalse(data.has("ip"));
        assertFalse(data.has("protocolVersion"));
        assertEquals("203.0.113.9", guard(cache, true)
                .sessionData(UUID.randomUUID(), InetAddress.getByName("203.0.113.9"), 775, "play.example.com")
                .get("ip").getAsString());
    }

    @Test
    void newAccountBanKicksOnlyThatPlayer() {
        UUID player = UUID.randomUUID();
        LoginGuard guard = guard(new PunishmentCache(null, new PunishmentCacheTest.SilentLogger()), true);

        assertEquals(List.of(player), guard.playersToKick(PunishmentCacheTest.ban(1, PunishmentType.BAN, player, null, null)));
        assertEquals(List.of(), guard.playersToKick(PunishmentCacheTest.ban(2, PunishmentType.MUTE, player, null, null)));
    }

    private LoginGuard guard(PunishmentCache cache, boolean allowWhenUnknown) {
        return new LoginGuard(cache, Messages.load(directory, new PunishmentCacheTest.SilentLogger()), allowWhenUnknown);
    }
}
