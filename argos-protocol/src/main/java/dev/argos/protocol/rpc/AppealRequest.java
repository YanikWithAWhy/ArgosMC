package dev.argos.protocol.rpc;

import java.util.UUID;

/**
 * @param text why the mute should be lifted; blank to ask how the appeal stands
 */
public record AppealRequest(UUID player, String playerName, String text) {
}
