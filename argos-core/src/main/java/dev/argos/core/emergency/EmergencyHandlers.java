package dev.argos.core.emergency;

import dev.argos.core.connections.RequestHandler;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.EmergencyRequest;
import dev.argos.protocol.rpc.EmergencyResult;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** {@code /argos emergency}: every staff member may ask; switching needs the permission. */
@Configuration(proxyBeanMethods = false)
class EmergencyHandlers {

    @Bean
    RequestHandler emergencyHandler(EmergencyMode emergency, StaffDirectory staff) {
        return RequestHandler.of(Actions.EMERGENCY, EmergencyRequest.class, (connection, request) -> {
            if (request.enable() == null) {
                staff.requireStaff(request.actor());
            } else if (request.enable()) {
                emergency.enable(request.actor(), request.justification());
            } else {
                emergency.disable(request.actor());
            }
            return result(request.enable() == Boolean.TRUE
                    ? emergency.current()
                    : request.enable() == null ? emergency.current() : Optional.empty());
        });
    }

    private static EmergencyResult result(Optional<EmergencyMode.State> state) {
        return state.map(s -> new EmergencyResult(true, s.until().toEpochMilli(), s.enabledByName()))
                .orElse(new EmergencyResult(false, null, null));
    }
}
