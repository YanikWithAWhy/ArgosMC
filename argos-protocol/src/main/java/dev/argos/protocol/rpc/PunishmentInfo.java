package dev.argos.protocol.rpc;

import dev.argos.protocol.PunishmentType;
import java.util.List;
import java.util.UUID;

/**
 * What servers need to know about a punishment to enforce it and to tell the player. The staff member's written
 * justification is not part of it; players only see the reasons from the catalogue.
 *
 * @param reasons display names of the catalogue reasons; for kicks and quick mutes, which have no catalogue
 *     reason, the justification the staff member typed
 * @param endsAt epoch milliseconds, {@code null} if permanent or, for security bans, until the case is decided
 * @param ipHash set for IP bans, see {@link dev.argos.protocol.IpHasher#hash}
 */
public record PunishmentInfo(long id, UUID playerId, String playerName, PunishmentType type, List<String> reasons,
        long startsAt, Long endsAt, Long caseId, String ipHash) {

    public PunishmentInfo {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public boolean isActive(long now) {
        return endsAt == null || endsAt > now;
    }
}
