package dev.argos.gateway;

import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import java.util.UUID;

/** Events both proxy platforms send, built the same way on each. */
public final class GatewayEvents {

    private GatewayEvents() {
    }

    public static Event proxyStart(String platform, String version) {
        JsonObject data = new JsonObject();
        data.addProperty("platform", platform);
        data.addProperty("version", version);
        return Events.server(EventTypes.SERVER_START, data);
    }

    public static Event login(UUID playerId, String playerName) {
        return Events.player(EventTypes.PROXY_LOGIN, playerId, playerName, null);
    }

    public static Event disconnect(UUID playerId, String playerName) {
        return Events.player(EventTypes.PROXY_DISCONNECT, playerId, playerName, null);
    }

    /**
     * @param from the server the player left, or {@code null} right after logging in
     */
    public static Event serverSwitch(UUID playerId, String playerName, String from, String to) {
        JsonObject data = new JsonObject();
        if (from != null) {
            data.addProperty("from", from);
        }
        data.addProperty("to", to);
        return Events.player(EventTypes.SERVER_SWITCH, playerId, playerName, data);
    }
}
