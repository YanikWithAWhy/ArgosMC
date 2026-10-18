package dev.argos.core.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RetentionJobTest extends CoreIntegrationTest {

    @Autowired
    RetentionJob job;

    @Test
    void deletesExpiredEventsAndKeepsRecentOnes() {
        long serverId = jdbc.sql("SELECT id FROM servers WHERE name = 'test-lobby'").query(Long.class).single();
        UUID old = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        insertEvent(old, serverId, OffsetDateTime.now(ZoneOffset.UTC).minusDays(60));
        insertEvent(recent, serverId, OffsetDateTime.now(ZoneOffset.UTC).minusDays(1));

        job.run();

        assertEquals(0, countEvent(old));
        assertEquals(1, countEvent(recent));
    }

    @Test
    void preparesPartitionsForTheComingMonths() {
        job.run();

        String nextMonth = YearMonth.now(ZoneOffset.UTC).plusMonths(1).format(DateTimeFormatter.ofPattern("'y'yyyy'm'MM"));
        assertTrue(jdbc.sql("SELECT EXISTS (SELECT 1 FROM pg_class WHERE relname = ?)")
                .param("events_" + nextMonth).query(Boolean.class).single());
    }

    private void insertEvent(UUID id, long serverId, OffsetDateTime time) {
        jdbc.sql("INSERT INTO events (id, occurred_at, server_id, type) VALUES (?, ?, ?, 'test')")
                .params(id, time, serverId)
                .update();
    }

    private int countEvent(UUID id) {
        return jdbc.sql("SELECT count(*) FROM events WHERE id = ?").param(id).query(Integer.class).single();
    }
}
