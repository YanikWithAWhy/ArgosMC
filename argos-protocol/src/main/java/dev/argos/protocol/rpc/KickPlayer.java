package dev.argos.protocol.rpc;

import java.util.UUID;

/** @param punishment the reason shown to the player */
public record KickPlayer(UUID playerId, PunishmentInfo punishment) {
}
