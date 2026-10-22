package dev.argos.core.punishments;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * A reason from the punishment catalogue. Each repeat offence moves one level down the list, and every level says
 * what follows: a warning first, say, then a mute, then a ban. After the last level, it stays there.
 */
public record CatalogReason(long id, String code, String name, List<Level> levels) {

    public CatalogReason {
        levels = List.copyOf(levels);
        if (levels.isEmpty()) {
            throw new IllegalArgumentException("A reason needs at least one level");
        }
    }

    public enum Kind {
        BAN,
        MUTE,
        WARN
    }

    /** @param duration ISO-8601 like {@code P30D}, or {@code permanent}; {@code null} for a warning */
    public record Level(Kind kind, String duration) {

        /** @return empty for a permanent level; zero for a warning */
        public Optional<Duration> length() {
            if (kind == Kind.WARN) {
                return Optional.of(Duration.ZERO);
            }
            return "permanent".equalsIgnoreCase(duration) ? Optional.empty() : Optional.of(Duration.parse(duration));
        }
    }

    /** The level for the given offence, 0 being the first. */
    public Level level(int offence) {
        return levels.get(Math.min(Math.max(0, offence), levels.size() - 1));
    }
}
