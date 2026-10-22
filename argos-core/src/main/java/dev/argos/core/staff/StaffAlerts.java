package dev.argos.core.staff;

import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.support.AfterCommit;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.StaffAlert;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import org.springframework.stereotype.Component;

/** Sends messages to staff members who are online, wherever they are in the network. */
@Component
public class StaffAlerts {

    private final ConnectionRegistry connections;

    StaffAlerts(ConnectionRegistry connections) {
        this.connections = connections;
    }

    /**
     * Sent once the current transaction commits, so staff never hear about something that did not happen.
     *
     * @param permission what staff need to see it; {@code null} for all staff
     * @param key message key the Agents translate, see their messages file
     * @param teleportTarget player name for a clickable teleport button, or {@code null}
     */
    public void send(Permission permission, String key, List<String> args, String teleportTarget) {
        StaffAlert alert = new StaffAlert(permission == null ? null : permission.key(), key, args, teleportTarget);
        AfterCommit.run(() -> connections.push(connection -> connection.server().role() == ServerRole.AGENT,
                Topics.STAFF_ALERT, alert));
    }
}
