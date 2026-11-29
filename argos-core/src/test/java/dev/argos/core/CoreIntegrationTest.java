package dev.argos.core;

import static org.junit.jupiter.api.Assertions.fail;

import dev.argos.common.CoreClient;
import dev.argos.common.CoreConnectionConfig;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Base for tests against the running Core, with real WebSocket clients. All subclasses share one application
 * context and one database, so tests use fresh player ids and names.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "argos.core.ip-hash-key-file=build/test-data/ip-hash.key",
                "argos.core.skip-db-password-check=true",
                // Tests never reach out to GitHub for word lists.
                "argos.core.panoptes.fetch-lists=false",
                "argos.core.appeals.enabled=true",
                // Webhook messages go to RecordingSender instead of Discord.
                "argos.test.record-webhooks=true",
                // A free port for health and metrics, so tests never clash with a running dev Core.
                "management.server.port=0",
                "argos.core.management-token=" + CoreIntegrationTest.MANAGEMENT_TOKEN,
                "argos.core.bootstrap-servers[0].name=test-lobby",
                "argos.core.bootstrap-servers[0].role=AGENT",
                "argos.core.bootstrap-servers[0].token=test-token-lobby",
                "argos.core.bootstrap-servers[1].name=test-proxy",
                "argos.core.bootstrap-servers[1].role=GATEWAY",
                "argos.core.bootstrap-servers[1].token=test-token-proxy",
        })
@Import(EmbeddedDatabaseConfiguration.class)
public abstract class CoreIntegrationTest {

    protected static final String AGENT_TOKEN = "test-token-lobby";
    /** The name the test agent is registered under, which is also its name in the proxy. */
    protected static final String AGENT_SERVER = "test-lobby";
    protected static final String GATEWAY_TOKEN = "test-token-proxy";
    protected static final String MANAGEMENT_TOKEN = "test-management-token-0123456789abcdef";

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected PlayerDirectory players;

    @Autowired
    protected StaffDirectory staff;

    @Autowired
    protected RoleRepository roles;

    @Autowired
    private dev.argos.core.players.OnlinePlayers whereabouts;

    private final List<CoreClient> clients = new ArrayList<>();

    /**
     * Tests give out roles directly, as Managers do in the Console. Those about roles from permission nodes switch
     * with {@link #rolesFrom(String)}.
     */
    @BeforeEach
    void rolesFromTheConsole() {
        rolesFrom("CONSOLE");
    }

    /** @param source CONSOLE or NODES */
    protected void rolesFrom(String source) {
        jdbc.sql("INSERT INTO core_settings (key, value) VALUES ('role_source', ?::jsonb) "
                        + "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value")
                .param("{\"mode\": \"" + source + "\"}")
                .update();
    }

    @AfterEach
    void closeClients() {
        clients.forEach(CoreClient::close);
        clients.clear();
    }

    /** A client that is not started yet, so listeners can be registered first. */
    protected CoreClient client(String token, ServerRole role, RecordingLogger logger) {
        CoreConnectionConfig config = CoreConnectionConfig.of("ws://localhost:" + port + "/agent", token);
        String platform = role == ServerRole.AGENT ? "Paper" : "Velocity";
        CoreClient client = new CoreClient(config, new Hello(ProtocolVersion.CURRENT, role, false, false, platform, "test",
                "test"), logger, null);
        clients.add(client);
        return client;
    }

    protected CoreClient connected(String token, ServerRole role) throws InterruptedException {
        CoreClient client = client(token, role, new RecordingLogger());
        client.start();
        awaitUntil(client::isConnected);
        return client;
    }

    /** Creates a player who has "joined" the network. */
    protected TestPlayer player(String prefix) {
        UUID id = UUID.randomUUID();
        String name = prefix + id.toString().substring(0, 8);
        players.touch(id, name, Instant.now());
        return new TestPlayer(id, name);
    }

    /** Puts the player on the test agent's server, as the proxy would report it; the agent may then speak for them. */
    protected TestPlayer onAgent(TestPlayer player) {
        whereabouts.at(player.id(), AGENT_SERVER);
        return player;
    }

    /** A player with the role of this name, e.g. one of {@link dev.argos.core.staff.TestRoles}. */
    protected TestPlayer staffMember(Role role) {
        Role stored = roles.findByName(role.name()).orElseThrow();
        TestPlayer player = player(role.name().replace(" ", "").substring(0, 3));
        staff.assign(player.id(), stored);
        return player;
    }

    protected static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Condition not met within 15 seconds");
            }
            Thread.sleep(50);
        }
    }

    public record TestPlayer(UUID id, String name) {
    }
}
