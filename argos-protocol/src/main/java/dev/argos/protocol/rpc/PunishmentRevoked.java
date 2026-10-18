package dev.argos.protocol.rpc;

import java.util.UUID;

public record PunishmentRevoked(long id, UUID playerId) {
}
