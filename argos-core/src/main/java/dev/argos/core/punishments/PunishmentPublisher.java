package dev.argos.core.punishments;

import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionListener;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.protocol.Push;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.StaffRole;
import dev.argos.protocol.rpc.KickPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.PunishmentRevoked;
import dev.argos.protocol.rpc.PunishmentSnapshot;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Tells the servers about punishments, so they enforce them on their own: Gateways turn banned players away at
 * login, Agents block the chat of muted ones.
 */
@Component
class PunishmentPublisher implements ConnectionListener {

    private final PunishmentRepository punishments;
    private final ConnectionRegistry connections;
    private final StaffAlerts alerts;

    PunishmentPublisher(PunishmentRepository punishments, ConnectionRegistry connections, StaffAlerts alerts) {
        this.punishments = punishments;
        this.connections = connections;
        this.alerts = alerts;
    }

    @Override
    public void onConnected(Connection connection) {
        connection.send(new Push(Topics.PUNISHMENT_SNAPSHOT,
                Payloads.toJson(new PunishmentSnapshot(punishments.enforceable()))));
    }

    void issued(String actorName, List<PunishmentInfo> issued) {
        for (PunishmentInfo punishment : issued) {
            if (punishment.type() == PunishmentType.KICK) {
                connections.push(connection -> connection.hello().handlesLogins(), Topics.KICK_PLAYER,
                        new KickPlayer(punishment.playerId(), punishment));
            } else {
                // Login servers kick a banned player who is online; Agents notify a muted or warned one.
                connections.push(Topics.PUNISHMENT_ADDED, punishment);
            }
            alerts.send(StaffRole.SUPPORTER, "alert.punished", List.of(actorName, punishment.playerName(),
                    punishment.type().name(), String.join(", ", punishment.reasons()), String.valueOf(punishment.id())),
                    null);
        }
    }

    void revoked(String actorName, PunishmentInfo punishment) {
        connections.push(Topics.PUNISHMENT_REVOKED, new PunishmentRevoked(punishment.id(), punishment.playerId()));
        alerts.send(StaffRole.SUPPORTER, "alert.revoked", List.of(actorName, punishment.playerName(),
                punishment.type().name(), String.valueOf(punishment.id())), null);
    }
}
