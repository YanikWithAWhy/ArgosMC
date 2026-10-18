package dev.argos.core.players;

import com.google.gson.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** One row per stay in the network, from login at the proxy to disconnect. */
@Repository
public class SessionRepository {

    private final JdbcClient jdbc;
    private final PlayerDirectory players;

    public SessionRepository(JdbcClient jdbc, PlayerDirectory players) {
        this.jdbc = jdbc;
        this.players = players;
    }

    public void start(UUID sessionId, UUID playerId, Instant startedAt, long gatewayId, Long ipHashId,
            String clientVersion, JsonObject clientInfo) {
        OffsetDateTime time = utc(startedAt);
        // A session still open belongs to a proxy that went down without saying goodbye.
        jdbc.sql("UPDATE sessions SET ended_at = ? WHERE player_uuid = ? AND ended_at IS NULL")
                .params(time, playerId)
                .update();
        jdbc.sql("""
                INSERT INTO sessions (id, player_uuid, started_at, gateway_id, ip_hash_id, client_version, client_info)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT DO NOTHING
                """)
                .params(sessionId, playerId, time, gatewayId, ipHashId, clientVersion,
                        clientInfo == null ? null : clientInfo.toString())
                .update();
    }

    /** Closes the open session and adds its length to the player's playtime. */
    public void end(UUID playerId, Instant endedAt) {
        jdbc.sql("UPDATE sessions SET ended_at = ? WHERE player_uuid = ? AND ended_at IS NULL RETURNING started_at")
                .params(utc(endedAt), playerId)
                .query(OffsetDateTime.class)
                .list()
                .forEach(startedAt -> {
                    long seconds = Duration.between(startedAt.toInstant(), endedAt).toSeconds();
                    if (seconds > 0) {
                        players.addPlaytime(playerId, seconds);
                    }
                });
    }

    /** Adds client details that arrive after login, like the brand or settings, to the open session. */
    public void mergeClientInfo(UUID playerId, JsonObject info) {
        String brand = info.has("brand") && info.get("brand").isJsonPrimitive() ? info.get("brand").getAsString() : null;
        jdbc.sql("""
                UPDATE sessions
                SET client_info = COALESCE(client_info, '{}'::jsonb) || ?::jsonb,
                    client_brand = COALESCE(?, client_brand)
                WHERE player_uuid = ? AND ended_at IS NULL
                """)
                .params(info.toString(), brand, playerId)
                .update();
    }

    /** The hashed address of the player's latest session, for IP bans. */
    public Optional<Long> latestIpHashId(UUID playerId) {
        return jdbc.sql("""
                SELECT ip_hash_id FROM sessions
                WHERE player_uuid = ? AND ip_hash_id IS NOT NULL
                ORDER BY started_at DESC LIMIT 1
                """)
                .param(playerId)
                .query(Long.class)
                .optional();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
