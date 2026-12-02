package dev.argos.core.status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.notify.Notifications;
import dev.argos.core.notify.RecordingSender;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.ServerRole;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Servers that stay away are told once, restarts and revoked servers never. */
class ServerOutagesTest extends CoreIntegrationTest {

    private static final String URL = "https://discord.com/api/webhooks/123456789012345678/"
            + "abcdefghijklmnopqrstuvwxyzABCDEF0123456789_-";

    @Autowired
    ConnectionRegistry connections;

    @Autowired
    ServerRegistry servers;

    @Autowired
    Notifications notifications;

    @Autowired
    RecordingSender sender;

    /** Apart from the scheduled one, so the test decides when it looks and what time it is. */
    private ServerOutages outages;
    private final Instant start = Instant.now();

    @BeforeEach
    void webhook() throws Exception {
        // Connections of earlier tests would count as lost here.
        awaitUntil(() -> connections.open().isEmpty());
        outages = new ServerOutages(connections, servers, notifications);
        notifications.create(staffMember(TestRoles.MANAGER).id(), "staff", URL, List.of("server", "appeal"));
        sender.sent.clear();
    }

    @AfterEach
    void removeWebhooks() {
        jdbc.sql("DELETE FROM notification_webhooks").update();
    }

    @Test
    void aServerThatStaysAwayIsToldOnceAndAgainWhenItIsBack() throws Exception {
        String name = name();
        String token = servers.register(name, ServerRole.AGENT);
        CoreClient client = connected(token, ServerRole.AGENT);
        outages.check(start);
        client.close();
        awaitUntil(() -> connections.open().isEmpty());

        outages.check(start);
        outages.check(start.plus(ServerOutages.GRACE).minusSeconds(1));
        assertEquals(List.of(), titles(), "it may be a restart");
        outages.check(start.plus(ServerOutages.GRACE));
        outages.check(start.plus(ServerOutages.GRACE).plusSeconds(10));
        assertEquals(List.of("Server " + name + " disconnected"), titles());

        connected(token, ServerRole.AGENT);
        outages.check(start.plus(Duration.ofMinutes(7)));
        outages.check(start.plus(Duration.ofMinutes(8)));
        assertEquals(List.of("Server " + name + " disconnected", "Server " + name + " is back"), titles());
        assertEquals("After 7 minutes", embed(1).get("description").getAsString());
    }

    @Test
    void aRestartAndARevokedServerStayQuiet() throws Exception {
        String restarted = servers.register(name(), ServerRole.AGENT);
        String gone = name();
        CoreClient first = connected(restarted, ServerRole.AGENT);
        CoreClient revoked = connected(servers.register(gone, ServerRole.AGENT), ServerRole.AGENT);
        outages.check(start);
        first.close();
        revoked.close();
        awaitUntil(() -> connections.open().isEmpty());
        outages.check(start);

        connected(restarted, ServerRole.AGENT);
        servers.revoke(gone);
        outages.check(start.plusSeconds(60));
        outages.check(start.plus(Duration.ofMinutes(10)));

        assertEquals(List.of(), titles());
    }

    @Test
    void serversLostAtTheSameTimeShareAMessage() throws Exception {
        String server = name();
        String proxy = name();
        CoreClient one = connected(servers.register(server, ServerRole.AGENT), ServerRole.AGENT);
        CoreClient two = connected(servers.register(proxy, ServerRole.GATEWAY), ServerRole.GATEWAY);
        outages.check(start);
        one.close();
        two.close();
        awaitUntil(() -> connections.open().isEmpty());
        outages.check(start);
        outages.check(start.plus(ServerOutages.GRACE));

        assertEquals(List.of("2 servers disconnected"), titles());
        String lines = embed(0).get("description").getAsString();
        assertTrue(lines.matches("\\*\\*Proxy " + proxy + "\\*\\* since <t:\\d+:f>\n\\*\\*Server " + server
                + "\\*\\* since <t:\\d+:f>"), lines);
    }

    /** What was posted so far. Messages go out in order, so once the appeal is there, so is everything before it. */
    private List<String> titles() throws InterruptedException {
        notifications.appeal("Banned_Bob", "ban", 42, false, "Please");
        awaitUntil(() -> sender.sent.stream().anyMatch(sent -> title(sent).equals("New appeal")));
        sender.sent.removeIf(sent -> title(sent).equals("New appeal"));
        return sender.sent.stream().map(ServerOutagesTest::title).toList();
    }

    private static String title(RecordingSender.Sent sent) {
        return embed(sent).get("title").getAsString();
    }

    private JsonObject embed(int index) {
        return embed(sender.sent.get(index));
    }

    private static JsonObject embed(RecordingSender.Sent sent) {
        return sent.message().getAsJsonArray("embeds").get(0).getAsJsonObject();
    }

    private static String name() {
        return "out-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
