package dev.argos.core.connections;

import dev.argos.protocol.ProtocolException;
import dev.argos.protocol.Request;
import dev.argos.protocol.Response;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.Payloads;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class RequestDispatcher {

    private static final Logger log = LoggerFactory.getLogger(RequestDispatcher.class);

    private final Map<String, RequestHandler> handlers;
    private final ActorCheck actors;

    RequestDispatcher(List<RequestHandler> handlers, ActorCheck actors) {
        this.handlers = handlers.stream().collect(Collectors.toMap(RequestHandler::action, Function.identity()));
        this.actors = actors;
    }

    Response dispatch(Connection connection, Request request) {
        RequestHandler handler = handlers.get(request.action());
        if (handler == null) {
            return Response.failure(request.id(), ErrorCodes.INVALID_REQUEST, "Unknown action " + request.action());
        }
        try {
            // Before any handler: a game server speaks only for players who are on it.
            actors.verify(connection, request.action(), request.payload());
            return Response.success(request.id(), Payloads.toJson(handler.handle(connection, request.payload())));
        } catch (RequestException e) {
            return Response.failure(request.id(), e.code(), e.getMessage());
        } catch (ProtocolException e) {
            return Response.failure(request.id(), ErrorCodes.INVALID_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Request {} from '{}' failed", request.action(), connection.server().name(), e);
            return Response.failure(request.id(), ErrorCodes.INTERNAL, "Internal error in the Argos Core");
        }
    }
}
