package dev.argos.protocol.rpc;

import java.util.List;

/**
 * @param permission what a staff member needs to see the alert, e.g. {@code alerts.reports}; {@code null} for all
 *     staff
 * @param key message key the plugin translates, e.g. {@code alert.report}
 * @param args values for the message's placeholders
 * @param teleportTarget player name for a clickable teleport button, or {@code null}
 */
public record StaffAlert(String permission, String key, List<String> args, String teleportTarget) {

    public StaffAlert {
        args = args == null ? List.of() : List.copyOf(args);
    }
}
