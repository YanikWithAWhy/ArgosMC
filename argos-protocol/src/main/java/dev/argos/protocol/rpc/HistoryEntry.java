package dev.argos.protocol.rpc;

import dev.argos.protocol.PunishmentType;
import java.util.List;

/** One punishment in a player's history, including what only staff may see. */
public record HistoryEntry(long id, PunishmentType type, List<String> reasons, String justification,
        String issuedBy, long startsAt, Long endsAt, Long revokedAt, String revokedBy) {

    public HistoryEntry {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }
}
