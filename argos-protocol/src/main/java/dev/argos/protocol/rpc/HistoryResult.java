package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * @param punishments newest first
 * @param openCaseId the player's open case, or {@code null}
 */
public record HistoryResult(UUID playerId, String playerName, long firstSeen, long lastSeen, long playtimeSeconds,
        int reportCount, Long openCaseId, List<HistoryEntry> punishments) {

    public HistoryResult {
        punishments = List.copyOf(punishments);
    }
}
