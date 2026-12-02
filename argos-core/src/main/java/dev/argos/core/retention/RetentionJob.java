package dev.argos.core.retention;

import dev.argos.core.inbox.Inbox;
import dev.argos.core.CoreProperties;
import dev.argos.core.blackbox.BlackboxStore;
import dev.argos.core.players.PlayerNotices;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes data once its retention period is over and keeps monthly partitions ready for the time-based tables,
 * so most old data goes by dropping a whole partition instead of deleting rows.
 */
@Component
class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);
    private static final DateTimeFormatter PARTITION_SUFFIX = DateTimeFormatter.ofPattern("'y'yyyy'm'MM");
    private static final int MONTHS_AHEAD = 2;

    private record PartitionedTable(String name, String timeColumn, Duration retention) {
    }

    private final JdbcClient jdbc;
    private final List<PartitionedTable> tables;
    private final CoreProperties.Retention retention;
    private final BlackboxStore blackbox;

    private final PlayerNotices notices;
    private final Inbox inbox;

    RetentionJob(JdbcClient jdbc, CoreProperties properties, BlackboxStore blackbox, PlayerNotices notices, Inbox inbox) {
        this.inbox = inbox;
        this.notices = notices;
        this.blackbox = blackbox;
        this.jdbc = jdbc;
        this.retention = properties.retention();
        this.tables = List.of(
                new PartitionedTable("events", "occurred_at", retention.events()),
                new PartitionedTable("sessions", "started_at", retention.sessions()),
                new PartitionedTable("flags", "occurred_at", retention.flags()));
    }

    /** First of all startup work, so the month's partitions exist before any data arrives. */
    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    void onStartup() {
        run();
    }

    @Scheduled(cron = "0 30 3 * * *")
    void run() {
        try {
            tables.forEach(this::createUpcomingPartitions);
            tables.forEach(this::purge);
            purgeIpHashes();
            purgeAuditLog();
            notices.purge();
            inbox.purge();
            blackbox.purgeBefore(Instant.now().minus(retention.flags()));
        } catch (DataAccessException e) {
            log.error("Retention job failed", e);
        }
    }

    private void createUpcomingPartitions(PartitionedTable table) {
        YearMonth month = YearMonth.now(ZoneOffset.UTC);
        for (int i = 0; i <= MONTHS_AHEAD; i++) {
            YearMonth partition = month.plusMonths(i);
            String name = table.name() + "_" + partition.format(PARTITION_SUFFIX);
            try {
                jdbc.sql("CREATE TABLE IF NOT EXISTS " + name + " PARTITION OF " + table.name()
                        + " FOR VALUES FROM ('" + partition.atDay(1) + "') TO ('" + partition.plusMonths(1).atDay(1) + "')")
                        .update();
            } catch (DataAccessException e) {
                // The default partition already holds rows of this month (data from before the partitions
                // existed). They stay there and are deleted row by row below.
                log.debug("Partition {} not created: {}", name, e.getMessage());
            }
        }
    }

    private void purge(PartitionedTable table) {
        OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC).minus(table.retention());
        Pattern pattern = Pattern.compile(Pattern.quote(table.name()) + "_y(\\d{4})m(\\d{2})");
        List<String> partitions = jdbc.sql("""
                SELECT child.relname FROM pg_inherits
                JOIN pg_class parent ON parent.oid = pg_inherits.inhparent
                JOIN pg_class child ON child.oid = pg_inherits.inhrelid
                WHERE parent.relname = ?
                """)
                .param(table.name())
                .query(String.class)
                .list();
        for (String partition : partitions) {
            Matcher matcher = pattern.matcher(partition);
            if (!matcher.matches()) {
                continue;
            }
            LocalDate end = YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)))
                    .plusMonths(1).atDay(1);
            if (!end.atStartOfDay().atOffset(ZoneOffset.UTC).isAfter(cutoff)) {
                jdbc.sql("DROP TABLE " + partition).update();
                log.info("Dropped expired partition {}", partition);
            }
        }
        int deleted = jdbc.sql("DELETE FROM " + table.name() + "_default WHERE " + table.timeColumn() + " < ?")
                .param(cutoff)
                .update();
        if (deleted > 0) {
            log.info("Deleted {} expired rows from {}", deleted, table.name());
        }
    }

    /** Hashed addresses go once nothing refers to them any more; IP bans keep theirs. */
    private void purgeIpHashes() {
        jdbc.sql("""
                DELETE FROM ip_hashes h
                WHERE h.last_seen < ?
                  AND NOT EXISTS (SELECT 1 FROM punishments p WHERE p.ip_hash_id = h.id)
                  AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.ip_hash_id = h.id)
                """)
                .param(OffsetDateTime.now(ZoneOffset.UTC).minus(retention.ipHashes()))
                .update();
        // Links between accounts last as long as hashed addresses; links of a deleted address go with it.
        jdbc.sql("DELETE FROM alt_links WHERE last_seen < ?")
                .param(OffsetDateTime.now(ZoneOffset.UTC).minus(retention.ipHashes()))
                .update();
    }

    private void purgeAuditLog() {
        jdbc.sql("DELETE FROM audit_log WHERE occurred_at < ?")
                .param(OffsetDateTime.now(ZoneOffset.UTC).minus(retention.auditLog()))
                .update();
    }
}
