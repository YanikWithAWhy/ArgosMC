package dev.argos.core.audit;

import com.google.gson.JsonObject;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Who did what to whom. Only ever appended to. */
@Repository
public class AuditLog {

    private final JdbcClient jdbc;

    public AuditLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void record(UUID actor, String action, UUID target, JsonObject details) {
        jdbc.sql("INSERT INTO audit_log (actor_uuid, action, target_uuid, details) VALUES (?, ?, ?, ?::jsonb)")
                .params(actor, action, target, details == null ? null : details.toString())
                .update();
    }
}
