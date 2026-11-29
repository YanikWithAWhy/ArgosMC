package dev.argos.core.punishments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.CoreRequestException;
import dev.argos.common.Events;
import dev.argos.common.PunishmentCache;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.emergency.EmergencyMode;
import dev.argos.core.ip.IpHashKey;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.HistoryRequest;
import dev.argos.protocol.rpc.HistoryResult;
import dev.argos.protocol.rpc.PunishRequest;
import dev.argos.protocol.rpc.PunishResult;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.RevokeRequest;
import dev.argos.protocol.rpc.SecurityBanRequest;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Staff punish through the Agent, the Core applies the rules, and the Gateway learns about it. {@code /punish}
 * only works in game during the emergency mode, which these tests switch on.
 */
class PunishmentFlowTest extends CoreIntegrationTest {

    @Autowired
    IpHashKey ipHashKey;

    @Autowired
    EmergencyMode emergency;

    private CoreClient agent;
    private TestPlayer manager;

    @BeforeEach
    void connectAgent() throws Exception {
        agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        manager = staffMember(TestRoles.MANAGER);
        emergency.enable(manager.id(), "Console is down in a test");
    }

    @AfterEach
    void endEmergency() {
        emergency.disable(manager.id());
    }

    @Test
    void punishingInGameNeedsTheEmergencyMode() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");
        PunishmentInfo duringEmergency = punish(moderator, target, List.of("spam"), false).getFirst();
        assertEquals("EMERGENCY", jdbc.sql("SELECT source FROM punishments WHERE id = ?").param(duringEmergency.id())
                .query(String.class).single());

        emergency.disable(manager.id());

        assertEquals(ErrorCodes.CONSOLE_ONLY, errorOf(() -> punish(moderator, target, List.of("spam"), false)));
        // Immediate measures keep working.
        assertEquals(PunishmentType.SECURITY_BAN, securityBan(staffMember(TestRoles.SENIOR_MODERATOR), target).type());
    }

    @Test
    void levelsDecideTheKindOfPunishment() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");
        String code = "esc_" + target.name().substring(3).toLowerCase(java.util.Locale.ROOT);
        jdbc.sql("""
                INSERT INTO punishment_reasons (code, name, levels) VALUES (?, 'Escalating', ?::jsonb)
                """)
                .params(code, "[{\"kind\": \"WARN\"}, {\"kind\": \"MUTE\", \"duration\": \"PT6H\"},"
                        + " {\"kind\": \"BAN\", \"duration\": \"P7D\"}]")
                .update();

        PunishmentInfo first = punish(moderator, target, List.of(code), false).getFirst();
        PunishmentInfo second = punish(moderator, target, List.of(code), false).getFirst();
        PunishmentInfo third = punish(moderator, target, List.of(code), false).getFirst();
        PunishmentInfo fourth = punish(moderator, target, List.of(code), false).getFirst();

        assertEquals(PunishmentType.WARN, first.type());
        assertEquals(PunishmentType.MUTE, second.type());
        assertEquals(Duration.ofHours(6).toMillis(), second.endsAt() - second.startsAt());
        assertEquals(PunishmentType.BAN, third.type());
        assertEquals(Duration.ofDays(7).toMillis(), third.endsAt() - third.startsAt());
        assertEquals(PunishmentType.BAN, fourth.type(), "the last level repeats");
    }

    @Test
    void onlyStaffAllowedToSwitchTheEmergencyModeDoSo() {
        TestPlayer admin = staffMember(TestRoles.ADMIN);

        assertThrows(RuntimeException.class, () -> emergency.enable(admin.id(), "test"));
        assertThrows(RuntimeException.class, () -> emergency.disable(admin.id()));
    }

    @Test
    void firstHackingOffenceIsAThirtyDayBanTheGatewayEnforces() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");
        CoreClient gateway = client(GATEWAY_TOKEN, ServerRole.GATEWAY, new RecordingLogger());
        PunishmentCache gatewayCache = new PunishmentCache(null, new RecordingLogger());
        gatewayCache.bind(gateway);
        gateway.start();
        awaitUntil(gateway::isConnected);

        PunishmentInfo ban = punish(moderator, target, List.of("hacking"), false).getFirst();

        assertEquals(PunishmentType.BAN, ban.type());
        assertEquals(List.of("Hacking"), ban.reasons());
        assertEquals(Duration.ofDays(30).toMillis(), ban.endsAt() - ban.startsAt());
        awaitUntil(() -> gatewayCache.loginBlock(target.id(), null, System.currentTimeMillis()).isPresent());
    }

    @Test
    void repeatOffenceEscalates() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");

        punish(moderator, target, List.of("spam"), false);
        PunishmentInfo second = punish(moderator, target, List.of("spam"), false).getFirst();

        assertEquals(PunishmentType.MUTE, second.type());
        assertEquals(Duration.ofHours(6).toMillis(), second.endsAt() - second.startsAt());
    }

    @Test
    void reasonsOfOneKindAddUpAndKindsStaySeparate() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");

        List<PunishmentInfo> issued = punish(moderator, target, List.of("hacking", "bug_abuse", "insult"), false);

        PunishmentInfo ban = issued.stream().filter(p -> p.type() == PunishmentType.BAN).findFirst().orElseThrow();
        PunishmentInfo mute = issued.stream().filter(p -> p.type() == PunishmentType.MUTE).findFirst().orElseThrow();
        assertEquals(Duration.ofDays(33).toMillis(), ban.endsAt() - ban.startsAt());
        assertEquals(List.of("Hacking", "Bug abuse"), ban.reasons());
        assertEquals(Duration.ofHours(1).toMillis(), mute.endsAt() - mute.startsAt());
    }

    @Test
    void moderatorMayNotBanPermanently() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");

        assertEquals(ErrorCodes.NO_PERMISSION, errorOf(() -> punish(moderator, target, List.of("ban_evasion"), false)));
    }

    @Test
    void seniorModeratorBansPermanentlyAndByIp() throws Exception {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer target = player("Tgt");
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        JsonObject session = new JsonObject();
        session.addProperty("ip", "203.0.113.50");
        gateway.send(Events.player(EventTypes.SESSION_START, target.id(), target.name(), session));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM sessions WHERE player_uuid = ?").param(target.id())
                .query(Integer.class).single() == 1);

        PunishmentInfo ban = punish(senior, target, List.of("ban_evasion"), true).getFirst();

        assertEquals(PunishmentType.IP_BAN, ban.type());
        assertNull(ban.endsAt());
        assertEquals(ipHashKey.hasher().hash(InetAddress.ofLiteral("203.0.113.50")), ban.ipHash());
    }

    @Test
    void staffCannotBePunishedByEqualOrLowerRoles() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer admin = staffMember(TestRoles.ADMIN);

        assertEquals(ErrorCodes.TARGET_PROTECTED, errorOf(() -> punish(moderator, admin, List.of("spam"), false)));
    }

    @Test
    void playersWithoutRoleCannotPunish() throws Exception {
        TestPlayer nobody = player("Nob");
        TestPlayer target = player("Tgt");

        assertEquals(ErrorCodes.NO_PERMISSION, errorOf(() -> punish(nobody, target, List.of("spam"), false)));
    }

    @Test
    void unknownReasonIsRejected() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");

        assertEquals(ErrorCodes.UNKNOWN_REASON, errorOf(() -> punish(moderator, target, List.of("flying"), false)));
    }

    @Test
    void securityBanNeedsSeniorModeratorAndOpensACase() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer target = player("Tgt");

        assertEquals(ErrorCodes.NO_PERMISSION, errorOf(() -> securityBan(moderator, target)));
        PunishmentInfo ban = securityBan(senior, target);

        assertEquals(PunishmentType.SECURITY_BAN, ban.type());
        assertNotNull(ban.caseId());
        assertNull(ban.endsAt());
    }

    @Test
    void issuerMayCorrectOwnPunishmentButOtherModeratorsMayNot() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer otherModerator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Tgt");
        PunishmentInfo first = punish(moderator, target, List.of("spam"), false).getFirst();
        PunishmentInfo second = punish(moderator, target, List.of("insult"), false).getFirst();

        assertEquals(ErrorCodes.NO_PERMISSION, errorOf(() -> revoke(otherModerator, first)));
        revoke(moderator, first);
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        revoke(senior, second);

        assertEquals(ErrorCodes.ALREADY_REVOKED, errorOf(() -> revoke(senior, second)));
    }

    @Test
    void historyShowsJustificationToStaff() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        TestPlayer target = player("Tgt");
        punish(moderator, target, List.of("spam"), false);

        onAgent(supporter);
        HistoryResult history = agent.request(Actions.HISTORY, new HistoryRequest(supporter.id(), target.name()),
                HistoryResult.class).get(10, TimeUnit.SECONDS);

        assertEquals(1, history.punishments().size());
        assertEquals("spammed the chat in a test", history.punishments().getFirst().justification());
        assertEquals(moderator.name(), history.punishments().getFirst().issuedBy());
    }

    private List<PunishmentInfo> punish(TestPlayer actor, TestPlayer target, List<String> reasons, boolean ipBan)
            throws Exception {
        onAgent(actor);
        PunishRequest request = new PunishRequest(actor.id(), target.name(), reasons, ipBan, "spammed the chat in a test");
        return agent.request(Actions.PUNISH, request, PunishResult.class).get(10, TimeUnit.SECONDS).punishments();
    }

    private PunishmentInfo securityBan(TestPlayer actor, TestPlayer target) throws Exception {
        onAgent(actor);
        return agent.request(Actions.SECURITY_BAN, new SecurityBanRequest(actor.id(), target.name(), "account sold"),
                PunishResult.class).get(10, TimeUnit.SECONDS).punishments().getFirst();
    }

    private void revoke(TestPlayer actor, PunishmentInfo punishment) throws Exception {
        onAgent(actor);
        agent.request(Actions.REVOKE, new RevokeRequest(actor.id(), punishment.id(), "wrong reason"), PunishResult.class)
                .get(10, TimeUnit.SECONDS);
    }

    private static String errorOf(ThrowingAction action) {
        ExecutionException failure = assertThrows(ExecutionException.class, action::run);
        return assertInstanceOf(CoreRequestException.class, failure.getCause()).code();
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}
