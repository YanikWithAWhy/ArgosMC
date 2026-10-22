package dev.argos.agent;

import ac.grim.grimac.api.AbstractCheck;
import ac.grim.grimac.api.GrimAPIProvider;
import ac.grim.grimac.api.GrimUser;
import ac.grim.grimac.api.event.events.FlagEvent;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Passes Grim's flags on to Argos. Only loaded when Grim is installed, because it refers to Grim's API classes.
 * Built against GrimAPI 1.6.
 */
final class GrimBridge {

    static final String PLUGIN_NAME = "GrimAC";

    private GrimBridge() {
    }

    static void register(ArgosAgentPlugin plugin, FlagCollector flags) {
        GrimAPIProvider.getAsync().whenComplete((api, error) -> {
            if (error != null || api == null) {
                plugin.getLogger().log(Level.WARNING,
                        "Grim is installed, but its API did not start; Argos does not see its flags", error);
                return;
            }
            FlagEvent.SupplierHandler handler = (GrimUser user, AbstractCheck check, Supplier<String> verbose,
                    boolean cancelled) -> {
                if (!cancelled) {
                    flags.record(user.getUniqueId(), user.getName(), "grim", check.getCheckName(),
                            check.getViolations(), verbose, user.getTransactionPing(), check.isExperimental(),
                            System.currentTimeMillis());
                }
                // Argos only watches. Whether the flag counts stays up to Grim and the plugins that cancel it.
                return cancelled;
            };
            api.getEventBus().get(FlagEvent.class).onFlagSupplier(api.getGrimPlugin(plugin), handler);
            plugin.getLogger().info("Receiving flags from Grim " + api.getGrimVersion());
        });
    }
}
