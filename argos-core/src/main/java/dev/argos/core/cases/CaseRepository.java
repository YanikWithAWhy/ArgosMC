package dev.argos.core.cases;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Cases bundle everything open against a player. The full workflow comes with the Console. */
@Repository
public class CaseRepository {

    private final JdbcClient jdbc;

    public CaseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Long> openCaseOf(UUID target) {
        return jdbc.sql("SELECT id FROM cases WHERE target_uuid = ? AND status <> 'CLOSED'")
                .param(target)
                .query(Long.class)
                .optional();
    }

    /** The player's open case; creates one if there is none. A player never has two open cases. */
    public long openOrCreate(UUID target) {
        jdbc.sql("INSERT INTO cases (target_uuid) VALUES (?) ON CONFLICT (target_uuid) WHERE status <> 'CLOSED' DO NOTHING")
                .param(target)
                .update();
        return openCaseOf(target).orElseThrow();
    }
}
