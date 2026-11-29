package dev.argos.core.connections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.CoreRequestException;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.RoleService;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.HistoryRequest;
import dev.argos.protocol.rpc.HistoryResult;
import dev.argos.protocol.rpc.PresenceReport;
import dev.argos.protocol.rpc.PresenceResult;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A game server speaks only for players the proxy sees on it (finding F-01): a compromised server holds a valid token,
 * and without this check could act in any staff member's name.
 */
class ActorCheckTest extends CoreIntegrationTest {

    @Autowired
    OnlinePlayers online;

    @Autowired
    RoleService roleService;

    private CoreClient agent;

    @BeforeEach
    void connectAgent() throws Exception {
        agent = connected(AGENT_TOKEN, ServerRole.AGENT);
    }

    @Test
    void aStaffMemberOnTheServerIsServedWhateverTheCase() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        online.at(supporter.id(), AGENT_SERVER.toUpperCase());

        assertTrue(history(supporter).get(10, TimeUnit.SECONDS).punishments().isEmpty());
    }

    @Test
    void aStaffMemberTheProxySeesElsewhereIsRefusedAndManagersHear() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        online.at(supporter.id(), "survival");

        assertEquals(ErrorCodes.NO_PERMISSION, code(history(supporter)));
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_log WHERE action = 'server_actor_refused' AND target_uuid = ?
                  AND details->>'server' = ? AND details->>'seenOn' = 'survival'
                """).params(supporter.id(), AGENT_SERVER).query(Integer.class).single());
    }

    @Test
    void someoneArgosDoesNotSeeAnywhereIsNotServed() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);

        assertEquals(ErrorCodes.UNAVAILABLE, code(history(supporter)));
    }

    @Test
    void aCommandRightAfterASwitchWaitsForTheProxy() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        online.at(supporter.id(), "survival");

        CompletableFuture<HistoryResult> pending = history(supporter);
        Thread.sleep(800);
        online.at(supporter.id(), AGENT_SERVER);

        assertTrue(pending.get(10, TimeUnit.SECONDS).punishments().isEmpty(), "the switch came in time");
    }

    @Test
    void onlyTheProxySaysWhoIsWhere() throws Exception {
        TestPlayer player = player("Mov");
        JsonObject to = new JsonObject();
        to.addProperty("to", AGENT_SERVER);
        agent.send(Events.player(EventTypes.SERVER_SWITCH, player.id(), player.name(), to));
        PresenceReport report = new PresenceReport(List.of(new PresenceReport.Present(player.id(), player.name(),
                AGENT_SERVER)));

        assertEquals(ErrorCodes.NO_PERMISSION, code(agent.request(Actions.PRESENCE, report, PresenceResult.class)),
                "a game server may not report presence");
        Thread.sleep(2_500);
        assertTrue(online.serverOf(player.id()).isEmpty(), "nor move anyone with a switch event");

        CoreClient proxy = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        PresenceResult taken = proxy.request(Actions.PRESENCE, report, PresenceResult.class).get(10, TimeUnit.SECONDS);
        assertEquals(1, taken.known());
        assertEquals(AGENT_SERVER, online.serverOf(player.id()).orElseThrow());
    }

    @Test
    void serverTokensAreForManagerOnly() {
        TestPlayer manager = staffMember(TestRoles.MANAGER);

        RequestException refused = assertThrows(RequestException.class, () -> roleService.create(manager.id(),
                "Server admin " + manager.id().toString().substring(0, 6), List.of("servers.manage"), null, false));
        assertEquals(ErrorCodes.INVALID_REQUEST, refused.code(), refused.getMessage());
        assertTrue(refused.getMessage().startsWith("Only Managers can"), refused.getMessage());
        assertFalse(jdbc.sql("SELECT EXISTS (SELECT 1 FROM staff_roles WHERE NOT owner AND 'servers.manage' = ANY (permissions))")
                .query(Boolean.class).single(), "no role below Manager has it");
    }

    private CompletableFuture<HistoryResult> history(TestPlayer actor) {
        return agent.request(Actions.HISTORY, new HistoryRequest(actor.id(), player("Tgt").name()), HistoryResult.class);
    }

    private static String code(CompletableFuture<?> request) {
        ExecutionException failure = assertThrows(ExecutionException.class, () -> request.get(10, TimeUnit.SECONDS));
        return assertInstanceOf(CoreRequestException.class, failure.getCause()).code();
    }
}
