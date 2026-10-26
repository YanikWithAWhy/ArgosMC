package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * Someone logs into the Console as this player. The Console shows a four-digit number; the player confirms by typing
 * it in game, so a login cannot be approved by accident or by guessing.
 *
 * @param challenge id the answer refers to
 * @param options unused since the number is typed; kept so older Agents still read the prompt
 */
public record ConsoleConfirmPrompt(UUID playerId, String challenge, List<Integer> options) {

    public ConsoleConfirmPrompt {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
