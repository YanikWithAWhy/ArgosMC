package dev.argos.protocol.rpc;

import java.util.UUID;

/** The number the player typed for a {@link ConsoleConfirmPrompt}; 0 when they said it was not them. */
public record ConsoleConfirmRequest(UUID actor, String challenge, int number) {
}
