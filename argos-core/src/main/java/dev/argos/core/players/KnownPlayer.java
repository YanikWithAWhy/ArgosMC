package dev.argos.core.players;

import java.time.Instant;
import java.util.UUID;

public record KnownPlayer(UUID id, String name, Instant firstSeen, Instant lastSeen, long playtimeSeconds) {
}
