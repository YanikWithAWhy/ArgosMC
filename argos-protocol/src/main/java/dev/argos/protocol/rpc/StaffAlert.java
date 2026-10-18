package dev.argos.protocol.rpc;

import dev.argos.protocol.StaffRole;
import java.util.List;

/**
 * @param minRole lowest role that sees the alert
 * @param key message key the plugin translates, e.g. {@code alert.report}
 * @param args values for the message's placeholders
 * @param teleportTarget player name for a clickable teleport button, or {@code null}
 */
public record StaffAlert(StaffRole minRole, String key, List<String> args, String teleportTarget) {

    public StaffAlert {
        args = args == null ? List.of() : List.copyOf(args);
    }
}
