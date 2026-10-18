package dev.argos.protocol.rpc;

import java.util.UUID;

/** @param minutes 1 to 60 */
public record QuickMuteRequest(UUID actor, String target, int minutes, String justification) {
}
