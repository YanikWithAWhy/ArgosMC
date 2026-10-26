package dev.argos.core.staff;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Where roles come from, and whether the Console wants a recent confirmation in game. Stored in
 * {@code core_settings}; without a stored value, roles come from nodes and the confirmation is required.
 */
@Component
public class RoleSettings {

    static final String SOURCE_KEY = "role_source";
    static final String GAME_CHECK_KEY = "console_game_check";

    /** Where staff roles come from. */
    public enum Source {
        /** Managers give out roles in the Console. */
        CONSOLE,
        /** Roles follow permission nodes such as {@code argos.role.moderator} on the proxy. */
        NODES
    }

    private final JdbcClient jdbc;

    RoleSettings(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Source source() {
        return read(SOURCE_KEY).map(value -> value.has("mode") ? value.get("mode").getAsString() : "")
                .map(mode -> mode.toUpperCase(Locale.ROOT))
                .filter(mode -> mode.equals(Source.CONSOLE.name()))
                .map(mode -> Source.CONSOLE)
                .orElse(Source.NODES);
    }

    public boolean nodes() {
        return source() == Source.NODES;
    }

    /** With roles from nodes: the Console only lets in staff whose role was confirmed in game lately. */
    public boolean gameCheck() {
        return read(GAME_CHECK_KEY).map(value -> !value.has("enabled") || value.get("enabled").getAsBoolean())
                .orElse(true);
    }

    void source(Source source, UUID actor) {
        JsonObject value = new JsonObject();
        value.addProperty("mode", source.name());
        write(SOURCE_KEY, value, actor);
    }

    void gameCheck(boolean enabled, UUID actor) {
        JsonObject value = new JsonObject();
        value.addProperty("enabled", enabled);
        write(GAME_CHECK_KEY, value, actor);
    }

    private java.util.Optional<JsonObject> read(String key) {
        return jdbc.sql("SELECT value::text FROM core_settings WHERE key = ?").param(key).query(String.class)
                .optional()
                .map(text -> JsonParser.parseString(text).getAsJsonObject());
    }

    private void write(String key, JsonObject value, UUID actor) {
        jdbc.sql("""
                INSERT INTO core_settings (key, value, updated_by, updated_at) VALUES (?, ?::jsonb, ?, now())
                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by,
                    updated_at = now()
                """)
                .params(key, value.toString(), actor)
                .update();
    }
}
