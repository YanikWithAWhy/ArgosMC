package dev.argos.core.servers;

import dev.argos.protocol.ServerRole;

/** An Agent or Gateway known to the Core. */
public record RegisteredServer(long id, String name, ServerRole role) {
}
