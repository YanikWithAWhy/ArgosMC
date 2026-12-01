package dev.argos.core.console.api;

import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseRepository.StoredCase;
import dev.argos.core.cases.Priority;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.risk.RiskEngine;
import dev.argos.core.risk.RiskEngine.Assessment;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.core.staff.Role;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Puts together a player's file: who they are, their risk right now, open case, punishments, flags, notes. */
@Component
class PlayerProfiles {

    static final Duration FLAG_SUMMARY = Duration.ofDays(14);

    private final PlayerQueries players;
    private final CaseQueries caseQueries;
    private final CaseRepository cases;
    private final PunishmentQueries punishments;
    private final RiskEngine risk;
    private final StaffDirectory staff;
    private final OnlinePlayers online;

    PlayerProfiles(PlayerQueries players, CaseQueries caseQueries, CaseRepository cases, PunishmentQueries punishments,
            RiskEngine risk, StaffDirectory staff, OnlinePlayers online) {
        this.players = players;
        this.caseQueries = caseQueries;
        this.cases = cases;
        this.punishments = punishments;
        this.risk = risk;
        this.staff = staff;
        this.online = online;
    }

    /** What the player's score is made of right now, with their open case if they have one. */
    List<Views.Factor> breakdown(UUID id) {
        players.basics(id).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player has never been on the network"));
        Optional<StoredCase> open = cases.openCaseOf(id).flatMap(cases::find);
        return factors(risk.assess(id, open.map(StoredCase::id).orElse(null),
                open.map(StoredCase::openedAt).orElse(null), Instant.now()));
    }

    static List<Views.Factor> factors(Assessment assessment) {
        return assessment.factors().stream()
                .map(f -> new Views.Factor(f.key(), f.points(), f.detail(), f.urgency()))
                .toList();
    }

    Views.PlayerProfile profile(ConsoleUser viewer, UUID id) {
        PlayerQueries.Basics basics = players.basics(id).orElseThrow(() -> new RequestException(
                ErrorCodes.UNKNOWN_PLAYER, "This player has never been on the network"));
        Optional<StoredCase> open = cases.openCaseOf(id).flatMap(cases::find);
        Assessment assessment = risk.assess(id, open.map(StoredCase::id).orElse(null),
                open.map(StoredCase::openedAt).orElse(null), Instant.now());
        Views.Risk riskView = new Views.Risk(assessment.risk(), assessment.urgency(), Priority.of(assessment.score()));
        return new Views.PlayerProfile(
                basics.id(),
                basics.name(),
                basics.platform(),
                basics.firstSeen(),
                basics.lastSeen(),
                basics.playtimeSeconds(),
                online.isOnline(id),
                online.serverOf(id).orElse(null),
                players.names(id),
                players.client(id),
                riskView,
                Readable.row(viewer, caseQueries.openCaseOf(id).orElse(null)),
                punishments.activeOf(viewer, id),
                players.counts(id),
                Readable.flags(viewer) ? players.flagSummary(id, FLAG_SUMMARY) : List.of(),
                caseQueries.notes(id),
                staff.roleOf(id).map(Role::name).orElse(null));
    }
}
