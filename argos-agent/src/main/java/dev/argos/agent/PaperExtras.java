package dev.argos.agent;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import org.bukkit.entity.Player;

/**
 * Client details only Paper exposes. The Agent is built against the Spigot API, so they are read reflectively and
 * are simply missing on Spigot.
 */
final class PaperExtras {

    private static final Method CLIENT_BRAND = method("getClientBrandName");
    private static final Method VIRTUAL_HOST = method("getVirtualHost");
    private static final Method PROTOCOL_VERSION = method("getProtocolVersion");

    private PaperExtras() {
    }

    static String clientBrand(Player player) {
        return invoke(CLIENT_BRAND, player) instanceof String brand ? brand : null;
    }

    static String virtualHost(Player player) {
        return invoke(VIRTUAL_HOST, player) instanceof InetSocketAddress host ? host.getHostString() : null;
    }

    /** @return -1 when unknown */
    static int protocolVersion(Player player) {
        return invoke(PROTOCOL_VERSION, player) instanceof Integer version ? version : -1;
    }

    private static Method method(String name) {
        try {
            return Player.class.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Object invoke(Method method, Player player) {
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(player);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
