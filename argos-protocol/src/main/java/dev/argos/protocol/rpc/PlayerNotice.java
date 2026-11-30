package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * A message for one player, shown in the chat by the Agent of the server they are on.
 *
 * @param key message key the Agents translate, see their messages file
 */
public record PlayerNotice(UUID player, String key, List<String> args) {
}
