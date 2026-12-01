package dev.argos.core.blackbox;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.support.Sql;
import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import java.io.IOException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Blackbox recordings: the last minute of a player before a flag or a report, as the Agent kept it in memory. The
 * case shows the hits from {@code data}; the replay for watching in game is kept packed, as the Agent sent it, once
 * it unpacks within {@link ReplayPack}'s limits, so a broken or oversized one never reaches another server.
 * Recordings that are too large, or not what an Agent sends, are dropped.
 */
@Repository
public class BlackboxStore {

    static final int MAX_BYTES = 512 * 1024;
    static final int MAX_SAMPLES = 1_500;
    private static final Logger log = LoggerFactory.getLogger(BlackboxStore.class);

    /** @param replay whether it can be watched in game */
    public record Summary(long id, Instant at, String server, String trigger, String detail, int hits, boolean replay) {
    }

    public record Recording(long id, UUID player, String playerName, Instant at, String server, String trigger,
            String detail, String data) {
    }

    /** @param packed a {@link ReplayPack} */
    public record Replay(long id, UUID player, String playerName, Instant at, String server, String trigger,
            String detail, byte[] packed) {
    }

    private final JdbcClient jdbc;

    BlackboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void store(UUID player, long serverId, Instant at, JsonObject data) {
        String trigger = text(data, "trigger");
        // Started by a flag, a report, or a Panoptes rule that asked for one.
        if (!"flag".equals(trigger) && !"report".equals(trigger) && !"panoptes".equals(trigger)) {
            return;
        }
        byte[] replay = null;
        JsonElement packed = data.remove("replay");
        if (packed != null) {
            replay = checked(packed);
            if (replay == null) {
                return;
            }
        } else {
            // Agents before in-game replays sent the samples for the Console to draw.
            JsonElement samples = data.get("samples");
            if (samples == null || !samples.isJsonArray() || samples.getAsJsonArray().size() > MAX_SAMPLES) {
                return;
            }
        }
        String json = data.toString();
        if (json.length() > MAX_BYTES) {
            log.debug("Dropped a blackbox recording of {} bytes", json.length());
            return;
        }
        String detail = text(data, "detail");
        jdbc.sql("""
                INSERT INTO blackbox_recordings (player_uuid, server_id, recorded_at, trigger, detail, data, replay)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                """)
                .params(player, serverId, OffsetDateTime.ofInstant(at, ZoneOffset.UTC), trigger,
                        detail == null ? null : detail.length() > 100 ? detail.substring(0, 100) : detail, json,
                        new SqlParameterValue(Types.BINARY, replay))
                .update();
    }

    /** The packed replay if it is base64 of a recording that unpacks within the limits, else {@code null}. */
    private static byte[] checked(JsonElement packed) {
        try {
            if (!packed.isJsonPrimitive() || packed.getAsString().length() > ReplayPack.MAX_PACKED_BYTES / 3 * 4 + 4) {
                return null;
            }
            byte[] bytes = Base64.getDecoder().decode(packed.getAsString());
            ReplayPack.Contents contents = ReplayPack.unpack(bytes);
            TerrainCodec.decode(contents.terrain());
            return bytes;
        } catch (IOException | IllegalArgumentException e) {
            log.debug("Dropped a blackbox replay: {}", e.getMessage());
            return null;
        }
    }

    /** The player's recordings in this time, newest first. */
    public List<Summary> of(UUID player, Instant from, Instant to) {
        return jdbc.sql("""
                SELECT b.id, b.recorded_at, s.name AS server, b.trigger, b.detail,
                       COALESCE(jsonb_array_length(b.data -> 'hits'), 0) AS hits, b.replay IS NOT NULL AS replay
                FROM blackbox_recordings b JOIN servers s ON s.id = b.server_id
                WHERE b.player_uuid = ? AND b.recorded_at >= ? AND b.recorded_at <= ?
                ORDER BY b.recorded_at DESC LIMIT 50
                """)
                .params(player, OffsetDateTime.ofInstant(from, ZoneOffset.UTC), OffsetDateTime.ofInstant(to, ZoneOffset.UTC))
                .query((rs, row) -> new Summary(rs.getLong("id"), Sql.instant(rs, "recorded_at"), rs.getString("server"),
                        rs.getString("trigger"), rs.getString("detail"), rs.getInt("hits"), rs.getBoolean("replay")))
                .list();
    }

    public Optional<Recording> find(long id) {
        return jdbc.sql("""
                SELECT b.id, b.player_uuid, p.name, b.recorded_at, s.name AS server, b.trigger, b.detail, b.data::text
                FROM blackbox_recordings b JOIN servers s ON s.id = b.server_id JOIN players p ON p.uuid = b.player_uuid
                WHERE b.id = ?
                """)
                .param(id)
                .query((rs, row) -> new Recording(rs.getLong("id"), rs.getObject("player_uuid", UUID.class),
                        rs.getString("name"), Sql.instant(rs, "recorded_at"), rs.getString("server"),
                        rs.getString("trigger"), rs.getString("detail"), rs.getString("data")))
                .optional();
    }

    /** Empty when there is no such recording or it has no replay. */
    public Optional<Replay> replay(long id) {
        return jdbc.sql("""
                SELECT b.id, b.player_uuid, p.name, b.recorded_at, s.name AS server, b.trigger, b.detail, b.replay
                FROM blackbox_recordings b JOIN servers s ON s.id = b.server_id JOIN players p ON p.uuid = b.player_uuid
                WHERE b.id = ? AND b.replay IS NOT NULL
                """)
                .param(id)
                .query((rs, row) -> new Replay(rs.getLong("id"), rs.getObject("player_uuid", UUID.class),
                        rs.getString("name"), Sql.instant(rs, "recorded_at"), rs.getString("server"),
                        rs.getString("trigger"), rs.getString("detail"), rs.getBytes("replay")))
                .optional();
    }

    /** Recordings go with the flags they belong to. */
    public int purgeBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM blackbox_recordings WHERE recorded_at < ?")
                .param(OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC))
                .update();
    }

    private static String text(JsonObject data, String key) {
        JsonElement value = data == null ? null : data.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }
}
