package dev.argos.core.punishments;

import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionListener;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.players.AltLinks;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.support.AfterCommit;
import dev.argos.protocol.Push;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.KickPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PunishmentDigest;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.PunishmentRevoked;
import dev.argos.protocol.rpc.PunishmentSnapshot;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tells the servers about punishments, so they enforce them on their own: Gateways turn banned players away at
 * login, Agents block the chat of muted ones. Inside a transaction, nothing is sent before it commits. Every few
 * minutes a digest of the list follows, so a server that missed a push catches up by itself.
 */
@Component
public class PunishmentPublisher implements ConnectionListener {

    private final PunishmentRepository punishments;
    private final ConnectionRegistry connections;
    private final StaffAlerts alerts;

    private final AltLinks altLinks;
    private final RiskQueue risk;

    PunishmentPublisher(PunishmentRepository punishments, ConnectionRegistry connections, StaffAlerts alerts,
            AltLinks altLinks, RiskQueue risk) {
        this.altLinks = altLinks;
        this.risk = risk;
        this.punishments = punishments;
        this.connections = connections;
        this.alerts = alerts;
    }

    @Override
    public void onConnected(Connection connection) {
        connection.send(new Push(Topics.PUNISHMENT_SNAPSHOT,
                Payloads.toJson(new PunishmentSnapshot(punishments.enforceable()))));
    }

    /** A fingerprint of the bans and mutes in force; servers whose copy differs fetch the list again. */
    @Scheduled(initialDelay = 5, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    public void sendDigest() {
        connections.push(Topics.PUNISHMENT_DIGEST,
                PunishmentDigest.of(punishments.enforceable(), System.currentTimeMillis()));
    }

    public void issued(String actorName, List<PunishmentInfo> issued) {
        issued.forEach(this::rescoreLinked);
        AfterCommit.run(() -> sendIssued(actorName, issued));
    }

    public void revoked(String actorName, PunishmentInfo punishment) {
        rescoreLinked(punishment);
        AfterCommit.run(() -> sendRevoked(actorName, punishment));
    }

    /** A punishment that was revoked is in force again, e.g. after a verdict was corrected. */
    public void restored(PunishmentInfo punishment) {
        rescoreLinked(punishment);
        AfterCommit.run(() -> connections.push(Topics.PUNISHMENT_ADDED, punishment));
    }

    /** A ban that starts or ends changes the score of the accounts linked with the player. */
    private void rescoreLinked(PunishmentInfo punishment) {
        if (punishment.type() == PunishmentType.BAN || punishment.type() == PunishmentType.IP_BAN) {
            altLinks.strongPartners(punishment.playerId()).forEach(risk::mark);
        }
    }

    private void sendIssued(String actorName, List<PunishmentInfo> issued) {
        for (PunishmentInfo punishment : issued) {
            if (punishment.type() == PunishmentType.KICK) {
                connections.push(connection -> connection.hello().handlesLogins(), Topics.KICK_PLAYER,
                        new KickPlayer(punishment.playerId(), punishment));
            } else {
                // Login servers kick a banned player who is online; Agents notify a muted or warned one.
                connections.push(Topics.PUNISHMENT_ADDED, punishment);
            }
            alerts.send(Permission.ALERTS_PUNISHMENTS, "alert.punished", List.of(actorName, punishment.playerName(),
                    punishment.type().name(), String.join(", ", punishment.reasons()), String.valueOf(punishment.id())),
                    null);
        }
    }

    private void sendRevoked(String actorName, PunishmentInfo punishment) {
        connections.push(Topics.PUNISHMENT_REVOKED, new PunishmentRevoked(punishment.id(), punishment.playerId()));
        alerts.send(Permission.ALERTS_PUNISHMENTS, "alert.revoked", List.of(actorName, punishment.playerName(),
                punishment.type().name(), String.valueOf(punishment.id())), null);
    }
}
