package dev.argos.core.console.auth;

import dev.argos.core.connections.RequestHandler;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ConsoleConfirmRequest;
import dev.argos.protocol.rpc.ConsoleConfirmResult;
import dev.argos.protocol.rpc.ConsoleSetupRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The Console commands in game. */
@Configuration(proxyBeanMethods = false)
class ConsoleHandlers {

    @Bean
    RequestHandler consoleSetupHandler(ConsoleAuth auth) {
        return RequestHandler.of(Actions.CONSOLE_SETUP, ConsoleSetupRequest.class,
                (connection, request) -> auth.setupLink(request.actor()));
    }

    @Bean
    RequestHandler consoleConfirmHandler(ConsoleAuth auth) {
        return RequestHandler.of(Actions.CONSOLE_CONFIRM, ConsoleConfirmRequest.class, (connection, request) ->
                new ConsoleConfirmResult(auth.confirmInGame(request.actor(), request.challenge(), request.number())));
    }
}
