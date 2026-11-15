package dev.argos.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A made-up blackbox recording for the dev Console, to try the in-game replay without a second account: the flagged
 * player walks along a path and fights another one with too much reach, a bystander breaks a wall, a skeleton shoots,
 * a creeper blows up, and they talk in the chat. Built the way the Agent builds a real one.
 */
final class DevReplay {

    private static final int LENGTH = 60_000;
    private static final double FIGHT_X = 229;
    private static final double PATH_Z = -40;
    private static final String[] NO_GEAR = new String[6];

    record Result(byte[] packed, JsonObject light, int players, int entities) {
    }

    private DevReplay() {
    }

    static Result build(UUID subject, String subjectName, UUID opponent, String opponentName, UUID bystander,
            String bystanderName, long end) throws IOException {
        long start = end - LENGTH;
        JsonArray hits = new JsonArray();
        JsonArray hurt = new JsonArray();
        JsonArray subjectSwings = new JsonArray();
        JsonArray opponentSwings = new JsonArray();
        JsonArray subjectFlinches = new JsonArray();
        JsonArray opponentFlinches = new JsonArray();
        for (int t = 31_000; t < 58_000; t += 700) {
            subjectSwings.add(t);
            opponentFlinches.add(t + 20);
            JsonObject hit = new JsonObject();
            hit.addProperty("t", t);
            hit.addProperty("other", opponentName);
            hit.addProperty("entity", "PLAYER");
            hit.addProperty("distance", 3.4 + ((t / 700) % 4) * 0.27);
            hit.addProperty("damage", 6.0);
            hits.add(hit);
            if ((t / 700) % 3 == 0) {
                opponentSwings.add(t + 300);
                subjectFlinches.add(t + 320);
                JsonObject back = new JsonObject();
                back.addProperty("t", t + 300);
                back.addProperty("other", opponentName);
                back.addProperty("entity", "PLAYER");
                back.addProperty("distance", 2.6);
                back.addProperty("damage", 4.0);
                hurt.add(back);
            }
        }

        JsonArray players = new JsonArray();
        players.add(player(subject, subjectName, DevReplay::subjectAt, subjectSwings, subjectFlinches,
                new String[] {"minecraft:diamond_sword", null, "minecraft:iron_helmet", "minecraft:iron_chestplate",
                        "minecraft:iron_leggings", "minecraft:iron_boots"}));
        players.add(player(opponent, opponentName, DevReplay::opponentAt, opponentSwings, opponentFlinches,
                new String[] {"minecraft:iron_sword", "minecraft:shield", null, "minecraft:diamond_chestplate",
                        null, null}));
        JsonArray bystanderSwings = new JsonArray();
        for (int t = 35_000; t <= 39_000; t += 250) {
            bystanderSwings.add(t);
        }
        players.add(player(bystander, bystanderName, DevReplay::bystanderAt, bystanderSwings, new JsonArray(),
                new String[] {"minecraft:iron_pickaxe", null, null, null, null, null}));

        JsonArray entities = new JsonArray();
        entities.add(entity("minecraft:zombie", null, false, t -> new double[] {160 + 6 * Math.sin(t / 9000.0),
                65, -30 + 6 * Math.cos(t / 9000.0), (t / 50.0) % 360, 0}, LENGTH));
        entities.add(entity("minecraft:zombie", null, true, t -> new double[] {164 + 3 * Math.sin(t / 5000.0), 65,
                -27 + 3 * Math.cos(t / 5000.0), (t / 30.0) % 360, 0}, LENGTH));
        entities.add(entity("minecraft:cow", null, false, t -> new double[] {130 + t / 20_000.0, 65, -52, 90, 0},
                LENGTH));
        entities.add(entity("minecraft:wolf", "Rex", false, t -> {
            double[] owner = bystanderAt(t);
            return new double[] {owner[0] - 1.5, 65, owner[2] + 1.2, owner[3], 0};
        }, LENGTH));
        entities.add(entity("minecraft:skeleton", null, false, t -> new double[] {222, 65, -52,
                yawTowards(222, -52, subjectAt(t)), 0}, LENGTH));
        for (int shot = 32_000; shot < 56_000; shot += 4_000) {
            entities.add(arrow(shot));
        }
        entities.add(creeper());

        JsonArray changes = new JsonArray();
        for (int i = 0; i < 3; i++) {
            changes.add(change(35_000 + i * 2_000, 204 + i, 66, -48, "minecraft:cobblestone", "minecraft:air"));
        }
        double[] blast = creeperAt(50_000);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = (int) Math.floor(blast[0]) + dx;
                int z = (int) Math.floor(blast[2]) + dz;
                changes.add(change(50_000, x, 64, z, "minecraft:grass_block", "minecraft:air"));
                if (dx == 0 && dz == 0) {
                    changes.add(change(50_000, x, 63, z, "minecraft:dirt", "minecraft:air"));
                }
            }
        }
        JsonArray explosions = new JsonArray();
        JsonArray explosion = new JsonArray();
        explosion.add(50_000);
        explosion.add(blast[0]);
        explosion.add(65);
        explosion.add(blast[2]);
        explosion.add(3.0);
        explosions.add(explosion);

        JsonObject description = new JsonObject();
        description.addProperty("world", "world");
        description.addProperty("start", start);
        description.addProperty("end", end);
        description.addProperty("subject", subject.toString());
        description.add("players", players);
        description.add("entities", entities);
        description.add("hits", hits);
        description.add("hurt", hurt);
        description.add("changes", changes);
        description.add("explosions", explosions);
        JsonArray chat = new JsonArray();
        chat.add(line(26_000, opponentName, "come here if you dare"));
        chat.add(line(29_500, subjectName, "come at me"));
        chat.add(line(36_200, bystanderName, "how does he hit from that far"));
        chat.add(line(44_800, opponentName, "stop hacking"));
        chat.add(line(51_000, subjectName, "ez"));
        chat.add(line(57_300, subjectName, "lag lol"));
        description.add("chat", chat);

        JsonObject light = new JsonObject();
        light.addProperty("version", ReplayPack.VERSION);
        light.addProperty("world", "world");
        light.addProperty("start", start);
        light.addProperty("end", end);
        light.add("hits", hits);
        light.add("hurt", hurt);
        JsonArray subjectChat = new JsonArray();
        for (String[] said : new String[][] {{"29500", "come at me"}, {"51000", "ez"}, {"57300", "lag lol"}}) {
            JsonObject line = new JsonObject();
            line.addProperty("time", start + Long.parseLong(said[0]));
            line.addProperty("message", said[1]);
            subjectChat.add(line);
        }
        light.add("chat", subjectChat);
        light.addProperty("players", players.size());
        light.addProperty("entities", entities.size());
        return new Result(ReplayPack.pack(description, TerrainCodec.encode(terrain())), light, players.size(),
                entities.size());
    }

    /** Sprints east along the path, then circles the opponent and jumps while hitting. */
    private static double[] subjectAt(int t) {
        double s = t / 1000.0;
        if (s < 30) {
            double x = 100 + s * 4.3;
            return new double[] {x, 65, PATH_Z + Math.sin(s / 3) * 2, -90, 5, 1 | 2};
        }
        double[] at = circle(t, 2, 0);
        double phase = ((s - 30) % 1.2) / 1.2;
        double jump = phase < 0.5 ? Math.sin(phase * 2 * Math.PI) * 1.1 : 0;
        double[] opponent = circle(t, 2.3, Math.PI);
        return new double[] {at[0], 65 + Math.max(0, jump), at[1],
                yawTowards(at[0], at[1], new double[] {opponent[0], 0, opponent[1]}), 8, jump > 0.01 ? 0 : 1};
    }

    private static double[] opponentAt(int t) {
        double s = t / 1000.0;
        if (s < 28) {
            return new double[] {FIGHT_X + 5, 65, PATH_Z + 4, 120, 0, 1};
        }
        double[] at = circle(Math.max(t, 30_000), 2.3, Math.PI);
        double[] target = circle(Math.max(t, 30_000), 2, 0);
        return new double[] {at[0], 65, at[1], yawTowards(at[0], at[1], new double[] {target[0], 0, target[1]}), 4, 1};
    }

    /** x and z on the circle the two fight on. */
    private static double[] circle(int t, double radius, double offset) {
        double angle = (t / 1000.0 - 30) * 0.9 + offset;
        return new double[] {FIGHT_X + radius * Math.cos(angle), PATH_Z + radius * Math.sin(angle)};
    }

    /** Walks to the wall and breaks three blocks of it. */
    private static double[] bystanderAt(int t) {
        double s = t / 1000.0;
        double x = s < 33 ? 190 + s * 0.4 : 203.2 + Math.min(2, (s - 33) / 3);
        boolean sneaking = s > 34 && s < 40;
        return new double[] {x, 65, -46.5, 180, 30, sneaking ? 1 | 4 : 1};
    }

    private static double[] creeperAt(int t) {
        double f = Math.clamp((t - 38_000) / 12_000.0, 0, 1);
        return new double[] {240 + (FIGHT_X + 3 - 240) * f, 65, -25 + (PATH_Z + 4 + 25) * f, 200, 0};
    }

    private static JsonObject player(UUID id, String name, java.util.function.IntFunction<double[]> path,
            JsonArray swings, JsonArray flinches, String[] gear) {
        JsonArray samples = new JsonArray();
        for (int t = 0; t <= LENGTH; t += 50) {
            double[] at = path.apply(t);
            JsonArray row = new JsonArray();
            row.add(t);
            row.add(round(at[0]));
            row.add(round(at[1]));
            row.add(round(at[2]));
            row.add(Math.round(at[3] * 10) / 10.0);
            row.add(at[4]);
            row.add((int) at[5]);
            row.add(30 + (t / 1000) % 7 * 4);
            samples.add(row);
        }
        JsonObject player = new JsonObject();
        player.addProperty("id", id.toString());
        player.addProperty("name", name);
        player.add("samples", samples);
        player.add("swings", swings);
        JsonArray gearRows = new JsonArray();
        gearRows.add(gearRow(0, NO_GEAR));
        gearRows.add(gearRow(1_500, gear));
        player.add("gear", gearRows);
        player.add("hurt", flinches);
        return player;
    }

    private static JsonArray gearRow(int t, String[] items) {
        JsonArray row = new JsonArray();
        row.add(t);
        for (String item : items) {
            row.add(item);
        }
        return row;
    }

    private static JsonObject entity(String type, String name, boolean baby, java.util.function.IntFunction<double[]> path,
            int until) {
        JsonArray samples = new JsonArray();
        for (int t = 0; t <= until; t += 100) {
            double[] at = path.apply(t);
            JsonArray row = new JsonArray();
            row.add(t);
            row.add(round(at[0]));
            row.add(round(at[1]));
            row.add(round(at[2]));
            row.add(Math.round(at[3] * 10) / 10.0);
            row.add(at[4]);
            samples.add(row);
        }
        JsonObject entity = new JsonObject();
        entity.addProperty("type", type);
        if (name != null) {
            entity.addProperty("name", name);
        }
        if (baby) {
            entity.addProperty("baby", true);
        }
        entity.add("samples", samples);
        entity.add("hurt", new JsonArray());
        return entity;
    }

    /** From the skeleton to where the subject is half a second later. */
    private static JsonObject arrow(int shot) {
        double[] from = {222, 66.5, -52};
        double[] to = subjectAt(shot + 500);
        JsonArray samples = new JsonArray();
        for (int t = shot; t <= shot + 500; t += 100) {
            double f = (t - shot) / 500.0;
            JsonArray row = new JsonArray();
            row.add(t);
            row.add(round(from[0] + (to[0] - from[0]) * f));
            row.add(round(from[1] + (to[1] + 1 - from[1]) * f + Math.sin(f * Math.PI) * 0.8));
            row.add(round(from[2] + (to[2] - from[2]) * f));
            row.add(yawTowards(from[0], from[2], to));
            row.add(0);
            samples.add(row);
        }
        JsonArray gone = new JsonArray();
        gone.add(shot + 600);
        samples.add(gone);
        JsonObject arrow = new JsonObject();
        arrow.addProperty("type", "minecraft:arrow");
        arrow.add("samples", samples);
        arrow.add("hurt", new JsonArray());
        return arrow;
    }

    private static JsonObject creeper() {
        JsonArray samples = new JsonArray();
        for (int t = 38_000; t < 50_000; t += 100) {
            double[] at = creeperAt(t);
            JsonArray row = new JsonArray();
            row.add(t);
            row.add(round(at[0]));
            row.add(65);
            row.add(round(at[2]));
            row.add(at[3]);
            row.add(0);
            samples.add(row);
        }
        JsonArray gone = new JsonArray();
        gone.add(50_000);
        samples.add(gone);
        JsonObject creeper = new JsonObject();
        creeper.addProperty("type", "minecraft:creeper");
        creeper.add("samples", samples);
        creeper.add("hurt", new JsonArray());
        return creeper;
    }

    private static JsonArray line(int t, String name, String message) {
        JsonArray row = new JsonArray();
        row.add(t);
        row.add(name);
        row.add(message);
        return row;
    }

    private static JsonArray change(int t, int x, int y, int z, String before, String after) {
        JsonArray row = new JsonArray();
        row.add(t);
        row.add(x);
        row.add(y);
        row.add(z);
        row.add(before);
        row.add(after);
        return row;
    }

    /** Grass over dirt and stone along the path, a pond, a few trees, torches and a cobblestone wall. */
    private static List<TerrainCodec.Column> terrain() {
        List<TerrainCodec.Column> columns = new ArrayList<>();
        int minY = 56;
        int height = 18;
        for (int cx = (100 >> 4) - 3; cx <= (240 >> 4) + 3; cx++) {
            for (int cz = (-55 >> 4) - 2; cz <= (-20 >> 4) + 2; cz++) {
                Map<String, Integer> palette = new HashMap<>();
                List<String> names = new ArrayList<>();
                TerrainCodec.ColumnBuilder builder = new TerrainCodec.ColumnBuilder(cx, cz, minY, height);
                for (int y = minY; y < minY + height; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            String block = block(cx * 16 + x, y, cz * 16 + z);
                            Integer index = palette.get(block);
                            if (index == null) {
                                index = names.size();
                                palette.put(block, index);
                                names.add(block);
                            }
                            builder.next(index);
                        }
                    }
                }
                columns.add(builder.build(names));
            }
        }
        return columns;
    }

    private static String block(int x, int y, int z) {
        double pond = Math.hypot(x - 150, z - (-52));
        boolean tree = (x == 120 && z == -50) || (x == 175 && z == -30) || (x == 245 && z == -52);
        double leaves = Math.min(Math.min(Math.hypot(x - 120, z + 50), Math.hypot(x - 175, z + 30)),
                Math.hypot(x - 245, z + 52));
        if (y <= 60) {
            return "minecraft:stone";
        }
        if (y <= 63) {
            return pond < 4 && y == 63 ? "minecraft:water" : pond < 5 && y == 63 ? "minecraft:sand" : "minecraft:dirt";
        }
        if (y == 64) {
            if (pond < 4) {
                return "minecraft:water";
            }
            if (pond < 5) {
                return "minecraft:sand";
            }
            return Math.abs(z - PATH_Z) <= 1 && x >= 98 && x <= 232 ? "minecraft:dirt_path" : "minecraft:grass_block";
        }
        if (tree && y <= 68) {
            return "minecraft:oak_log";
        }
        if (leaves <= 2.3 && y >= 67 && y <= 70 && !(tree && y <= 68)) {
            return "minecraft:oak_leaves[persistent=true]";
        }
        if (z == -48 && x >= 200 && x <= 210 && y <= 67) {
            return "minecraft:cobblestone";
        }
        if (y == 65 && Math.abs(z - (PATH_Z + 2)) < 0.5 && x % 12 == 0 && x >= 100 && x <= 228) {
            return "minecraft:torch";
        }
        return "minecraft:air";
    }

    private static float yawTowards(double x, double z, double[] target) {
        return (float) Math.round(Math.toDegrees(Math.atan2(-(target[0] - x), target[2] - z)) * 10) / 10f;
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
