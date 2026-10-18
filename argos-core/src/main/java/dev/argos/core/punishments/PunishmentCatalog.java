package dev.argos.core.punishments;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The punishment catalogue. Read on every use, so changes apply at once. */
@Repository
public class PunishmentCatalog {

    private static final String COLUMNS = "id, code, name, kind, levels";

    private final JdbcClient jdbc;

    public PunishmentCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<CatalogReason> find(String code) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM punishment_reasons WHERE lower(code) = lower(?) AND active")
                .param(code)
                .query(this::map)
                .optional();
    }

    public List<CatalogReason> active() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM punishment_reasons WHERE active ORDER BY sort_order, code")
                .query(this::map)
                .list();
    }

    private CatalogReason map(ResultSet rs, int row) throws SQLException {
        List<String> levels = StreamSupport.stream(JsonParser.parseString(rs.getString("levels")).getAsJsonArray()
                .spliterator(), false).map(JsonElement::getAsString).toList();
        return new CatalogReason(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                CatalogReason.Kind.valueOf(rs.getString("kind")), levels);
    }
}
