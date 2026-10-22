package dev.argos.core.punishments;

import dev.argos.core.emergency.EmergencyMode;
import dev.argos.core.servers.ServerRegistry;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Whether {@code /punish} works in game. Punishments are the verdicts of cases in the Console; in game only
 * while the emergency mode is on, or where the operator allowed it in the proxy's config (or a standalone
 * server's). Immediate measures are not affected.
 */
@Component
public class InGamePolicy {

    private final EmergencyMode emergency;
    private final ServerRegistry servers;

    InGamePolicy(EmergencyMode emergency, ServerRegistry servers) {
        this.emergency = emergency;
        this.servers = servers;
    }

    /** @return how a punishment from a command is recorded, or empty if commands may not punish right now */
    public Optional<PunishmentSource> commandSource() {
        if (emergency.current().isPresent()) {
            return Optional.of(PunishmentSource.EMERGENCY);
        }
        return servers.loginServerAllowsInGamePunishments() ? Optional.of(PunishmentSource.INGAME) : Optional.empty();
    }
}
