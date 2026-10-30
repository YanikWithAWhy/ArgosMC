package dev.argos.core.panoptes;

import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionListener;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.protocol.Push;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.Topics;
import org.springframework.stereotype.Service;

/** Sends Panoptes' rules and words to the game servers: when they connect, and after every change. */
@Service
public class RulesPublisher implements ConnectionListener {

    private final PanoptesStore store;
    private final ConnectionRegistry connections;

    RulesPublisher(PanoptesStore store, ConnectionRegistry connections) {
        this.store = store;
        this.connections = connections;
    }

    @Override
    public void onConnected(Connection connection) {
        if (connection.hello().role() == ServerRole.AGENT) {
            connection.send(new Push(Topics.PANOPTES_RULES, Payloads.toJson(snapshot())));
        }
    }

    public void publish() {
        connections.push(connection -> connection.hello().role() == ServerRole.AGENT, Topics.PANOPTES_RULES,
                snapshot());
    }

    /** The enabled rules; the words only when a rule looks for them. */
    PanoptesRules snapshot() {
        var rules = store.rules().stream()
                .filter(PanoptesStore.Rule::enabled)
                .map(rule -> new PanoptesRules.Rule(rule.id(), rule.name(), rule.triggers(), rule.testMode(),
                        rule.blocks()))
                .toList();
        boolean words = rules.stream().anyMatch(rule -> uses(rule.blocks(), "words"));
        return new PanoptesRules(rules, words ? store.enabledWords() : java.util.List.of());
    }

    static boolean uses(java.util.List<PanoptesRules.Block> blocks, String type) {
        for (PanoptesRules.Block block : blocks) {
            if (block.action() != null && type.equals(block.action().type())
                    || block.condition() != null && (uses(block.condition(), type) || uses(block.then(), type)
                            || uses(block.otherwise(), type))) {
                return true;
            }
        }
        return false;
    }

    private static boolean uses(PanoptesRules.Condition condition, String type) {
        return type.equals(condition.type()) || condition.of().stream().anyMatch(inner -> uses(inner, type));
    }
}
