package dev.argos.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseScoring;
import dev.argos.core.cases.CaseService;
import dev.argos.core.cases.Resolution;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.flags.FlagIngest;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.players.SessionRepository;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.reports.ReportService;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.ReportRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Example data for trying the Console without a Minecraft server: staff with Console accounts, players with
 * sessions, flags, reports, punishments and cases. Only in {@code ./gradlew :argos-core:bootTestRun} (profile
 * {@code dev}), whose database is empty after every restart. The login data is in {@code application-dev.yml}.
 */
@Component
@Profile("dev")
class DevSeed {

    private static final Logger log = LoggerFactory.getLogger(DevSeed.class);

    private final JdbcClient jdbc;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final RoleRepository roles;
    private final SessionRepository sessions;
    private final FlagIngest flags;
    private final ReportService reports;
    private final PunishmentService punishments;
    private final CaseRepository cases;
    private final CaseService caseService;
    private final CaseScoring scoring;
    private final OnlinePlayers online;
    private final TestAccounts accounts;
    private final String password;
    private final String totpSecret;

    DevSeed(JdbcClient jdbc, PlayerDirectory players, StaffDirectory staff, RoleRepository roles,
            SessionRepository sessions, FlagIngest flags,
            ReportService reports, PunishmentService punishments, CaseRepository cases, CaseService caseService,
            CaseScoring scoring, OnlinePlayers online, TestAccounts accounts,
            @Value("${argos.dev.password}") String password, @Value("${argos.dev.totp-secret}") String totpSecret) {
        this.jdbc = jdbc;
        this.players = players;
        this.staff = staff;
        this.roles = roles;
        this.sessions = sessions;
        this.flags = flags;
        this.reports = reports;
        this.punishments = punishments;
        this.cases = cases;
        this.caseService = caseService;
        this.scoring = scoring;
        this.online = online;
        this.accounts = accounts;
        this.password = password;
        this.totpSecret = totpSecret;
    }

    @EventListener(ApplicationReadyEvent.class)
    void seed() {
        if (jdbc.sql("SELECT count(*) FROM players").query(Integer.class).single() > 0) {
            return;
        }
        Instant now = Instant.now();
        long gateway = jdbc.sql("SELECT id FROM servers WHERE name = 'proxy'").query(Long.class).single();
        long lobby = jdbc.sql("SELECT id FROM servers WHERE name = 'lobby'").query(Long.class).single();

        UUID admin = player("DevAdmin", Duration.ofDays(120), 400);
        UUID moderator = player("Mod_Mara", Duration.ofDays(60), 150);
        UUID supporter = player("Support_Sam", Duration.ofDays(20), 60);
        UUID senior = player("SrMod_Sky", Duration.ofDays(90), 260);
        staff.assign(admin, roles.findByName("Manager").orElseThrow());
        staff.assign(senior, roles.findByName("Senior Moderator").orElseThrow());
        staff.assign(moderator, roles.findByName("Moderator").orElseThrow());
        staff.assign(supporter, roles.findByName("Supporter").orElseThrow());
        for (UUID member : List.of(admin, senior, moderator, supporter)) {
            accounts.createActive(member, password, totpSecret);
        }
        online.online(moderator);

        UUID blaze = player("BlazeRunner_07", Duration.ofHours(3), 2);
        UUID creeper = player("CreeperQueen", Duration.ofDays(40), 80);
        UUID notch = player("NotchFan2011", Duration.ofDays(2), 9);
        UUID pixel = player("PixelPirate", Duration.ofDays(200), 310);
        UUID ender = player("xX_Ender_Xx", Duration.ofHours(1), 1);
        UUID lava = player("LavaLarry", Duration.ofDays(15), 30);
        UUID moss = player("MossyMiner", Duration.ofDays(90), 140);
        UUID quartz = player("QuartzQuinn", Duration.ofDays(8), 25);
        for (UUID id : List.of(blaze, creeper, notch, pixel, ender, lava, moss, quartz)) {
            sessions.start(UUID.randomUUID(), id, now.minus(Duration.ofMinutes(40)), gateway, null, "775", null);
            sessions.mergeClientInfo(id, clientInfo(id));
        }
        online.at(blaze, "survival");
        online.at(ender, "lobby");
        online.at(notch, "survival");

        // A fresh account flagging a lot: Argos opens the case by itself.
        flag(blaze, lobby, "grim", "Killaura", 140, 48, 38, now.minus(Duration.ofMinutes(12)));
        flag(blaze, lobby, "grim", "Reach", 60, 12.5, 41, now.minus(Duration.ofMinutes(9)));
        flag(blaze, lobby, "grim", "Timer", 22, 6, 40, now.minus(Duration.ofMinutes(5)));
        report(creeper, "CreeperQueen", "BlazeRunner_07", "hacking", "flies around and hits from far away", lobby);
        report(moss, "MossyMiner", "BlazeRunner_07", "hacking", null, lobby);

        // Reports about chat, from players with a good record.
        report(pixel, "PixelPirate", "NotchFan2011", "chat", "spams a discord link every minute", lobby);
        report(moss, "MossyMiner", "NotchFan2011", "chat", "advertising", lobby);
        report(quartz, "QuartzQuinn", "NotchFan2011", "chat", null, lobby);

        // A security ban on a suspicious new account.
        flag(ender, lobby, "vulcan", "Speed (Type A)", 18, 9, 220, now.minus(Duration.ofMinutes(30)));
        punishments.securityBan(admin, ender, "Account was offered for sale on a forum an hour ago", PunishmentSource.CONSOLE);

        // An old report that waited for days.
        long old = cases.openOrCreate(lava);
        report(quartz, "QuartzQuinn", "LavaLarry", "bug_abuse", "duplicates items with the hopper trick", lobby);
        jdbc.sql("UPDATE cases SET opened_at = now() - interval '6 days' WHERE id = ?").param(old).update();
        jdbc.sql("UPDATE reports SET created_at = now() - interval '6 days' WHERE case_id = ?").param(old).update();

        // A decided case in the history of a long-time player.
        long decided = cases.openOrCreate(pixel);
        report(creeper, "CreeperQueen", "PixelPirate", "chat", "insulted me", lobby);
        caseService.assign(decided, moderator, moderator);
        caseService.decide(decided, moderator, Resolution.JUSTIFIED, List.of("insult"), false,
                "Insulted CreeperQueen in global chat, see chat log");

        // One case taken and waiting for evidence, to show how that looks.
        long chat = cases.openCaseOf(notch).orElseThrow();
        caseService.assign(chat, moderator, moderator);
        caseService.putOnHold(chat, moderator, "Chat log from PixelPirate", now.plus(Duration.ofDays(1)));

        for (UUID id : List.of(blaze, creeper, notch, pixel, ender, lava, moss, quartz)) {
            scoring.evaluate(id);
        }
        log.warn("Seeded example data for the Console. Log in as DevAdmin, Mod_Mara or Support_Sam with the password "
                + "and TOTP secret from application-dev.yml. Development only.");
    }

    private UUID player(String name, Duration age, long playedHours) {
        UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        players.touch(id, name, now.minus(age));
        players.touch(id, name, now);
        players.recordName(id, name, now.minus(age));
        players.addPlaytime(id, Duration.ofHours(playedHours).toSeconds());
        return id;
    }

    private void flag(UUID player, long server, String source, String check, int count, double violations, int ping,
            Instant at) {
        JsonObject data = new JsonObject();
        data.addProperty("source", source);
        data.addProperty("check", check);
        data.addProperty("count", count);
        data.addProperty("violations", violations);
        data.addProperty("ping", ping);
        data.addProperty("verbose", check.equals("Reach") ? "distance=3.62 type=PLAYER" : "pattern " + (count % 7));
        flags.record(UUID.randomUUID(), at, player, server, data);
    }

    private void report(UUID reporter, String reporterName, String target, String category, String comment,
            long server) {
        JsonObject evidence = new JsonObject();
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("name", target);
        snapshot.addProperty("world", "world");
        snapshot.addProperty("x", 112.5);
        snapshot.addProperty("y", 64.0);
        snapshot.addProperty("z", -380.2);
        snapshot.addProperty("ping", 42);
        JsonArray chat = new JsonArray();
        if (category.equals("chat")) {
            for (String message : List.of("join my server", "discord.gg/totally-free-ranks", "free ranks!!")) {
                JsonObject line = new JsonObject();
                line.addProperty("time", System.currentTimeMillis() - 60_000);
                line.addProperty("message", message);
                chat.add(line);
            }
        }
        snapshot.add("chat", chat);
        evidence.add("target", snapshot);
        reports.file(new ReportRequest(reporter, reporterName, target, category, comment, evidence), reporterName, server);
    }

    private static JsonObject clientInfo(UUID player) {
        JsonObject info = new JsonObject();
        info.addProperty("brand", player.hashCode() % 3 == 0 ? "fabric" : "vanilla");
        info.addProperty("locale", "de_de");
        return info;
    }
}
