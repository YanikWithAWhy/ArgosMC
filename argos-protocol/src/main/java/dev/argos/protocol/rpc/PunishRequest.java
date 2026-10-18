package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * @param reasons codes from the punishment catalogue, at least one
 * @param ipBan ban the player's last IP address as well; needs Senior-Moderator
 */
public record PunishRequest(UUID actor, String target, List<String> reasons, boolean ipBan, String justification) {
}
