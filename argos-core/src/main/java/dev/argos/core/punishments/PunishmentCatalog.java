package dev.argos.core.punishments;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The punishment catalogue. Read on every use, so changes apply at once. */
@Repository
public class PunishmentCatalog {

    private static final String COLUMNS = "id, code, name, levels";

    private final JdbcClient jdbc;

    public PunishmentCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<CatalogReason> find(String code) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM punishment_reasons WHERE lower(code) = lower(?) AND active")
                .param(code)
                .query(PunishmentCatalog::map)
                .optional();
    }

    public List<CatalogReason> active() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM punishment_reasons WHERE active ORDER BY sort_order, code")
                .query(PunishmentCatalog::map)
                .list();
    }

    private static CatalogReason map(ResultSet rs, int row) throws SQLException {
        return new CatalogReason(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                levels(rs.getString("levels")));
    }

    /** Parses the {@code levels} column: {@code [{"kind": "MUTE", "duration": "PT1H"}, ...]}. */
    public static List<CatalogReason.Level> levels(String json) {
        return JsonParser.parseString(json).getAsJsonArray().asList().stream()
                .map(JsonElement::getAsJsonObject)
                .map(PunishmentCatalog::level)
                .toList();
    }

    private static CatalogReason.Level level(JsonObject level) {
        JsonElement duration = level.get("duration");
        return new CatalogReason.Level(CatalogReason.Kind.valueOf(level.get("kind").getAsString()),
                duration == null || duration.isJsonNull() ? null : duration.getAsString());
    }
}
