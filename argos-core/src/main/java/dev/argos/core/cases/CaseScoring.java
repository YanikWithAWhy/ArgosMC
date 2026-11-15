package dev.argos.core.cases;

import com.google.gson.Gson;
import dev.argos.core.CoreProperties;
import dev.argos.core.cases.CaseRepository.OpenCase;
import dev.argos.core.cases.CaseRepository.StoredCase;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.risk.RiskEngine;
import dev.argos.core.risk.RiskEngine.Assessment;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the scores of open cases current: right after something happens to a player, and every few minutes for
 * all open cases, since urgency grows with time. Opens a case by itself when anticheat flags push a player's risk
 * over the threshold.
 */
@Component
public class CaseScoring {

    private static final Logger log = LoggerFactory.getLogger(CaseScoring.class);
    private static final Gson GSON = new Gson();

    private final CaseRepository cases;
    private final RiskEngine engine;
    private final RiskQueue queue;
    private final PlayerDirectory players;
    private final StaffAlerts alerts;
    private final Notifications notifications;
    private final int autoOpenRisk;

    CaseScoring(CaseRepository cases, RiskEngine engine, RiskQueue queue, PlayerDirectory players,
            StaffAlerts alerts, Notifications notifications, CoreProperties properties) {
        this.cases = cases;
        this.engine = engine;
        this.queue = queue;
        this.players = players;
        this.alerts = alerts;
        this.notifications = notifications;
        this.autoOpenRisk = properties.cases().autoOpenRisk();
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 5_000)
    void scorePending() {
        for (UUID player : queue.drain()) {
            try {
                evaluate(player);
            } catch (DataAccessException e) {
                log.warn("Could not score player {}: {}", player, e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 30_000)
    void scoreOpenCases() {
        for (OpenCase open : cases.openCases()) {
            try {
                rescore(open.id(), open.target(), open.openedAt());
            } catch (DataAccessException e) {
                log.warn("Could not score case #{}: {}", open.id(), e.getMessage());
            }
        }
    }

    /** Scores the player's open case, or checks whether their flags call for one. */
    public void evaluate(UUID player) {
        Optional<Long> open = cases.openCaseOf(player);
        if (open.isPresent()) {
            cases.find(open.get()).ifPresent(stored -> rescore(stored.id(), stored.target(), stored.openedAt()));
            return;
        }
        Assessment assessment = engine.assess(player, null, null, Instant.now());
        boolean flagged = assessment.factors().stream().anyMatch(factor -> factor.key().equals("flags"));
        if (!flagged || assessment.risk() < autoOpenRisk) {
            return;
        }
        CaseRepository.Opening opening = cases.open(player, CaseOrigin.FLAGS, null);
        long caseId = opening.id();
        StoredCase stored = cases.find(caseId).orElseThrow();
        if (opening.created()) {
            String name = players.find(player).map(KnownPlayer::name).orElse("?");
            alerts.send(Permission.ALERTS_FLAGS, "alert.flagged", List.of(name, String.valueOf(caseId),
                    String.valueOf(assessment.risk())), name);
        }
        rescore(caseId, player, stored.openedAt());
    }

    public Assessment rescore(long caseId, UUID player, Instant openedAt) {
        Assessment assessment = engine.assess(player, caseId, openedAt, Instant.now());
        cases.score(caseId, assessment.risk(), assessment.urgency(), GSON.toJson(assessment.factors()));
        int score = assessment.risk() + assessment.urgency();
        if (Priority.of(score) == Priority.P1 && cases.markCritical(caseId)) {
            notifications.criticalCase(caseId, players.find(player).map(KnownPlayer::name).orElse("?"), score);
        }
        return assessment;
    }
}
