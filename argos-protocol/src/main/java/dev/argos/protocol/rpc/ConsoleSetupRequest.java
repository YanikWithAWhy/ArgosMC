package dev.argos.protocol.rpc;

import java.util.UUID;

/** A staff member asks for a link to create their Console account. */
public record ConsoleSetupRequest(UUID actor, String actorName) {
}
