package dev.argos.core.players;

import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Every player who ever joined the network. */
@Repository
public class PlayerDirectory {

    private static final String COLUMNS = "uuid, name, first_seen, last_seen, playtime_seconds";

    private final JdbcClient jdbc;

    public PlayerDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<KnownPlayer> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM players WHERE uuid = ?").param(id).query(this::map).optional();
    }

    /** Case-insensitive; if several players ever used the name, the one seen last wins. */
    public Optional<KnownPlayer> findByName(String name) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM players WHERE lower(name) = lower(?) ORDER BY last_seen DESC LIMIT 1")
                .param(name)
                .query(this::map)
                .optional();
    }

    /** Resolves a name typed in a command, or fails the request. */
    public KnownPlayer require(String name) {
        if (name == null || name.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "No player given");
        }
        return findByName(name.trim()).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "Nobody called " + name + " has played here yet"));
    }

    public void touch(UUID id, String name, Instant seen) {
        OffsetDateTime time = OffsetDateTime.ofInstant(seen, ZoneOffset.UTC);
        jdbc.sql("""
                INSERT INTO players (uuid, name, first_seen, last_seen) VALUES (?, ?, ?, ?)
                ON CONFLICT (uuid) DO UPDATE
                    SET name = EXCLUDED.name, last_seen = GREATEST(players.last_seen, EXCLUDED.last_seen)
                """)
                .params(id, name, time, time)
                .update();
    }

    /** Notes the name a player joined with, so renamed accounts can still be recognised. */
    public void recordName(UUID id, String name, Instant seen) {
        OffsetDateTime time = OffsetDateTime.ofInstant(seen, ZoneOffset.UTC);
        jdbc.sql("UPDATE name_history SET seen_to = ? WHERE player_uuid = ? AND name <> ? AND seen_to IS NULL")
                .params(time, id, name)
                .update();
        jdbc.sql("""
                INSERT INTO name_history (player_uuid, name, seen_from)
                SELECT ?, ?, ? WHERE NOT EXISTS (
                    SELECT 1 FROM name_history WHERE player_uuid = ? AND name = ? AND seen_to IS NULL)
                ON CONFLICT DO NOTHING
                """)
                .params(id, name, time, id, name)
                .update();
    }

    public void markBedrock(UUID id, String xuid) {
        jdbc.sql("UPDATE players SET platform = 'bedrock', xuid = COALESCE(?, xuid) WHERE uuid = ?")
                .params(xuid, id)
                .update();
    }

    public void addPlaytime(UUID id, long seconds) {
        jdbc.sql("UPDATE players SET playtime_seconds = playtime_seconds + ? WHERE uuid = ?").params(seconds, id).update();
    }

    private KnownPlayer map(ResultSet rs, int row) throws SQLException {
        return new KnownPlayer(
                rs.getObject("uuid", UUID.class),
                rs.getString("name"),
                rs.getObject("first_seen", OffsetDateTime.class).toInstant(),
                rs.getObject("last_seen", OffsetDateTime.class).toInstant(),
                rs.getLong("playtime_seconds"));
    }
}
