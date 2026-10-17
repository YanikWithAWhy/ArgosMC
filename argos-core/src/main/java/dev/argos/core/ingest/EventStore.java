package dev.argos.core.ingest;

import dev.argos.core.servers.RegisteredServer;
import dev.argos.protocol.Event;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class EventStore {

    private final JdbcTemplate jdbc;

    public EventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores the events and updates the players they mention. Events stored before are skipped. */
    @Transactional
    public void store(RegisteredServer server, List<Event> events) {
        jdbc.batchUpdate("""
                INSERT INTO events (id, occurred_at, server_id, type, player_uuid, player_name, data)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT DO NOTHING
                """, events, 500, (statement, event) -> {
            statement.setObject(1, event.id());
            statement.setObject(2, toTimestamp(event.timestamp()));
            statement.setLong(3, server.id());
            statement.setString(4, event.type());
            statement.setObject(5, event.playerId(), Types.OTHER);
            statement.setString(6, event.playerName());
            statement.setString(7, event.data() == null ? null : event.data().toString());
        });

        List<Event> withPlayer = events.stream()
                .filter(event -> event.playerId() != null && event.playerName() != null)
                .toList();
        jdbc.batchUpdate("""
                INSERT INTO players (uuid, name, first_seen, last_seen) VALUES (?, ?, ?, ?)
                ON CONFLICT (uuid) DO UPDATE
                    SET name = EXCLUDED.name, last_seen = GREATEST(players.last_seen, EXCLUDED.last_seen)
                """, withPlayer, 500, (statement, event) -> {
            OffsetDateTime time = toTimestamp(event.timestamp());
            statement.setObject(1, event.playerId());
            statement.setString(2, event.playerName());
            statement.setObject(3, time);
            statement.setObject(4, time);
        });
    }

    private static OffsetDateTime toTimestamp(long epochMillis) {
        return OffsetDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC);
    }
}
