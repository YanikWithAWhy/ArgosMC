package dev.argos.core.ingest;

import dev.argos.protocol.Event;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The raw event log. Events stored before are skipped, so resent batches do no harm. */
@Repository
class EventStore {

    private final JdbcTemplate jdbc;

    EventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(long serverId, List<Event> events) {
        jdbc.batchUpdate("""
                INSERT INTO events (id, occurred_at, server_id, type, player_uuid, player_name, data)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT DO NOTHING
                """, events, 500, (statement, event) -> {
            statement.setObject(1, event.id());
            statement.setObject(2, OffsetDateTime.ofInstant(Instant.ofEpochMilli(event.timestamp()), ZoneOffset.UTC));
            statement.setLong(3, serverId);
            statement.setString(4, event.type());
            statement.setObject(5, event.playerId(), Types.OTHER);
            statement.setString(6, event.playerName());
            statement.setString(7, event.data() == null ? null : event.data().toString());
        });
    }
}
