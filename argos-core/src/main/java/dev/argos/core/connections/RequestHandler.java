package dev.argos.core.connections;

import com.google.gson.JsonObject;
import dev.argos.protocol.rpc.Payloads;
import java.util.function.BiFunction;

/** Answers one kind of {@link dev.argos.protocol.Request}. */
public interface RequestHandler {

    /** One of {@link dev.argos.protocol.rpc.Actions}. */
    String action();

    /**
     * @return the result record, sent back as payload
     * @throws RequestException to answer with an error code
     */
    Object handle(Connection connection, JsonObject payload);

    static <T> RequestHandler of(String action, Class<T> requestType, BiFunction<Connection, T, Object> handler) {
        return new RequestHandler() {
            @Override
            public String action() {
                return action;
            }

            @Override
            public Object handle(Connection connection, JsonObject payload) {
                return handler.apply(connection, Payloads.fromJson(payload, requestType));
            }
        };
    }
}
