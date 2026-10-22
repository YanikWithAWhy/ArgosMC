package dev.argos.agent;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.logging.Level;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/**
 * Passes Vulcan's flags on to Argos. Vulcan publishes no API artifact, so its event is looked up by name and read
 * through reflection. If Vulcan changes it, the bridge logs a warning and stays off.
 *
 * <p><b>Untested:</b> written against Vulcan's documented {@code VulcanFlagEvent} (player, check, info) without
 * a Vulcan installation to try it on.
 */
final class VulcanBridge implements Listener {

    static final String PLUGIN_NAME = "Vulcan";
    private static final String EVENT_CLASS = "me.frep.vulcan.api.event.VulcanFlagEvent";

    private final ArgosAgentPlugin plugin;
    private final FlagCollector flags;
    private final Method getPlayer;
    private final Method getCheck;
    private final Method getInfo;
    private volatile boolean warned;

    private VulcanBridge(ArgosAgentPlugin plugin, FlagCollector flags, Class<?> eventClass)
            throws NoSuchMethodException {
        this.plugin = plugin;
        this.flags = flags;
        this.getPlayer = eventClass.getMethod("getPlayer");
        this.getCheck = eventClass.getMethod("getCheck");
        this.getInfo = optionalMethod(eventClass, "getInfo");
    }

    static void register(ArgosAgentPlugin plugin, FlagCollector flags) {
        Plugin vulcan = plugin.getServer().getPluginManager().getPlugin(PLUGIN_NAME);
        if (vulcan == null) {
            return;
        }
        try {
            Class<? extends Event> eventClass = Class.forName(EVENT_CLASS, true, vulcan.getClass().getClassLoader())
                    .asSubclass(Event.class);
            VulcanBridge bridge = new VulcanBridge(plugin, flags, eventClass);
            plugin.getServer().getPluginManager().registerEvent(eventClass, bridge, EventPriority.MONITOR,
                    (listener, event) -> bridge.onFlag(event), plugin, true);
            plugin.getLogger().info("Receiving flags from Vulcan (untested bridge, please report problems)");
        } catch (ReflectiveOperationException | ClassCastException e) {
            plugin.getLogger().warning("Vulcan is installed, but its flag event looks different than expected; "
                    + "Argos does not see its flags (" + e + ")");
        }
    }

    private void onFlag(Event event) {
        try {
            if (!(getPlayer.invoke(event) instanceof Player player)) {
                return;
            }
            Object check = getCheck.invoke(event);
            Object level = invoke(check, "getVl", "getViolations");
            Object experimental = invoke(check, "isExperimental");
            Object info = getInfo == null ? null : getInfo.invoke(event);
            flags.record(player.getUniqueId(), player.getName(), "vulcan", checkName(check),
                    level instanceof Number number ? number.doubleValue() : 0, info == null ? null : info::toString,
                    player.getPing(), Boolean.TRUE.equals(experimental), System.currentTimeMillis());
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warned) {
                warned = true;
                plugin.getLogger().log(Level.WARNING, "Could not read a Vulcan flag; further errors are not logged", e);
            }
        }
    }

    /** {@code Speed (Type A)}, or whatever part of it the check offers. */
    private static String checkName(Object check) throws ReflectiveOperationException {
        Object display = invoke(check, "getDisplayName", "getName");
        String name = display == null ? String.valueOf(check) : display.toString();
        Object type = invoke(check, "getType");
        String typeName = type == null ? "" : type.toString().strip();
        return typeName.isEmpty() ? name : name + " (Type " + typeName.toUpperCase(Locale.ROOT) + ")";
    }

    private static Object invoke(Object target, String... names) throws ReflectiveOperationException {
        for (String name : names) {
            Method method = optionalMethod(target.getClass(), name);
            if (method != null) {
                method.setAccessible(true);
                return method.invoke(target);
            }
        }
        return null;
    }

    private static Method optionalMethod(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
