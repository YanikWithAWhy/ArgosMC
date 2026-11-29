package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Staff notes on a player, optionally written in one of their cases. A note with a {@code moment} marks that moment of
 * the player's activity.
 */
@Repository
class Notes {

    static final int MAX_LENGTH = 4000;

    private final JdbcClient jdbc;

    Notes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param moment the moment the note marks, or {@code null} for a plain note */
    Views.Note add(UUID player, UUID author, String authorName, String body, Long caseId, Instant moment) {
        if (body == null || body.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Write something first");
        }
        String text = body.strip();
        if (text.length() > MAX_LENGTH) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Notes are limited to " + MAX_LENGTH + " characters");
        }
        if (moment != null && moment.isAfter(Instant.now().plus(Duration.ofMinutes(1)))) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "A mark can only be on a moment that has happened");
        }
        return jdbc.sql("""
                INSERT INTO notes (player_uuid, author_uuid, body, case_id, moment) VALUES (?, ?, ?, ?, ?)
                RETURNING id, created_at
                """)
                .params(player, author, text, caseId, Sql.utc(moment))
                .query((rs, row) -> new Views.Note(rs.getLong("id"), new Views.PlayerRef(author, authorName), text,
                        caseId, moment, Sql.instant(rs, "created_at")))
                .single();
    }
}
