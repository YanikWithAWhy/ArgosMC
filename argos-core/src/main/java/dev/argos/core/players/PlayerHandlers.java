package dev.argos.core.players;

import dev.argos.core.cases.CaseRepository;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.connections.RequestException;
import dev.argos.core.connections.RequestHandler;
import dev.argos.core.punishments.PunishmentRepository;
import dev.argos.core.reports.ReportRepository;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ConnectPlayer;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.GotoRequest;
import dev.argos.protocol.rpc.GotoResult;
import dev.argos.protocol.rpc.HistoryRequest;
import dev.argos.protocol.rpc.HistoryResult;
import dev.argos.protocol.rpc.PresenceReport;
import dev.argos.protocol.rpc.PresenceResult;
import dev.argos.protocol.rpc.Topics;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class PlayerHandlers {

    private final PlayerDirectory players;
    private final StaffDirectory staff;

    PlayerHandlers(PlayerDirectory players, StaffDirectory staff) {
        this.players = players;
        this.staff = staff;
    }

    /** A player's record for staff: punishments with their justification, reports, open case. */
    @Bean
    RequestHandler historyHandler(PunishmentRepository punishments, ReportRepository reports, CaseRepository cases) {
        return RequestHandler.of(Actions.HISTORY, HistoryRequest.class, (connection, request) -> {
            staff.require(request.actor(), Permission.CASES_VIEW);
            KnownPlayer target = players.require(request.target());
            return new HistoryResult(target.id(), target.name(), target.firstSeen().toEpochMilli(),
                    target.lastSeen().toEpochMilli(), target.playtimeSeconds(), reports.countAgainst(target.id()),
                    cases.openCaseOf(target.id()).orElse(null), punishments.history(target.id()));
        });
    }

    /**
     * Who is where, from the proxy or a standalone server after it (re)connects. Only they may say so: a game server
     * could otherwise place anyone on itself and speak for them.
     */
    @Bean
    RequestHandler presenceHandler(OnlinePlayers online) {
        return RequestHandler.of(Actions.PRESENCE, PresenceReport.class, (connection, report) -> {
            if (!connection.hello().handlesLogins()) {
                throw new RequestException(ErrorCodes.NO_PERMISSION, "Only the proxy says who is on which server");
            }
            boolean standalone = connection.hello().standalone();
            int known = 0;
            for (PresenceReport.Present present : report.players()) {
                if (present == null || present.id() == null) {
                    continue;
                }
                if (standalone) {
                    online.at(present.id(), connection.server().name());
                } else if (present.server() != null && !present.server().isBlank()) {
                    online.at(present.id(), present.server());
                } else {
                    online.online(present.id());
                }
                known++;
            }
            return new PresenceResult(known);
        });
    }

    /** Sends a staff member to the server the target is on; the Gateway does the move. */
    @Bean
    RequestHandler gotoHandler(OnlinePlayers online, ConnectionRegistry connections) {
        return RequestHandler.of(Actions.GOTO, GotoRequest.class, (connection, request) -> {
            staff.require(request.actor(), Permission.PLAYERS_GOTO);
            KnownPlayer target = players.require(request.target());
            String server = online.serverOf(target.id()).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                    target.name() + " is not online"));
            connections.push(other -> other.server().role() == ServerRole.GATEWAY, Topics.CONNECT_PLAYER,
                    new ConnectPlayer(request.actor(), server));
            return new GotoResult(server);
        });
    }
}
