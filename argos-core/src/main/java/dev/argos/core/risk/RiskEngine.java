package dev.argos.core.risk;

import dev.argos.core.flags.FlagRepository;
import dev.argos.core.flags.FlagRepository.FlagCluster;
import dev.argos.core.players.AltLinks;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.risk.RiskInputs.PriorPunishments;
import dev.argos.core.risk.RiskInputs.Reporter;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Scores how likely a player broke the rules (risk, 0 to 100) and how soon staff should look (urgency). Every
 * point comes with the factor that caused it, so staff can follow the score in the Console.
 *
 * <p>Risk: anticheat flags (weighted by severity and confidence, halved every two days, discounted for high ping,
 * at most 40), a new account (+20), reports (8 per reporter, weighted by how trustworthy their earlier reports
 * were, at most 40), earlier punishments (+5 to +20), a link to a banned account (+30), a VPN (+10), and a long
 * clean history (-20). Urgency: a security ban (+50, plus 5 per hour up to another 50), being online with fresh
 * flags (+15), and the age of the case (+6 per day).
 */
@Component
public class RiskEngine {

    static final Duration FLAG_WINDOW = Duration.ofDays(14);
    static final double FLAG_HALF_LIFE_HOURS = 48;
    static final double POINTS_PER_FLAG_CLUSTER = 2;
    static final int FLAG_CAP = 40;
    static final int REPORT_POINTS = 8;
    static final int REPORT_CAP = 40;
    static final int PRIOR_CAP = 20;
    static final Duration NEW_ACCOUNT = Duration.ofHours(5);
    static final Duration CLEAN_HISTORY = Duration.ofHours(100);
    static final Duration FRESH_FLAGS = Duration.ofMinutes(30);
    static final int AGING_POINTS_PER_DAY = 6;

    private final FlagRepository flags;
    private final PlayerDirectory players;
    private final OnlinePlayers online;
    private final RiskInputs inputs;

    private final AltLinks altLinks;

    RiskEngine(FlagRepository flags, PlayerDirectory players, OnlinePlayers online, RiskInputs inputs,
            AltLinks altLinks) {
        this.altLinks = altLinks;
        this.flags = flags;
        this.players = players;
        this.online = online;
        this.inputs = inputs;
    }

    /**
     * @param caseId the player's open case, for its reports and age; {@code null} if there is none
     * @param caseOpenedAt when that case was opened
     */
    public Assessment assess(UUID player, Long caseId, Instant caseOpenedAt, Instant now) {
        List<Factor> factors = new ArrayList<>();
        Optional<KnownPlayer> known = players.find(player);
        long playtime = known.map(KnownPlayer::playtimeSeconds).orElse(0L);

        // Flags judged in an earlier case do not count again.
        Instant flagsSince = now.minus(FLAG_WINDOW);
        Optional<Instant> lastDecision = inputs.lastDecision(player);
        if (lastDecision.isPresent() && lastDecision.get().isAfter(flagsSince)) {
            flagsSince = lastDecision.get();
        }
        List<FlagCluster> clusters = flags.countedSince(player, flagsSince);
        flagFactor(clusters, now).ifPresent(factors::add);

        if (playtime < NEW_ACCOUNT.toSeconds()) {
            factors.add(Factor.risk("new_account", 20, "Played " + hours(playtime) + " in total"));
        }
        if (caseId != null) {
            reportFactor(inputs.reporters(caseId)).ifPresent(factors::add);
        }
        PriorPunishments prior = inputs.priorPunishments(player);
        int priorPoints = Math.min(PRIOR_CAP, 5 * prior.warnings() + 5 * prior.mutes() + 10 * prior.bans());
        if (priorPoints > 0) {
            factors.add(Factor.risk("prior_punishments", priorPoints, prior.bans() + " bans, " + prior.mutes()
                    + " mutes, " + prior.warnings() + " warnings before"));
        }
        List<String> bannedPartners = altLinks.bannedPartners(player);
        if (!bannedPartners.isEmpty()) {
            factors.add(Factor.risk("banned_alt", 30, (bannedPartners.size() == 1
                    ? "Played from the same connection as " + bannedPartners.getFirst() + ", who is banned"
                    : "Played from the same connection as " + bannedPartners.size() + " banned accounts: "
                            + String.join(", ", bannedPartners.stream().limit(5).toList()))));
        }
        if (inputs.latestSessionUsesVpn(player)) {
            factors.add(Factor.risk("vpn", 10, "Connected through a VPN or hosting provider"));
        }
        if (playtime > CLEAN_HISTORY.toSeconds() && prior.total() == 0) {
            factors.add(Factor.risk("clean_history", -20, hours(playtime) + " played without any punishment"));
        }

        inputs.activeSecurityBanSince(player).ifPresent(since -> {
            long hours = Math.max(0, Duration.between(since, now).toHours());
            factors.add(Factor.urgency("security_ban", 50 + (int) Math.min(50, 5 * hours),
                    "Locked by a security ban for " + hours + " h"));
        });
        if (online.isOnline(player) && clusters.stream().anyMatch(c -> c.occurredAt().isAfter(now.minus(FRESH_FLAGS)))) {
            factors.add(Factor.urgency("online_flagged", 15, "Online and flagged in the last 30 minutes"));
        }
        if (caseOpenedAt != null) {
            long hours = Math.max(0, Duration.between(caseOpenedAt, now).toHours());
            int aging = (int) (hours * AGING_POINTS_PER_DAY / 24);
            if (aging > 0) {
                factors.add(Factor.urgency("aging", aging, "Case open for " + days(hours)));
            }
        }

        int risk = Math.clamp(factors.stream().filter(f -> !f.urgency()).mapToInt(Factor::points).sum(), 0, 100);
        int urgency = Math.max(0, factors.stream().filter(Factor::urgency).mapToInt(Factor::points).sum());
        return new Assessment(risk, urgency, List.copyOf(factors));
    }

    private static Optional<Factor> flagFactor(List<FlagCluster> clusters, Instant now) {
        if (clusters.isEmpty()) {
            return Optional.empty();
        }
        double points = 0;
        for (FlagCluster cluster : clusters) {
            double ageHours = Math.max(0, Duration.between(cluster.occurredAt(), now).toMinutes() / 60.0);
            double decay = Math.pow(0.5, ageHours / FLAG_HALF_LIFE_HOURS);
            points += POINTS_PER_FLAG_CLUSTER * cluster.severity() * cluster.confidence() * decay * lagFactor(cluster.ping());
        }
        int rounded = (int) Math.min(FLAG_CAP, Math.round(points));
        if (rounded == 0) {
            return Optional.empty();
        }
        Map<String, Integer> byCheck = clusters.stream().collect(Collectors.groupingBy(
                c -> c.source() + " " + c.check(), Collectors.summingInt(FlagCluster::count)));
        String top = byCheck.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(e -> e.getKey() + " (" + e.getValue() + "x)").orElse("");
        int total = clusters.stream().mapToInt(FlagCluster::count).sum();
        return Optional.of(Factor.risk("flags", rounded, total + " flags in " + byCheck.size()
                + (byCheck.size() == 1 ? " check" : " checks") + ", most from " + top));
    }

    /** Flags from players with a bad connection are often false alarms. */
    static double lagFactor(Integer ping) {
        if (ping == null) {
            return 1;
        }
        if (ping > 300) {
            return 0.5;
        }
        return ping > 150 ? 0.75 : 1;
    }

    private static Optional<Factor> reportFactor(List<Reporter> reporters) {
        if (reporters.isEmpty()) {
            return Optional.empty();
        }
        double points = reporters.stream().mapToDouble(reporter -> REPORT_POINTS * trust(reporter)).sum();
        int rounded = (int) Math.min(REPORT_CAP, Math.round(points));
        long trusted = reporters.stream().filter(r -> trust(r) >= 1).count();
        return Optional.of(Factor.risk("reports", rounded, reporters.size()
                + (reporters.size() == 1 ? " player reported" : " players reported") + ", " + trusted
                + " with a good track record"));
    }

    /**
     * 1 for an ordinary player. Half for someone who barely played. With three or more decided reports, between
     * half and one and a half, by the share of their reports that were justified.
     */
    static double trust(Reporter reporter) {
        double trust = reporter.playtimeSeconds() < Duration.ofHours(1).toSeconds() ? 0.5 : 1;
        int decided = reporter.justified() + reporter.unjustified();
        if (decided >= 3) {
            trust *= 0.5 + (double) reporter.justified() / decided;
        }
        return Math.clamp(trust, 0.25, 1.5);
    }

    private static String hours(long seconds) {
        long hours = seconds / 3600;
        return hours == 0 ? (seconds / 60) + " min" : hours + " h";
    }

    private static String days(long hours) {
        return hours < 48 ? hours + " h" : (hours / 24) + " days";
    }

    /** One reason for points in the score. */
    public record Factor(String key, int points, String detail, boolean urgency) {

        static Factor risk(String key, int points, String detail) {
            return new Factor(key, points, detail, false);
        }

        static Factor urgency(String key, int points, String detail) {
            return new Factor(key, points, detail, true);
        }
    }

    /** @param factors biggest first */
    public record Assessment(int risk, int urgency, List<Factor> factors) {

        public Assessment {
            factors = factors.stream()
                    .sorted(Comparator.comparing((Function<Factor, Integer>) f -> Math.abs(f.points())).reversed())
                    .toList();
        }

        public int score() {
            return risk + urgency;
        }
    }
}
