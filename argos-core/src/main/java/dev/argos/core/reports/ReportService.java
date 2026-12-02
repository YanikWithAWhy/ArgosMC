package dev.argos.core.reports;

import dev.argos.core.inbox.Inbox;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.connections.RequestException;
import dev.argos.core.panoptes.PanoptesTriggers;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.risk.RiskQueue;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.ReportCategories;
import dev.argos.protocol.rpc.ReportRequest;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reports from players. Every report lands in the target's open case, so several reports add up. */
@Service
public class ReportService {

    /** The same player cannot report the same target again within this time. */
    static final Duration DUPLICATE_WINDOW = Duration.ofMinutes(5);
    /** Longer than the 50 characters of the anvil, for other plugins that file reports through the API. */
    static final int MAX_COMMENT_LENGTH = 500;

    private final ReportRepository reports;
    private final PlayerDirectory players;
    private final CaseRepository cases;
    private final RiskQueue risk;
    private final PanoptesTriggers triggers;
    private final Inbox inbox;

    ReportService(ReportRepository reports, PlayerDirectory players, CaseRepository cases, RiskQueue risk,
            PanoptesTriggers triggers, Inbox inbox) {
        this.inbox = inbox;
        this.reports = reports;
        this.players = players;
        this.cases = cases;
        this.risk = risk;
        this.triggers = triggers;
    }

    public record Filed(long reportId, long caseId, KnownPlayer target) {
    }

    @Transactional
    public Filed file(ReportRequest request, String reporterName, long serverId) {
        if (request.reporter() == null || reporterName == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "No reporter given");
        }
        if (!ReportCategories.ALL.contains(request.category())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Unknown category " + request.category());
        }
        KnownPlayer target = players.require(request.target());
        if (target.id().equals(request.reporter())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "You cannot report yourself");
        }
        // The reporter may have joined a moment ago, before the join event arrived.
        players.touch(request.reporter(), reporterName, Instant.now());
        if (reports.reportedRecently(request.reporter(), target.id(), DUPLICATE_WINDOW)) {
            throw new RequestException(ErrorCodes.COOLDOWN, "You already reported " + target.name() + " a moment ago");
        }
        long caseId = cases.openOrCreate(target.id());
        String comment = request.comment() == null || request.comment().isBlank() ? null : request.comment().trim();
        if (comment != null && comment.length() > MAX_COMMENT_LENGTH) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "The description is too long");
        }
        long reportId = reports.insert(request.reporter(), target.id(), serverId, request.category(), comment,
                request.evidence(), caseId);
        risk.mark(target.id());
        triggers.reported(target.id(), request.category());
        inbox.aboutCase(caseId, request.reporter(), "report", "New report on case #" + caseId + " (" + target.name()
                + "): " + request.category().replace('_', ' ') + ", by " + reporterName);
        return new Filed(reportId, caseId, target);
    }
}
