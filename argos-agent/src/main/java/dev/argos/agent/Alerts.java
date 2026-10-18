package dev.argos.agent;

import dev.argos.common.Messages;
import dev.argos.protocol.rpc.StaffAlert;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.entity.Player;

/** Shows staff alerts from the Core to the staff members on this server. */
final class Alerts {

    private final ArgosAgentPlugin plugin;
    private final StaffRoster roster;
    private final Messages messages;

    Alerts(ArgosAgentPlugin plugin, StaffRoster roster, Messages messages) {
        this.plugin = plugin;
        this.roster = roster;
        this.messages = messages;
    }

    /** Main thread only. */
    void show(StaffAlert alert) {
        BaseComponent text = TextComponent.fromLegacy(messages.get(alert.key(), alert.args().toArray()));
        BaseComponent button = alert.teleportTarget() == null ? null : teleportButton(alert.teleportTarget());
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (!roster.hasRole(player.getUniqueId(), alert.minRole())) {
                continue;
            }
            if (button == null) {
                player.spigot().sendMessage(text);
            } else {
                player.spigot().sendMessage(text, button);
            }
        }
    }

    private BaseComponent teleportButton(String target) {
        BaseComponent button = TextComponent.fromLegacy(messages.get("alert.teleport"));
        button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/argos goto " + target));
        button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(messages.get("alert.teleport-hover", target))));
        return button;
    }
}
