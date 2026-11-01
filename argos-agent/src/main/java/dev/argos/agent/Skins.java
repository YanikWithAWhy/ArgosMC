package dev.argos.agent;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import com.github.retrooper.packetevents.protocol.player.User;
import java.lang.reflect.Method;
import java.util.Collection;
import org.bukkit.entity.Player;

/**
 * A player's signed skin texture, so a replay shows them as they looked. The game only draws skins whose signature
 * comes from Mojang, so unsigned ones are of no use.
 */
final class Skins {

    private Skins() {
    }

    /** @return {@code value} and {@code signature}, or {@code null} when the server does not know them */
    static String[] of(Player player, boolean packetsLoaded) {
        if (packetsLoaded) {
            try {
                User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
                if (user != null && user.getProfile() != null && user.getProfile().getTextureProperties() != null) {
                    for (TextureProperty property : user.getProfile().getTextureProperties()) {
                        if ("textures".equals(property.getName()) && property.getSignature() != null) {
                            return new String[] {property.getValue(), property.getSignature()};
                        }
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                // Falls through to Paper's profile.
            }
        }
        return fromPaperProfile(player);
    }

    /** Paper's profile carries the properties; Spigot's does not show them. */
    private static String[] fromPaperProfile(Player player) {
        try {
            Object profile = player.getPlayerProfile();
            Method properties = profile.getClass().getMethod("getProperties");
            if (!(properties.invoke(profile) instanceof Collection<?> all)) {
                return null;
            }
            for (Object property : all) {
                Class<?> type = property.getClass();
                Object name = type.getMethod("getName").invoke(property);
                Object value = type.getMethod("getValue").invoke(property);
                Object signature = type.getMethod("getSignature").invoke(property);
                if ("textures".equals(name) && value instanceof String v && signature instanceof String s) {
                    return new String[] {v, s};
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
        return null;
    }
}
