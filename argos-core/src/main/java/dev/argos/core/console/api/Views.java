package dev.argos.core.console.api;

import com.fasterxml.jackson.annotation.JsonRawValue;
import dev.argos.core.cases.CaseOrigin;
import dev.argos.core.cases.CaseStatus;
import dev.argos.core.cases.Priority;
import dev.argos.core.cases.Resolution;
import dev.argos.core.console.auth.ConsoleAccounts;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.staff.RoleRules;
import dev.argos.core.staff.RoleSettings;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.ServerRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the Console API sends. Times are ISO-8601 in UTC, ids of players are UUIDs. */
public final class Views {

    private Views() {
    }

    public record PlayerRef(UUID id, String name) {
    }

    public record Page<T>(List<T> items, int total, int page, int pageSize) {
    }

    /** @param permissions the keys of {@link dev.argos.core.staff.Permission}s the user has */
    /** @param rules how the own role's permissions are weighed, e.g. the correction window */
    public record Me(UUID id, String name, String role, int rank, boolean owner, List<String> permissions,
            RoleRules rules, Instant stepUpUntil, Instant sessionExpiresAt) {
    }

    public record RoleRef(long id, String name, int rank, boolean owner) {
    }

    /** A staff role with what it allows; {@code owner} is Manager, which always has every permission. */
    /** @param node the part of its permission node after argos.role.; none for Manager */
    public record RoleView(long id, String name, int rank, boolean owner, List<String> permissions, int members,
            String node, boolean secondApproval, RoleRules rules) {
    }

    public record PermissionView(String key, String group, String description, boolean assignable) {
    }

    /**
     * @param source where roles come from
     * @param gameCheck with roles from nodes, the Console wants each role confirmed in game within 24 hours
     * @param nodePrefix what every role node starts with
     * @param probe the reserved node after the prefix, which no role may use
     */
    public record Roles(List<RoleView> roles, List<PermissionView> permissions, RoleSettings.Source source,
            boolean gameCheck, String nodePrefix, String probe) {
    }

    /** Someone a case can be handed to, with how many open cases they already have. */
    public record Assignee(UUID id, String name, String role, boolean online, int openCases) {
    }

    public record Emergency(Instant since, Instant until, PlayerRef enabledBy, String justification) {
    }

    public record Factor(String key, int points, String detail, boolean urgency) {
    }

    /** @param waitingFor what a waiting case waits for, until {@code waitingUntil} */
    public record CaseRow(long id, PlayerRef player, CaseStatus status, CaseOrigin origin, Priority priority,
            int score, int risk, int urgency, PlayerRef assignee, int reports, int flags, boolean securityBan,
            boolean online, Instant openedAt, Instant decidedAt, Resolution resolution, String waitingFor,
            Instant waitingUntil, boolean awaitingApproval, boolean awaitingWave) {

        /** For staff who may not read anticheat flags. */
        CaseRow withoutFlags() {
            return new CaseRow(id, player, status, origin, priority, score, risk, urgency, assignee, reports, 0,
                    securityBan, online, openedAt, decidedAt, resolution, waitingFor, waitingUntil, awaitingApproval,
                    awaitingWave);
        }
    }

    /** What a verdict would issue; {@code seconds} is {@code null} for a permanent punishment and 0 for a warning. */
    public record PreviewItem(String kind, Long seconds, List<String> reasons, List<Integer> offences) {
    }

    /**
     * A verdict that bans for good and waits for a second person.
     *
     * @param mayApprove whether the viewer may approve or decline it
     * @param mine whether the viewer gave it and may withdraw it
     */
    public record Approval(PlayerRef requestedBy, Instant requestedAt, List<PreviewItem> punishments, boolean ipBan,
            String justification, boolean mayApprove, boolean mine) {
    }

    public record SearchResult(List<CaseRow> cases, List<PlayerRow> players, List<PunishmentRow> punishments) {
    }

    /** @param correctableUntil set while the user may still change the verdict */
    public record CaseDetail(CaseRow summary, String justification, PlayerRef decidedBy,
            Instant correctableUntil, PlayerProfile player, List<Report> reports, List<CheckSummary> flags,
            List<PunishmentRow> punishments, List<CaseEvent> events, List<Note> notes, Approval approval,
            CaseActions actions, WaveVerdict wave, Instant nextBanWave) {
    }

    /**
     * A verdict waiting for the next ban wave, with what it will issue as things stand.
     *
     * @param failure why the last wave could not carry it out, or {@code null}
     * @param mayPunishNow the viewer may carry it out before the wave
     * @param mayDrop the viewer manages ban waves and may drop it
     */
    public record WaveVerdict(PlayerRef decidedBy, Instant decidedAt, List<PreviewItem> punishments, boolean ipBan,
            String justification, String failure, boolean mine, boolean mayPunishNow, boolean mayDrop) {
    }

    /** @param nextAt the next wave; {@code null} while ban waves are off */
    public record BanWaveSettings(boolean enabled, List<String> days, String from, String to, String zone,
            Instant nextAt) {
    }

    public record QueuedVerdict(long caseId, PlayerRef player, PlayerRef decidedBy, Instant decidedAt,
            List<String> reasons, boolean ipBan, String failure) {
    }

    /** @param by who started it early; {@code null} for the schedule */
    public record WaveRun(Instant at, PlayerRef by, String trigger, int issued, int failed) {
    }

    public record BanWaves(BanWaveSettings settings, List<QueuedVerdict> queue, List<WaveRun> recent) {
    }

    /**
     * What the viewer may do with the case right now, by their permissions and their role's rules; the Console
     * shows the buttons by it and keeps no rules of its own.
     *
     * @param take take the case nobody has
     * @param takeOver take over the case someone else has
     * @param giveBack give back the case they have
     * @param assign hand the case to someone else
     * @param hold put the case on hold, or take it off hold
     * @param decide give the verdict
     */
    public record CaseActions(boolean take, boolean takeOver, boolean giveBack, boolean assign, boolean hold,
            boolean decide) {

        static final CaseActions NONE = new CaseActions(false, false, false, false, false, false);
    }

    public record Report(long id, PlayerRef reporter, String category, String comment, String server,
            Instant createdAt, @JsonRawValue String evidence, Long caseId, PlayerRef target) {
    }

    /**
     * One check on the Checks page.
     *
     * @param silent its flags of the last 30 days all came in silent mode
     * @param flags flags of the last 30 days
     * @param players players it flagged in the last 30 days
     * @param justified decided cases of flagged players, by verdict, from the last 180 days
     * @param falseAlarmRate unjustified among justified and unjustified; {@code null} before the first verdict
     * @param minDecided cases a check needs decided before its rate counts
     * @param maxFalseAlarmRate the rate a check must stay at or under
     */
    /**
     * @param justified verdicts that punished for an anticheat reason of the catalogue
     * @param otherReasons verdicts that punished for other reasons only, e.g. insults; they say nothing about the
     *     check and count neither way
     * @param unreviewed players flagged in the last 30 days without a case since, who could be looked at
     */
    public record CheckStats(String source, String check, boolean silent, long flags, int players, Instant lastAt,
            int justified, int unjustified, int unclear, int otherReasons, int unreviewed, Double falseAlarmRate,
            Verdict verdict, int minDecided, double maxFalseAlarmRate) {

        public enum Verdict {
            /** Too few decided cases to tell. */
            COLLECTING,
            /** In silent mode, and few enough false alarms to switch it on. */
            READY,
            /** Counts, and few false alarms. */
            GOOD,
            TOO_MANY_FALSE_ALARMS
        }
    }

    /** @param silent all of these flags came from a check in silent mode */
    /** A player a check flagged lately who has had no case since, for a review case. */
    public record UnreviewedPlayer(PlayerRef player, int flags, Instant firstAt, Instant lastAt, boolean online) {
    }

    public record CheckSummary(String source, String check, int clusters, int flags, double maxViolations,
            Instant lastAt, boolean silent) {
    }

    public record CaseEvent(long id, Instant at, PlayerRef actor, String kind, @JsonRawValue String details) {
    }

    /** @param moment the moment of the player's activity the note marks; {@code null} for a plain note */
    public record Note(long id, PlayerRef author, String body, Long caseId, Instant moment, Instant createdAt) {
    }

    public record PunishmentRow(long id, PlayerRef player, PunishmentType type, List<String> reasons,
            String justification, PlayerRef issuedBy, String issuerRole, PunishmentSource source, Long caseId,
            Instant startsAt, Instant endsAt, Instant revokedAt, PlayerRef revokedBy, String revokeReason,
            boolean active, boolean mayRevoke) {
    }

    public record PlayerRow(UUID id, String name, String platform, Instant lastSeen, boolean online, Long openCaseId,
            boolean banned) {
    }

    public record NameChange(String name, Instant from, Instant to) {
    }

    public record Client(String brand, String version, String locale, Instant seenAt) {
    }

    public record Risk(int risk, int urgency, Priority priority) {
    }

    public record Counts(int reportsAgainst, int reportsFiled, int punishments, int cases) {
    }

    public record PlayerProfile(UUID id, String name, String platform, Instant firstSeen, Instant lastSeen,
            long playtimeSeconds, boolean online, String server, List<NameChange> names, Client client, Risk risk,
            CaseRow openCase, List<PunishmentRow> activePunishments, Counts counts, List<CheckSummary> flags,
            List<Note> notes, String staffRole) {
    }

    /**
     * One thing in a player's timeline.
     *
     * @param kind {@code session}, {@code punishment}, {@code revoked}, {@code report}, {@code reported},
     *     {@code flag}, {@code note}, {@code case}, {@code chat}, {@code command}
     */
    public record TimelineEntry(String kind, Instant at, String title, String detail, Map<String, Object> data) {
    }

    /**
     * A visit to the network. {@code servers} are the game servers in the order the player first joined them;
     * the counts are what happened during it.
     */
    public record SessionSummary(Instant startedAt, Instant endedAt, String via, String brand, String protocol,
            List<String> servers, int chat, int commands, int game, int flags, int reports) {

        /** For staff who may not read anticheat flags. */
        SessionSummary withoutFlags() {
            return new SessionSummary(startedAt, endedAt, via, brand, protocol, servers, chat, commands, game, 0,
                    reports);
        }
    }

    public record Sessions(List<SessionSummary> sessions, Instant next) {
    }

    /**
     * One line of what happened on a server around a moment. {@code kind}: chat, command, join, quit, game, flag,
     * report.
     */
    public record ContextEntry(Instant at, String kind, PlayerRef player, String title, String detail,
            Map<String, Object> data) {
    }

    /** Everything on one server from {@code from} to {@code to}, and who was there at {@code at}. */
    public record Context(String server, Instant at, Instant from, Instant to, List<PlayerRef> present,
            List<ContextEntry> entries, boolean truncated) {
    }

    public record Timeline(List<TimelineEntry> entries, Instant next) {
    }


    /** Only for Admins. {@code hash} is a short prefix, enough to tell addresses apart. */
    public record Address(String hash, String country, String provider, Integer asn, Boolean vpn, Instant firstSeen,
            Instant lastSeen, int sessions, int sharedWith) {
    }

    /**
     * An account that played from the same internet connection as the player.
     *
     * @param strength {@code HIGH}, {@code MEDIUM} or {@code LOW}; from {@code HIGH} on it counts as linked
     * @param firstSeen since when both had played from a shared connection
     * @param lastSeen the last time one of them did
     * @param banned banned right now
     * @param staffRole its staff role, or {@code null}
     * @param openCase its open case, or {@code null}
     */
    public record LinkedAccount(PlayerRef account, String strength, Instant firstSeen, Instant lastSeen, boolean banned,
            String staffRole, Long openCase) {

        static LinkedAccount of(dev.argos.core.players.AltLinks.Link link) {
            String strength = link.strong() ? "HIGH" : link.confidence() >= 0.5 ? "MEDIUM" : "LOW";
            return new LinkedAccount(new PlayerRef(link.account(), link.name()), strength, link.firstSeen(),
                    link.lastSeen(), link.banned(), link.staffRole(), link.openCase());
        }
    }

    /** @param duration ISO-8601 or {@code permanent}; {@code null} for a warning */
    public record Level(dev.argos.core.punishments.CatalogReason.Kind kind, String duration) {
    }

    /** @param levels what the 1st, 2nd, 3rd... offence brings; the last level repeats */
    /** @param icon name of a Lucide icon, e.g. {@code crosshair}; {@code null} for the default */
    /** @param anticheat a justified verdict with this reason confirms the anticheat flags of the case */
    /** @param banWave a justified verdict with this reason waits for the next ban wave while waves are on */
    public record CatalogReason(long id, String code, String name, String icon, List<Level> levels, String description,
            int sortOrder, boolean active, boolean anticheat, boolean banWave) {
    }

    public record Account(ConsoleAccounts.Status status, String statusReason, Instant createdAt, Instant approvedAt,
            Instant lastLoginAt) {
    }

    /**
     * @param request a higher role from nodes that waits for a Manager, or one a Manager declined
     * @param confirmed whether the Console lets them in as far as the confirmation in game goes
     */
    public record StaffRow(UUID id, String name, RoleRef role, Account account, boolean online,
            RoleRequestView request, boolean confirmed) {
    }

    public record RoleRequestView(long roleId, String role, String status, String server, Instant requestedAt) {
    }

    public record Server(String name, ServerRole role, String platform, String platformVersion, String pluginVersion,
            Integer protocolVersion, boolean inGamePunishments, Instant createdAt, Instant lastSeen,
            Instant revokedAt, boolean connected) {
    }

    public record AuditEntry(long id, Instant at, PlayerRef actor, String action, PlayerRef target,
            @JsonRawValue String details) {
    }

    public record AuditPage(List<AuditEntry> entries, Long next) {
    }

    public record SessionView(String id, Instant createdAt, Instant lastSeenAt, Instant expiresAt, String userAgent,
            boolean current) {
    }

    public record AccountView(UUID id, String name, String role, int backupCodesLeft, Instant stepUpUntil,
            List<SessionView> sessions) {
    }

    /** @param flagsLastHour {@code null} for staff who may not read anticheat flags */
    public record Dashboard(int openCases, Map<Priority, Integer> byPriority, int unassigned, int mine,
            int securityBans, int reportsToday, Integer flagsLastHour, int playersOnline, int serversConnected,
            int serversTotal, Emergency emergency, Integer pendingAccess, List<CaseRow> topCases) {
    }
}
