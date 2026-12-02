package dev.argos.core.notify;

import java.util.Arrays;
import java.util.Optional;

/** What a webhook can be told about. */
public enum NotificationEvent {

    CRITICAL_CASE("critical_case", "Critical cases", "A case reaches the priority Critical"),
    APPROVAL("approval", "Second approval", "A permanent ban waits for a second person"),
    SECURITY_BAN("security_ban", "Security bans", "Staff lock an account with a security ban"),
    APPEAL("appeal", "New appeals", "A banned or muted player appeals"),
    PANOPTES("panoptes", "Panoptes", "A Panoptes rule tells staff about a player"),
    BAN_WAVE("ban_wave", "Ban waves", "A ban wave carries out the verdicts waiting for it"),
    EMERGENCY("emergency", "Emergency mode", "The emergency mode goes on or off"),
    SERVER("server", "Lost servers", "A server or proxy is disconnected for over two minutes, or is back");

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
