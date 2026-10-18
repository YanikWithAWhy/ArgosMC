package dev.argos.core.staff;

import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionListener;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.protocol.Push;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.StaffSnapshot;
import dev.argos.protocol.rpc.Topics;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the Agents' list of staff members current, which they use to decide who sees alerts. Roles can change
 * outside this process (command line, later the Console), so the list is checked every minute.
 */
@Component
class StaffPublisher implements ConnectionListener {

    private final StaffDirectory staff;
    private final ConnectionRegistry connections;
    private volatile StaffSnapshot lastPublished;

    StaffPublisher(StaffDirectory staff, ConnectionRegistry connections) {
        this.staff = staff;
        this.connections = connections;
    }

    @Override
    public void onConnected(Connection connection) {
        if (connection.server().role() == ServerRole.AGENT) {
            connection.send(new Push(Topics.STAFF_SNAPSHOT, Payloads.toJson(new StaffSnapshot(staff.active()))));
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void publishChanges() {
        StaffSnapshot snapshot = new StaffSnapshot(staff.active());
        if (!snapshot.equals(lastPublished)) {
            connections.push(connection -> connection.server().role() == ServerRole.AGENT, Topics.STAFF_SNAPSHOT,
                    snapshot);
            lastPublished = snapshot;
        }
    }
}
