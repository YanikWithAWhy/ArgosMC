package dev.argos.common;

import com.google.gson.JsonObject;
import java.util.UUID;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

/** Details of Bedrock players, read from Floodgate when it is installed. */
public final class BedrockSupport {

    private static final boolean FLOODGATE_PRESENT = isPresent("org.geysermc.floodgate.api.FloodgateApi");

    private BedrockSupport() {
    }

    public static boolean isBedrock(UUID playerId) {
        return FLOODGATE_PRESENT && Floodgate.isBedrock(playerId);
    }

    /** @return device, input mode, Xbox id and client version, or {@code null} for Java players */
    public static JsonObject describe(UUID playerId) {
        return FLOODGATE_PRESENT ? Floodgate.describe(playerId) : null;
    }

    private static boolean isPresent(String className) {
        try {
            Class.forName(className, false, BedrockSupport.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Only loaded when Floodgate is there, so its classes are never touched otherwise. */
    private static final class Floodgate {

        static boolean isBedrock(UUID playerId) {
            return FloodgateApi.getInstance().isFloodgatePlayer(playerId);
        }

        static JsonObject describe(UUID playerId) {
            FloodgatePlayer player = FloodgateApi.getInstance().getPlayer(playerId);
            if (player == null) {
                return null;
            }
            JsonObject data = new JsonObject();
            data.addProperty("device", String.valueOf(player.getDeviceOs()));
            data.addProperty("input", String.valueOf(player.getInputMode()));
            data.addProperty("xuid", player.getXuid());
            data.addProperty("version", player.getVersion());
            return data;
        }
    }
}
