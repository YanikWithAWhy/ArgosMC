package dev.argos.core.punishments;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * A reason from the punishment catalogue.
 *
 * @param levels duration per offence as ISO-8601 or {@code permanent}; empty for warnings
 */
public record CatalogReason(long id, String code, String name, Kind kind, List<String> levels) {

    public enum Kind {
        BAN,
        MUTE,
        WARN
    }

    /**
     * Duration for the given offence (0 = first). Repeats the last level once the list runs out.
     *
     * @return empty for a permanent level
     */
    public Optional<Duration> duration(int offence) {
        if (levels.isEmpty()) {
            return Optional.of(Duration.ZERO);
        }
        String level = levels.get(Math.min(offence, levels.size() - 1));
        return "permanent".equalsIgnoreCase(level) ? Optional.empty() : Optional.of(Duration.parse(level));
    }
}
