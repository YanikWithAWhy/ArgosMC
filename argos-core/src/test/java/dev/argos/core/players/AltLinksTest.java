package dev.argos.core.players;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.players.AltLinks.Link;
import dev.argos.core.risk.RiskEngine;
import dev.argos.core.risk.RiskEngine.Factor;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Accounts on the same internet connection are linked, as strongly as the connection allows. */
class AltLinksTest extends CoreIntegrationTest {

    @Autowired
    AltLinks links;

    @Autowired
    RiskEngine risk;

    @Test
    void theStrengthFollowsHowManyAccountsUseTheConnection() {
        assertEquals(AltLinks.STRONG, AltLinks.strength(2, false));
        assertEquals(AltLinks.STRONG, AltLinks.strength(AltLinks.FEW, false));
        assertEquals(AltLinks.MEDIUM, AltLinks.strength(AltLinks.FEW + 1, false));
        assertEquals(AltLinks.MEDIUM, AltLinks.strength(AltLinks.MANY, false));
        assertEquals(AltLinks.WEAK, AltLinks.strength(AltLinks.MANY + 1, false));
        assertEquals(AltLinks.WEAK, AltLinks.strength(2, true), "strangers share a VPN");
    }

    @Test
    void twoAccountsOnOneConnectionAreStronglyLinkedOnce() {
        long address = address(false);
        TestPlayer first = player("Alt");
        TestPlayer second = player("Alt");
        session(first, address, Duration.ofDays(2));
        session(second, address, Duration.ZERO);

        links.refresh(second.id(), address);
        links.refresh(second.id(), address);

        Link link = only(links.linked(first.id()));
        assertEquals(second.id(), link.account());
        assertEquals(AltLinks.STRONG, link.confidence(), 0.001);
        assertTrue(link.strong());
        assertFalse(link.banned());
        assertEquals(first.id(), only(links.linked(second.id())).account(), "seen from both sides");
        assertEquals(1, rows(address), "a second login only brings the link up to date");
    }

    @Test
    void aBusierConnectionLinksLessStronglyAlsoForThePairsBefore() {
        long address = address(false);
        TestPlayer first = player("Flat");
        TestPlayer second = player("Flat");
        session(first, address, Duration.ofDays(3));
        session(second, address, Duration.ofDays(2));
        links.refresh(second.id(), address);
        assertTrue(only(links.linked(first.id())).strong());

        TestPlayer last = null;
        for (int i = 0; i < 4; i++) {
            last = player("Flat");
            session(last, address, Duration.ofHours(i));
        }
        links.refresh(last.id(), address);

        Link before = links.linked(first.id()).stream().filter(link -> link.account().equals(second.id()))
                .findFirst().orElseThrow();
        assertEquals(AltLinks.MEDIUM, before.confidence(), 0.001, "six accounts share it now");
        assertFalse(before.strong());
    }

    @Test
    void aVpnLinksWeaklyAndACrowdedConnectionLinksNobody() {
        long vpn = address(true);
        TestPlayer first = player("Vpn");
        TestPlayer second = player("Vpn");
        session(first, vpn, Duration.ofDays(1));
        session(second, vpn, Duration.ZERO);
        links.refresh(second.id(), vpn);
        assertEquals(AltLinks.WEAK, only(links.linked(first.id())).confidence(), 0.001);

        long crowded = address(false);
        List<TestPlayer> crowd = new ArrayList<>();
        for (int i = 0; i <= AltLinks.CROWD; i++) {
            TestPlayer player = player("Geyser");
            session(player, crowded, Duration.ofMinutes(i));
            crowd.add(player);
        }
        links.refresh(crowd.getFirst().id(), crowded);
        assertEquals(0, rows(crowded), "a Geyser server without real addresses links nobody");
    }

    @Test
    void linkingAllFindsWhatTheLoginsWouldHaveFound() {
        long address = address(false);
        TestPlayer first = player("Old");
        TestPlayer second = player("Old");
        TestPlayer third = player("Old");
        session(first, address, Duration.ofDays(20));
        session(second, address, Duration.ofDays(10));
        session(third, address, Duration.ofDays(1));

        links.linkAll();

        assertEquals(3, rows(address));
        assertEquals(2, links.linked(first.id()).size());
    }

    @Test
    void aStronglyLinkedBannedAccountRaisesTheRiskUntilTheBanEnds() {
        long address = address(false);
        TestPlayer evader = player("Eva");
        TestPlayer banned = player("Ban");
        session(banned, address, Duration.ofDays(1));
        session(evader, address, Duration.ZERO);
        links.refresh(evader.id(), address);
        assertTrue(links.bannedPartners(evader.id()).isEmpty());
        assertTrue(factor(evader).isEmpty());

        long ban = ban(banned);

        assertEquals(List.of(banned.name()), links.bannedPartners(evader.id()));
        Link link = only(links.linked(evader.id()));
        assertTrue(link.banned());
        Factor factor = factor(evader).orElseThrow();
        assertEquals(30, factor.points());
        assertTrue(factor.detail().contains(banned.name()), factor.detail());

        jdbc.sql("UPDATE punishments SET revoked_at = now() WHERE id = ?").param(ban).update();
        assertTrue(links.bannedPartners(evader.id()).isEmpty());
    }

    @Test
    void aWeakLinkToABannedAccountDoesNotCount() {
        long vpn = address(true);
        TestPlayer player = player("Vpn");
        TestPlayer banned = player("Ban");
        session(banned, vpn, Duration.ofDays(1));
        session(player, vpn, Duration.ZERO);
        links.refresh(player.id(), vpn);
        ban(banned);

        assertTrue(only(links.linked(player.id())).banned(), "shown in the Console");
        assertTrue(links.bannedPartners(player.id()).isEmpty(), "but not counted");
    }

    @Test
    void argosBringsAJoinRuleForBanEvasionInTestMode() {
        Boolean testMode = jdbc.sql("SELECT test_mode FROM panoptes_rules WHERE name = 'Linked to a banned account'")
                .query(Boolean.class).single();
        assertTrue(testMode);
    }

    private long address(boolean vpn) {
        String hash = UUID.randomUUID().toString();
        return jdbc.sql("""
                INSERT INTO ip_hashes (ip_hmac, subnet_hmac, vpn, first_seen, last_seen)
                VALUES (?, ?, ?, now(), now()) RETURNING id
                """)
                .params(hash, "subnet-" + hash, vpn)
                .query(Long.class)
                .single();
    }

    private void session(TestPlayer player, long address, Duration ago) {
        jdbc.sql("INSERT INTO sessions (id, player_uuid, started_at, ip_hash_id) VALUES (?, ?, ?, ?)")
                .params(UUID.randomUUID(), player.id(),
                        OffsetDateTime.ofInstant(Instant.now().minus(ago), ZoneOffset.UTC), address)
                .update();
    }

    private long ban(TestPlayer player) {
        return jdbc.sql("""
                INSERT INTO punishments (target_uuid, type, justification, source) VALUES (?, 'BAN', 'test', 'CONSOLE')
                RETURNING id
                """)
                .param(player.id())
                .query(Long.class)
                .single();
    }

    private int rows(long address) {
        return jdbc.sql("SELECT count(*) FROM alt_links WHERE ip_hash_id = ?").param(address)
                .query(Integer.class).single();
    }

    private java.util.Optional<Factor> factor(TestPlayer player) {
        return risk.assess(player.id(), null, null, Instant.now()).factors().stream()
                .filter(factor -> factor.key().equals("banned_alt")).findFirst();
    }

    private static Link only(List<Link> found) {
        assertEquals(1, found.size(), found.toString());
        return found.getFirst();
    }
}
