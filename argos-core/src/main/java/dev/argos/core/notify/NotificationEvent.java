package dev.argos.core.notify;

import java.util.Arrays;
import java.util.Optional;

/** What a webhook can be told about. */
public enum NotificationEvent {

    CRITICAL_CASE("critical_case", "Critical cases", "A case reaches the priority Critical"),
    APPEAL("appeal", "New appeals", "A banned or muted player appeals"),
    PANOPTES("panoptes", "Panoptes", "A Panoptes rule tells staff about a player"),
    BAN_WAVE("ban_wave", "Ban waves", "A ban wave carries out the verdicts waiting for it");

    private final String key;
    private final String label;
    private final String description;

    NotificationEvent(String key, String label, String description) {
        this.key = key;
        this.label = label;
        this.description = description;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public static Optional<NotificationEvent> byKey(String key) {
        return Arrays.stream(values()).filter(event -> event.key.equals(key)).findFirst();
    }
}
