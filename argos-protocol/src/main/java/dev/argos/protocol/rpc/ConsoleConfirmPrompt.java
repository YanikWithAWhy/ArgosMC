package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * Someone logs into the Console as this player. The Console shows one number; the player confirms by clicking the
 * same number in chat, so a login cannot be approved by accident.
 *
 * @param challenge id the answer refers to
 * @param options the numbers to pick from, the right one among them
 */
public record ConsoleConfirmPrompt(UUID playerId, String challenge, List<Integer> options) {

    public ConsoleConfirmPrompt {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
