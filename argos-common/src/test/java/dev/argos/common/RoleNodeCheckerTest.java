package dev.argos.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.RoleNodes;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The client is never started, so whatever the checker reports stays in its queue to be counted. */
class RoleNodeCheckerTest {

    private static final UUID STEVE = UUID.randomUUID();

    private static final ArgosLogger QUIET = new ArgosLogger() {
        @Override
        public void info(String message) {
        }

        @Override
        public void warn(String message) {
        }

        @Override
        public void error(String message, Throwable error) {
        }
    };

    private final Set<String> granted = new HashSet<>();
    private final CoreClient client = new CoreClient(CoreConnectionConfig.of("ws://localhost:1/agent", "token"),
            new Hello(ProtocolVersion.CURRENT, ServerRole.GATEWAY, false, false, "Velocity", "test", "test"),
            QUIET, null);
    private final RoleNodeChecker checker = new RoleNodeChecker(client, new RoleNodeChecker.Permissions() {
        @Override
        public boolean has(UUID player, String node) {
            return granted.contains(node);
        }

        @Override
        public Map<UUID, String> online() {
            return Map.of(STEVE, "Steve");
        }
    }, QUIET);

    private static RoleNodes nodes(boolean active) {
        return new RoleNodes(active, "argos.role.wildcard-probe", List.of(
                new RoleNodes.RoleNode(1, "argos.role.moderator", 20),
                new RoleNodes.RoleNode(2, "argos.role.admin", 40)), List.of(), false);
    }

    @AfterEach
    void close() {
        checker.close();
    }

    @Test
    void reportsAtLoginAndThenOnlyChanges() {
        checker.update(nodes(true));
        granted.add("argos.role.moderator");

        checker.joined(STEVE, "Steve");
        checker.tick();
        checker.tick();
        assertEquals(1, client.pendingEvents(), "unchanged results are not sent again");

        granted.add("argos.role.admin");
        checker.tick();
        assertEquals(2, client.pendingEvents());

        granted.add("argos.role.wildcard-probe");
        checker.tick();
        assertEquals(3, client.pendingEvents(), "a wildcard is a change too");

        checker.switched(STEVE, "Steve");
        assertEquals(3, client.pendingEvents());
    }

    @Test
    void nothingIsCheckedWhileRolesComeFromTheConsole() {
        checker.update(nodes(false));
        granted.add("argos.role.moderator");

        checker.joined(STEVE, "Steve");
        checker.tick();

        assertEquals(0, client.pendingEvents());
    }
}
