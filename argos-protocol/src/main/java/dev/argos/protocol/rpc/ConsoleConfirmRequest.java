package dev.argos.protocol.rpc;

import java.util.UUID;

/** The number the player clicked for a {@link ConsoleConfirmPrompt}. */
public record ConsoleConfirmRequest(UUID actor, String challenge, int number) {
}
