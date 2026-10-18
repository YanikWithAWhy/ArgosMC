package dev.argos.core.staff;

import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.StaffRole;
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
     * @param key message key the Agents translate, see their messages file
     * @param teleportTarget player name for a clickable teleport button, or {@code null}
     */
    public void send(StaffRole minRole, String key, List<String> args, String teleportTarget) {
        connections.push(connection -> connection.server().role() == ServerRole.AGENT, Topics.STAFF_ALERT,
                new StaffAlert(minRole, key, args, teleportTarget));
    }
}
