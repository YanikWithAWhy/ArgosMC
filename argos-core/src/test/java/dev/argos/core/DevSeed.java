package dev.argos.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.appeals.AppealCodes;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseScoring;
import dev.argos.core.cases.CaseService;
import dev.argos.core.cases.Resolution;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.flags.FlagIngest;
import dev.argos.core.players.AltLinks;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.players.SessionRepository;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.reports.ReportService;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.core.support.Sql;
import dev.argos.protocol.AppealCode;
import dev.argos.protocol.rpc.ReportRequest;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.SqlParameterValue;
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
    private final AltLinks altLinks;
    private final AppealCodes appealCodes;
    private final String password;
    private final String totpSecret;

    DevSeed(JdbcClient jdbc, PlayerDirectory players, StaffDirectory staff, RoleRepository roles,
            SessionRepository sessions, FlagIngest flags,
            ReportService reports, PunishmentService punishments, CaseRepository cases, CaseService caseService,
            CaseScoring scoring, OnlinePlayers online, TestAccounts accounts, AltLinks altLinks,
            AppealCodes appealCodes,
            @Value("${argos.dev.password}") String password, @Value("${argos.dev.totp-secret}") String totpSecret) {
        this.altLinks = altLinks;
        this.appealCodes = appealCodes;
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
        // Roles come from permission nodes, as on a new network. The example staff below get theirs directly; they
        // never join the test network, so no node report takes them away.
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
        // With roles from nodes, the Console only lets in staff whose role was confirmed in game lately; the example
        // staff never join, so their roles count as confirmed now.
        jdbc.sql("UPDATE staff SET confirmed_at = now() WHERE uuid IN (?, ?, ?, ?)")
                .params(admin, senior, moderator, supporter)
                .update();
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
        blackbox(blaze, creeper, moss, lobby, now.minus(Duration.ofMinutes(9)));

        // Reports about chat, from players with a good record.
        report(pixel, "PixelPirate", "NotchFan2011", "chat", "spams a discord link every minute", lobby);
        report(moss, "MossyMiner", "NotchFan2011", "chat", "advertising", lobby);
        report(quartz, "QuartzQuinn", "NotchFan2011", "chat", null, lobby);

        // A security ban on a suspicious new account.
        flag(ender, lobby, "vulcan", "Speed (Type A)", 18, 9, 220, now.minus(Duration.ofMinutes(30)));

        // An own check in silent mode flagging two players without a case, to try the review list of the checks page.
        silentFlag(moss, lobby, "AimSnap", 4, now.minus(Duration.ofHours(3)));
        silentFlag(quartz, lobby, "AimSnap", 2, now.minus(Duration.ofHours(1)));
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

        activity(gateway, lobby, now, blaze, creeper, notch, pixel, moss);
        panoptes(lobby, now, notch, pixel);
        UUID evader = linkedAccounts(gateway, admin, now, pixel);
        String appealCode = appeals(admin, senior, moderator);

        for (UUID id : List.of(blaze, creeper, notch, pixel, ender, lava, moss, quartz, evader)) {
            scoring.evaluate(id);
        }
        log.warn("Seeded example data for the Console. Log in as DevAdmin, Mod_Mara or Support_Sam with the password "
                + "and TOTP secret from application-dev.yml. Development only.");
        log.warn("To try the appeal page (/appeal) without joining the game, use the code {}. It works once and "
                + "opens the page for the banned example player BoxedBen.", appealCode);
    }

    /**
     * Appeals in every state, and a banned player who has not appealed yet.
     *
     * @return a code for the appeal page, as that player's ban screen would show it
     */
    private String appeals(UUID admin, UUID senior, UUID moderator) {
        UUID griefer = UUID.nameUUIDFromBytes("OfflinePlayer:GrieferGus".getBytes(StandardCharsets.UTF_8));
        long grief = jdbc.sql("SELECT id FROM punishments WHERE target_uuid = ?").param(griefer).query(Long.class)
                .single();
        appeal(grief, "WEB", "The lava was already flowing when I came to the spawn. I only placed blocks to stop it, "
                + "you can see that in the logs. Please have a look at who placed the first bucket.", "3 hours", null,
                null, null, null);
        long spam = punish(player("LoudLena", Duration.ofDays(25), 45), "MUTE", "spam",
                "Wrote the same line eleven times", moderator, "5 hours", "2 days");
        appeal(spam, "INGAME", "sorry my little brother was on my pc, can you unmute me please", "40 minutes", null,
                null, null, null);
        long wrong = punish(player("TurtleTom", Duration.ofDays(80), 190), "BAN", "hacking",
                "Reach and Timer flags on survival", moderator, "4 days", null);
        appeal(wrong, "WEB", "I had terrible lag that evening, my ping was over 600. I have never used a hacked client.",
                "3 days", "ACCEPTED", "You are right, the server had a lag spike at that time. Sorry for the trouble!",
                "Flags match the lag spike on survival.", senior);
        jdbc.sql("UPDATE punishments SET revoked_at = now() - interval '2 days', revoked_by = ?, "
                + "revoke_reason = 'Appeal accepted' WHERE id = ?").params(senior, wrong).update();
        long insult = punish(player("GrumpyGreg", Duration.ofDays(33), 70), "MUTE", "insult",
                "Insulted several players in global chat", moderator, "6 days", "24 days");
        appeal(insult, "WEB", "everyone insults everyone here why am I the only one who gets muted", "5 days", "REJECTED",
                "The rules count for everyone. The mute ends by itself.", null, admin);
        UUID ben = player("BoxedBen", Duration.ofDays(12), 18);
        punish(ben, "BAN", "hacking", "Killaura flags on the lobby, clear in the blackbox recording", moderator,
                "2 hours", "30 days");
        String code = AppealCode.random();
        appealCodes.add(ben, code, Duration.ofDays(1));
        return code;
    }

    private long punish(UUID player, String type, String reason, String justification, UUID issuer, String ago,
            String left) {
        return jdbc.sql("""
                INSERT INTO punishments (target_uuid, type, reason_ids, levels, justification, source, issued_by,
                                         starts_at, ends_at)
                SELECT ?::uuid, ?, ARRAY[id], ARRAY[1], ?, 'CONSOLE', ?::uuid, now() - ?::interval, now() + ?::interval
                FROM punishment_reasons WHERE code = ? RETURNING id
                """)
                .params(player, type, justification, issuer, ago, left, reason)
                .query(Long.class)
                .single();
    }

    private void appeal(long punishment, String source, String text, String ago, String status, String reply,
            String note, UUID decidedBy) {
        jdbc.sql("""
                INSERT INTO appeals (punishment_id, player_uuid, source, text, created_at, status, reply, note,
                                     decided_by, decided_at)
                SELECT id, target_uuid, ?, ?, now() - ?::interval, ?, ?, ?, ?::uuid,
                       CASE WHEN ?::uuid IS NULL THEN NULL ELSE now() - ?::interval / 2 END
                FROM punishments WHERE id = ?
                """)
                .params(source, text, ago, status == null ? "OPEN" : status, reply, note, decidedBy, decidedBy, ago,
                        punishment)
                .update();
    }

    /**
     * Ban evasion: a banned griefer and a new account from the same home connection, which also shares a VPN with
     * PixelPirate; and two siblings on their family's connection, strongly linked without anyone being banned.
     *
     * @return the new account
     */
    private UUID linkedAccounts(long gateway, UUID admin, Instant now, UUID pixel) {
        UUID griefer = player("GrieferGus", Duration.ofDays(30), 40);
        UUID evader = player("GusReturns", Duration.ofHours(2), 1);
        UUID sister = player("SunnySue", Duration.ofDays(70), 90);
        UUID brother = player("SunnySam", Duration.ofDays(50), 60);
        long home = address("dev-home-gus", false);
        long vpn = address("dev-vpn-exit", true);
        long family = address("dev-family-sunny", false);
        sessions.start(UUID.randomUUID(), griefer, now.minus(Duration.ofDays(3)), gateway, home, "775", null);
        sessions.end(griefer, now.minus(Duration.ofDays(3)).plus(Duration.ofHours(2)));
        sessions.start(UUID.randomUUID(), pixel, now.minus(Duration.ofDays(5)), gateway, vpn, "775", null);
        sessions.start(UUID.randomUUID(), evader, now.minus(Duration.ofDays(1)), gateway, vpn, "775", null);
        sessions.start(UUID.randomUUID(), evader, now.minus(Duration.ofMinutes(20)), gateway, home, "775", null);
        sessions.start(UUID.randomUUID(), sister, now.minus(Duration.ofDays(2)), gateway, family, "775", null);
        sessions.start(UUID.randomUUID(), brother, now.minus(Duration.ofHours(5)), gateway, family, "775", null);
        online.at(evader, "lobby");
        jdbc.sql("""
                INSERT INTO punishments (target_uuid, type, justification, source, issued_by, starts_at)
                VALUES (?, 'BAN', 'Griefed the spawn with lava', 'CONSOLE', ?, now() - interval '2 days')
                """)
                .params(griefer, admin)
                .update();
        altLinks.linkAll();
        return evader;
    }

    private long address(String key, boolean vpn) {
        return jdbc.sql("""
                INSERT INTO ip_hashes (ip_hmac, vpn, country, provider, first_seen, last_seen)
                VALUES (?, ?, 'DE', ?, now() - interval '30 days', now()) RETURNING id
                """)
                .params(key, vpn, vpn ? "Example VPN" : "Example Telecom")
                .query(Long.class)
                .single();
    }

    /** What the players did on the lobby in the last 40 minutes, for the timeline and "around this moment". */
    private void activity(long gateway, long lobby, Instant now, UUID blaze, UUID creeper, UUID notch, UUID pixel,
            UUID moss) {
        Instant start = now.minus(Duration.ofMinutes(40));
        Map<UUID, String> names = Map.of(blaze, "BlazeRunner_07", creeper, "CreeperQueen", notch, "NotchFan2011",
                pixel, "PixelPirate", moss, "MossyMiner");
        int offset = 0;
        for (Map.Entry<UUID, String> player : names.entrySet()) {
            JsonObject to = new JsonObject();
            to.addProperty("to", "lobby");
            event(gateway, "server_switch", player.getKey(), player.getValue(), start.plusSeconds(offset), to);
            event(lobby, "player_join", player.getKey(), player.getValue(), start.plusSeconds(offset + 1), null);
            offset += 20;
        }
        // A trip to survival and back, so the activity window has a second server to show and to filter by.
        long survival = jdbc.sql("SELECT id FROM servers WHERE name = 'survival'").query(Long.class).single();
        JsonObject there = new JsonObject();
        there.addProperty("from", "lobby");
        there.addProperty("to", "survival");
        event(gateway, "server_switch", blaze, "BlazeRunner_07", now.minus(Duration.ofMinutes(30)), there);
        chat(survival, blaze, "BlazeRunner_07", now.minus(Duration.ofMinutes(28)), "anyone trading diamonds?");
        JsonObject home = new JsonObject();
        home.addProperty("command", "/home");
        event(survival, "command", blaze, "BlazeRunner_07", now.minus(Duration.ofMinutes(26)), home);
        JsonObject back = new JsonObject();
        back.addProperty("from", "survival");
        back.addProperty("to", "lobby");
        event(gateway, "server_switch", blaze, "BlazeRunner_07", now.minus(Duration.ofMinutes(20)), back);
        chat(lobby, pixel, "PixelPirate", now.minus(Duration.ofMinutes(16)), "anyone up for pvp at spawn?");
        chat(lobby, blaze, "BlazeRunner_07", now.minus(Duration.ofMinutes(15)), "sure, come");
        chat(lobby, notch, "NotchFan2011", now.minus(Duration.ofMinutes(14)), "discord.gg/totally-free-ranks");
        JsonObject command = new JsonObject();
        command.addProperty("command", "/spawn");
        event(lobby, "command", creeper, "CreeperQueen", now.minus(Duration.ofMinutes(13)), command);
        JsonObject teleport = new JsonObject();
        teleport.addProperty("cause", "command");
        teleport.add("from", place(-210, 71, 455));
        teleport.add("to", place(0, 65, 0));
        event(lobby, "teleport", creeper, "CreeperQueen", now.minus(Duration.ofMinutes(13)).plusSeconds(1), teleport);
        for (int i = 0; i < 3; i++) {
            JsonObject death = place(4 + i, 65, -2);
            death.addProperty("cause", "entity_attack");
            death.addProperty("message", "CreeperQueen was slain by BlazeRunner_07");
            death.addProperty("killer", blaze.toString());
            death.addProperty("killerName", "BlazeRunner_07");
            death.addProperty("weapon", "diamond_sword");
            event(lobby, "death", creeper, "CreeperQueen", now.minus(Duration.ofMinutes(12 - i)), death);
        }
        chat(lobby, creeper, "CreeperQueen", now.minus(Duration.ofMinutes(9)), "how do you hit me from that far??");
        chat(lobby, moss, "MossyMiner", now.minus(Duration.ofMinutes(9)).plusSeconds(20), "he's flying too");
        JsonObject drops = place(3, 65, -1);
        JsonArray items = new JsonArray();
        for (String item : List.of("iron_ingot", "cobblestone")) {
            JsonObject entry = new JsonObject();
            entry.addProperty("type", item);
            entry.addProperty("amount", item.equals("iron_ingot") ? 12 : 48);
            items.add(entry);
        }
        drops.add("items", items);
        drops.addProperty("total", 60);
        event(lobby, "item_drop", blaze, "BlazeRunner_07", now.minus(Duration.ofMinutes(8)), drops);
        JsonObject mode = new JsonObject();
        mode.addProperty("from", "survival");
        mode.addProperty("to", "creative");
        event(lobby, "gamemode", pixel, "PixelPirate", now.minus(Duration.ofMinutes(7)), mode);
    }

    /** Two things Panoptes caught, to see on its page and in the timeline. */
    private void panoptes(long lobby, Instant now, UUID notch, UUID pixel) {
        hit(lobby, notch, "Same message again and again", "discord.gg/totally-free-ranks", false,
                now.minus(Duration.ofMinutes(14)).plusSeconds(20));
        hit(lobby, pixel, "Words from the word lists", "what an idiot", true, now.minus(Duration.ofMinutes(6)));
    }

    private void hit(long server, UUID player, String rule, String text, boolean testMode, Instant at) {
        jdbc.sql("""
                INSERT INTO panoptes_hits (occurred_at, player_uuid, server_id, rule_id, rule_name, trigger, text,
                                           test_mode, actions)
                SELECT ?, ?, ?, id, name, 'chat', ?, ?, '[{"type": "block"}]' FROM panoptes_rules WHERE name = ?
                """)
                .params(Sql.utc(at), player, server, text, testMode, rule)
                .update();
    }

    private void chat(long server, UUID player, String name, Instant at, String message) {
        JsonObject data = new JsonObject();
        data.addProperty("message", message);
        event(server, "chat", player, name, at, data);
    }

    private void event(long server, String type, UUID player, String name, Instant at, JsonObject data) {
        jdbc.sql("""
                INSERT INTO events (id, occurred_at, server_id, type, player_uuid, player_name, data)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                """)
                .params(UUID.randomUUID(), Sql.utc(at), server, type, player, name, data == null ? null : data.toString())
                .update();
    }

    private static JsonObject place(int x, int y, int z) {
        JsonObject place = new JsonObject();
        place.addProperty("world", "world");
        place.addProperty("x", x);
        place.addProperty("y", y);
        place.addProperty("z", z);
        return place;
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

    private void silentFlag(UUID player, long server, String check, int count, Instant at) {
        JsonObject data = new JsonObject();
        data.addProperty("source", "argos");
        data.addProperty("check", check);
        data.addProperty("count", count);
        data.addProperty("violations", count);
        data.addProperty("silent", true);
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

    /** The minute before the Reach flag, to watch in game; see {@link DevReplay}. */
    private void blackbox(UUID flagged, UUID opponent, UUID bystander, long server, Instant at) {
        try {
            DevReplay.Result replay = DevReplay.build(flagged, "BlazeRunner_07", opponent, "CreeperQueen", bystander,
                    "MossyMiner", at.toEpochMilli());
            JsonObject data = replay.light();
            data.addProperty("trigger", "flag");
            data.addProperty("detail", "grim: Reach");
            jdbc.sql("""
                    INSERT INTO blackbox_recordings (player_uuid, server_id, recorded_at, trigger, detail, data, replay)
                    VALUES (?, ?, ?, 'flag', 'grim: Reach', ?::jsonb, ?)
                    """)
                    .params(flagged, server, Sql.utc(at), data.toString(),
                            new SqlParameterValue(Types.BINARY, replay.packed()))
                    .update();
        } catch (java.io.IOException e) {
            log.warn("The example blackbox recording could not be made", e);
        }
    }
}
