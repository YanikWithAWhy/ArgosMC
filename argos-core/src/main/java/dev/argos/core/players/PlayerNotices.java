package dev.argos.core.players;

import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.support.AfterCommit;
import dev.argos.protocol.Push;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PlayerNotice;
import dev.argos.protocol.rpc.Topics;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Messages for a player in game: shown at once while the player is on a server with an Agent, otherwise kept until
 * they next join one. Each is shown once; one not shown within {@link #KEPT} is dropped.
 */
@Component
public class PlayerNotices {

    static final Duration KEPT = Duration.ofDays(30);

    private static final Logger log = LoggerFactory.getLogger(PlayerNotices.class);

    private record Notice(String key, List<String> args) {
    }

    private final JdbcClient jdbc;
    private final ConnectionRegistry connections;
    private final OnlinePlayers online;

    PlayerNotices(JdbcClient jdbc, ConnectionRegistry connections, OnlinePlayers online) {
        this.jdbc = jdbc;
        this.connections = connections;
        this.online = online;
    }

    /**
     * Shows the notice once the transaction commits if the player is on a server with an Agent, or keeps it for
     * their next join.
     *
     * @param caseId the case it is about, so {@link #withdraw} can take a kept one back; {@code null} for none
     * @param key message key the Agents translate
     */
    public void queue(UUID player, Long caseId, String key, List<String> args) {
        Optional<Connection> here = online.serverOf(player).flatMap(this::agentOf);
        if (here.isPresent()) {
            Connection connection = here.get();
            AfterCommit.run(() -> send(player, connection, List.of(new Notice(key, args))));
            return;
        }
        jdbc.sql("""
                INSERT INTO player_notices (player_uuid, case_id, message_key, args) VALUES (?, ?, ?, ?::text[])
                """)
                .params(player, caseId, key, array(args))
                .update();
    }

    /** Takes back the kept notices about a case, e.g. when its verdict is corrected. */
    public void withdraw(long caseId) {
        jdbc.sql("DELETE FROM player_notices WHERE case_id = ?").param(caseId).update();
    }

    /**
     * The player joined the server of this connection: shows what was kept for them. They leave the table with the
     * event's transaction and are sent once it commits, so each is shown once even if the player joins two servers
     * at the same time.
     */
    public void joined(UUID player, Connection connection) {
        if (!agent(connection)) {
            return;
        }
        List<Notice> due = jdbc.sql("""
                WITH taken AS (DELETE FROM player_notices WHERE player_uuid = ? RETURNING *)
                SELECT message_key, args FROM taken WHERE created_at > now() - ?::interval ORDER BY id
                """)
                .params(player, KEPT.toSeconds() + " seconds")
                .query((rs, row) -> new Notice(rs.getString("message_key"), strings(rs.getArray("args"))))
                .list();
        if (!due.isEmpty()) {
            AfterCommit.run(() -> send(player, connection, due));
        }
    }

    /** Drops the notices nobody saw in time. */
    public int purge() {
        return jdbc.sql("DELETE FROM player_notices WHERE created_at < now() - ?::interval")
                .param(KEPT.toSeconds() + " seconds")
                .update();
    }

    private Optional<Connection> agentOf(String server) {
        return connections.open().stream()
                .filter(connection -> agent(connection) && connection.server().name().equalsIgnoreCase(server))
                .findFirst();
    }

    private static void send(UUID player, Connection connection, List<Notice> notices) {
        for (Notice notice : notices) {
            try {
                connection.send(new Push(Topics.PLAYER_NOTICE,
                        Payloads.toJson(new PlayerNotice(player, notice.key(), notice.args()))));
            } catch (RuntimeException e) {
                log.warn("Could not show a notice to {} on '{}': {}", player, connection.server().name(),
                        e.getMessage());
            }
        }
    }

    private static boolean agent(Connection connection) {
        return connection.hello().role() == ServerRole.AGENT;
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static String array(List<String> values) {
        return values.stream().map(value -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(Collectors.joining(",", "{", "}"));
    }
}
