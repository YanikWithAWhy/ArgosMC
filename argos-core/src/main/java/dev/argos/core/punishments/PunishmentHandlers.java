package dev.argos.core.punishments;

import dev.argos.core.connections.RequestHandler;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.CatalogEntry;
import dev.argos.protocol.rpc.CatalogRequest;
import dev.argos.protocol.rpc.CatalogResult;
import dev.argos.protocol.rpc.KickRequest;
import dev.argos.protocol.rpc.PunishRequest;
import dev.argos.protocol.rpc.PunishResult;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.PunishmentSnapshot;
import dev.argos.protocol.rpc.PunishmentSnapshotRequest;
import dev.argos.protocol.rpc.QuickMuteRequest;
import dev.argos.protocol.rpc.RevokeRequest;
import dev.argos.protocol.rpc.SecurityBanRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Requests from the in-game commands. The servers are told only after the change is committed. */
@Configuration(proxyBeanMethods = false)
class PunishmentHandlers {

    private final PunishmentService service;
    private final PunishmentPublisher publisher;
    private final PlayerDirectory players;

    PunishmentHandlers(PunishmentService service, PunishmentPublisher publisher, PlayerDirectory players) {
        this.service = service;
        this.publisher = publisher;
        this.players = players;
    }

    /** A server whose copy of the bans and mutes did not match the Core's digest fetches them all again. */
    @Bean
    RequestHandler punishmentSnapshotHandler(PunishmentRepository punishments) {
        return RequestHandler.of(Actions.PUNISHMENT_SNAPSHOT, PunishmentSnapshotRequest.class,
                (connection, request) -> new PunishmentSnapshot(punishments.enforceable()));
    }

    @Bean
    RequestHandler punishHandler() {
        return RequestHandler.of(Actions.PUNISH, PunishRequest.class,
                (connection, request) -> issued(request.actor(), service.punish(request)));
    }

    @Bean
    RequestHandler securityBanHandler() {
        return RequestHandler.of(Actions.SECURITY_BAN, SecurityBanRequest.class,
                (connection, request) -> issued(request.actor(), List.of(service.securityBan(request))));
    }

    @Bean
    RequestHandler kickHandler() {
        return RequestHandler.of(Actions.KICK, KickRequest.class,
                (connection, request) -> issued(request.actor(), List.of(service.kick(request))));
    }

    @Bean
    RequestHandler quickMuteHandler() {
        return RequestHandler.of(Actions.QUICK_MUTE, QuickMuteRequest.class,
                (connection, request) -> issued(request.actor(), List.of(service.quickMute(request))));
    }

    /** The catalogue for tab completion and usage hints in game. */
    @Bean
    RequestHandler catalogHandler(PunishmentCatalog catalog, StaffDirectory staff) {
        return RequestHandler.of(Actions.CATALOG, CatalogRequest.class, (connection, request) -> {
            staff.requireStaff(request.actor());
            return new CatalogResult(catalog.active().stream()
                    .map(reason -> new CatalogEntry(reason.code(), reason.name(), reason.levels().getFirst().kind().name()))
                    .toList());
        });
    }

    @Bean
    RequestHandler revokeHandler() {
        return RequestHandler.of(Actions.REVOKE, RevokeRequest.class, (connection, request) -> {
            PunishmentInfo revoked = service.revoke(request);
            publisher.revoked(nameOf(request.actor()), revoked);
            return new PunishResult(List.of(revoked));
        });
    }

    private PunishResult issued(UUID actor, List<PunishmentInfo> punishments) {
        publisher.issued(nameOf(actor), punishments);
        return new PunishResult(punishments);
    }

    private String nameOf(UUID actor) {
        return players.find(actor).map(KnownPlayer::name).orElse("?");
    }
}
