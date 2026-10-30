package dev.argos.core.appeals;

import dev.argos.core.connections.RequestHandler;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.AppealRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** {@code /appeal} in game. */
@Configuration(proxyBeanMethods = false)
class AppealHandlers {

    @Bean
    RequestHandler appealHandler(AppealService appeals) {
        return RequestHandler.of(Actions.APPEAL, AppealRequest.class, (connection, request) -> appeals.inGame(request));
    }
}
