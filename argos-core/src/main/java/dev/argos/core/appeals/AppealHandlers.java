package dev.argos.core.appeals;

import dev.argos.core.connections.RequestException;
import dev.argos.core.connections.RequestHandler;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.AppealCodeRequest;
import dev.argos.protocol.rpc.AppealRequest;
import dev.argos.protocol.rpc.ErrorCodes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** {@code /appeal} in game, and the codes that ban screens show for the appeal page. */
@Configuration(proxyBeanMethods = false)
class AppealHandlers {

    @Bean
    RequestHandler appealHandler(AppealService appeals) {
        return RequestHandler.of(Actions.APPEAL, AppealRequest.class, (connection, request) -> appeals.inGame(request));
    }

    /**
     * Only what checks the logins knows who really is behind an account. A game server could otherwise open the
     * appeal page of anyone.
     */
    @Bean
    RequestHandler appealCodeHandler(AppealService appeals) {
        return RequestHandler.of(Actions.APPEAL_CODE, AppealCodeRequest.class, (connection, request) -> {
            if (!connection.hello().handlesLogins()) {
                throw new RequestException(ErrorCodes.NO_PERMISSION, "Only the proxy gives out codes for appeals");
            }
            return appeals.expect(request);
        });
    }
}
