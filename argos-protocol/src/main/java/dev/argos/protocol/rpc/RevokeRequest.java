package dev.argos.protocol.rpc;

import java.util.UUID;

public record RevokeRequest(UUID actor, long punishmentId, String reason) {
}
