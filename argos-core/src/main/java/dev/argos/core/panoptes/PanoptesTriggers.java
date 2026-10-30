package dev.argos.core.panoptes;

import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.support.AfterCommit;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.PanoptesTrigger;
import dev.argos.protocol.rpc.Topics;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Tells the game servers of things in the Core that Panoptes' rules may react to. */
@Service
public class PanoptesTriggers {

    private final ConnectionRegistry connections;

    PanoptesTriggers(ConnectionRegistry connections) {
        this.connections = connections;
    }

    /** Someone reported the player; sent once the report is stored. */
    public void reported(UUID player, String category) {
        PanoptesTrigger trigger = new PanoptesTrigger(player, PanoptesRules.REPORT, category);
        AfterCommit.run(() -> connections.push(connection -> connection.hello().role() == ServerRole.AGENT,
                Topics.PANOPTES_TRIGGER, trigger));
    }
}
