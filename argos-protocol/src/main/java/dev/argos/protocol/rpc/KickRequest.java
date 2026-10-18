package dev.argos.protocol.rpc;

import java.util.UUID;

public record KickRequest(UUID actor, String target, String justification) {
}
