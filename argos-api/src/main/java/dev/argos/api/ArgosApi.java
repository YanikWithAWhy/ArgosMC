package dev.argos.api;

import java.util.UUID;

/**
 * What other plugins on a Spigot or Paper server can do with Argos. The Agent registers it as a Bukkit service
 * once it is enabled:
 *
 * <pre>{@code
 * ArgosApi argos = Bukkit.getServicesManager().load(ArgosApi.class); // null without Argos
 * if (argos != null) {
 *     argos.flag(player.getUniqueId(), "myanticheat", "Reach", violations, "3.4 blocks");
 * }
 * }</pre>
 *
 * Declare {@code softdepend: [Argos]} in your {@code plugin.yml}, so Argos is enabled before your plugin.
 * All methods are thread-safe and return at once.
 */
public interface ArgosApi {

    /**
     * Reports a flag of your own anticheat check. Argos folds the flags of one check per player over a minute and
     * weighs them into the player's risk score; staff see them in the player's timeline.
     *
     * @param playerId a player who is online on this server; flags for others are ignored
     * @param source short name of your plugin, e.g. {@code myanticheat}
     * @param check name of the check, e.g. {@code Reach}
     * @param violations violation level of the check after this flag, on any scale; Argos keeps the highest
     * @param details what triggered the flag, shown to staff; may be {@code null}, shortened to 256 characters
     */
    void flag(UUID playerId, String source, String check, double violations, String details);
}
