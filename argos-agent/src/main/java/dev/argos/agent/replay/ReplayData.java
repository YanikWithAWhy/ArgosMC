package dev.argos.agent.replay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * A recording read for playing: everyone who moved, as tracks over time, the events to show on the way, and the
 * terrain. Built from what the Core sent, so every number is checked and bounded before it is used.
 */
final class ReplayData {

    static final int MAX_PLAYERS = 64;
    static final int MAX_ENTITIES = 1_000;
    static final int MAX_SAMPLES = 2_000;
    static final int MAX_EVENTS = 50_000;
    /** Absent from this moment on, as the Agent's buffer marks it. */
    static final int ABSENT = 128;

    final String world;
    final long start;
    final int length;
    final UUID subject;
    final List<Track> players;
    final List<Track> entities;
    final List<Hit> hits;
    final List<Hit> hurt;
    final List<Explosion> explosions;
    final List<Change> changes;
    final List<Chat> chat;
    final List<TerrainCodec.Column> terrain;

    record Hit(int time, String other, String entity, double distance, double damage) {
    }

    record Explosion(int time, double x, double y, double z, float power) {
    }

    record Change(int time, int x, int y, int z, String before, String after) {
    }

    /** A line in the public chat. */
    record Chat(int time, String name, String message) {
    }

    /** One player or entity: where it was at each sample, and when it swung or flinched. */
    static final class Track {

        final String name;
        final UUID id;
        final String[] skin;
        final String type;
        final boolean baby;
        final String block;
        /** For items lying around: what, how many, and who picked them up when; else null, 0, null, -1. */
        final String item;
        final int amount;
        final String pickedBy;
        final int pickedAt;
        final int[] time;
        final double[] x;
        final double[] y;
        final double[] z;
        final float[] yaw;
        final float[] pitch;
        /** For players: the flags of {@code BlackboxBuffer}; for entities 0, or {@link #ABSENT}. */
        final int[] state;
        final int[] ping;
        final int[] swings;
        final int[] flinches;
        final int[] gearTime;
        final String[][] gear;

        Track(String name, UUID id, String[] skin, String type, boolean baby, String block, String item, int amount,
                String pickedBy, int pickedAt, int[] time, double[] x, double[] y, double[] z, float[] yaw,
                float[] pitch, int[] state, int[] ping, int[] swings, int[] flinches, int[] gearTime,
                String[][] gear) {
            this.name = name;
            this.id = id;
            this.skin = skin;
            this.type = type;
            this.baby = baby;
            this.block = block;
            this.item = item;
            this.amount = amount;
            this.pickedBy = pickedBy;
            this.pickedAt = pickedAt;
            this.time = time;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.state = state;
            this.ping = ping;
            this.swings = swings;
            this.flinches = flinches;
            this.gearTime = gearTime;
            this.gear = gear;
        }

        boolean isPlayer() {
            return type == null;
        }

        /** The last sample at or before the moment, or -1 before the first. */
        int index(double moment) {
            int low = 0;
            int high = time.length - 1;
            int found = -1;
            while (low <= high) {
                int middle = (low + high) >>> 1;
                if (time[middle] <= moment) {
                    found = middle;
                    low = middle + 1;
                } else {
                    high = middle - 1;
                }
            }
            return found;
        }

        boolean present(double moment) {
            int i = index(moment);
            return i >= 0 && (state[i] & ABSENT) == 0;
        }

        /** x, y, z, yaw and pitch at the moment, between the samples around it. */
        double[] pose(double moment) {
            int i = Math.max(0, index(moment));
            int j = i + 1;
            if (j >= time.length || (state[j] & ABSENT) != 0 || time[j] == time[i]) {
                return new double[] {x[i], y[i], z[i], yaw[i], pitch[i]};
            }
            double f = Math.clamp((moment - time[i]) / (time[j] - time[i]), 0, 1);
            return new double[] {x[i] + (x[j] - x[i]) * f, y[i] + (y[j] - y[i]) * f, z[i] + (z[j] - z[i]) * f,
                    angle(yaw[i], yaw[j], f), pitch[i] + (pitch[j] - pitch[i]) * f};
        }

        int stateAt(double moment) {
            int i = index(moment);
            return i < 0 ? ABSENT : state[i];
        }

        int pingAt(double moment) {
            int i = index(moment);
            return i < 0 ? 0 : ping[i];
        }

        /** The gear entry in force at the moment, or -1. */
        int gearAt(double moment) {
            int found = -1;
            for (int i = 0; i < gearTime.length && gearTime[i] <= moment; i++) {
                found = i;
            }
            return found;
        }

        private static float angle(float from, float to, double f) {
            double difference = ((to - from) % 360 + 540) % 360 - 180;
            return (float) (from + difference * f);
        }
    }

    private ReplayData(JsonObject description, List<TerrainCodec.Column> terrain) throws IOException {
        this.world = text(description, "world", "world");
        this.start = description.get("start").getAsLong();
        long end = description.get("end").getAsLong();
        if (end < start || end - start > 10 * 60_000) {
            throw new IOException("Broken recording times");
        }
        this.length = (int) (end - start);
        this.subject = UUID.fromString(description.get("subject").getAsString());
        this.players = new ArrayList<>();
        for (JsonElement player : limited(description, "players", MAX_PLAYERS)) {
            players.add(player(player.getAsJsonObject()));
        }
        if (players.stream().noneMatch(track -> subject.equals(track.id))) {
            throw new IOException("The recorded player is missing from the recording");
        }
        this.entities = new ArrayList<>();
        for (JsonElement entity : limited(description, "entities", MAX_ENTITIES)) {
            Track track = entity(entity.getAsJsonObject());
            if (track != null) {
                entities.add(track);
            }
        }
        this.hits = hits(description, "hits");
        this.hurt = hits(description, "hurt");
        this.explosions = new ArrayList<>();
        for (JsonElement row : limited(description, "explosions", MAX_EVENTS)) {
            JsonArray values = row.getAsJsonArray();
            explosions.add(new Explosion(values.get(0).getAsInt(), values.get(1).getAsDouble(),
                    values.get(2).getAsDouble(), values.get(3).getAsDouble(), values.get(4).getAsFloat()));
        }
        this.changes = new ArrayList<>();
        for (JsonElement row : limited(description, "changes", MAX_EVENTS)) {
            JsonArray values = row.getAsJsonArray();
            changes.add(new Change(values.get(0).getAsInt(), values.get(1).getAsInt(), values.get(2).getAsInt(),
                    values.get(3).getAsInt(), values.get(4).getAsString(), values.get(5).getAsString()));
        }
        changes.sort((a, b) -> Integer.compare(a.time(), b.time()));
        this.chat = new ArrayList<>();
        for (JsonElement row : limited(description, "chat", MAX_EVENTS)) {
            JsonArray values = row.getAsJsonArray();
            String message = values.get(2).getAsString();
            chat.add(new Chat(values.get(0).getAsInt(), values.get(1).getAsString(),
                    message.length() > 256 ? message.substring(0, 256) : message));
        }
        chat.sort((a, b) -> Integer.compare(a.time(), b.time()));
        this.terrain = terrain;
    }

    /** @throws IOException if this is not a recording this Agent can play */
    static ReplayData read(byte[] packed) throws IOException {
        ReplayPack.Contents contents = ReplayPack.unpack(packed);
        try {
            return new ReplayData(contents.description(), TerrainCodec.decode(contents.terrain()));
        } catch (RuntimeException e) {
            throw new IOException("Broken recording: " + e.getMessage(), e);
        }
    }

    Track subjectTrack() {
        return players.stream().filter(track -> subject.equals(track.id)).findFirst().orElseThrow();
    }

    private static Track player(JsonObject json) throws IOException {
        JsonArray samples = limited(json, "samples", MAX_SAMPLES);
        int n = samples.size();
        if (n == 0) {
            throw new IOException("A player without samples");
        }
        int[] time = new int[n];
        double[] x = new double[n];
        double[] y = new double[n];
        double[] z = new double[n];
        float[] yaw = new float[n];
        float[] pitch = new float[n];
        int[] state = new int[n];
        int[] ping = new int[n];
        for (int i = 0; i < n; i++) {
            JsonArray row = samples.get(i).getAsJsonArray();
            time[i] = row.get(0).getAsInt();
            x[i] = finite(row.get(1).getAsDouble());
            y[i] = finite(row.get(2).getAsDouble());
            z[i] = finite(row.get(3).getAsDouble());
            yaw[i] = row.get(4).getAsFloat();
            pitch[i] = row.get(5).getAsFloat();
            state[i] = row.get(6).getAsInt();
            ping[i] = row.size() > 7 ? row.get(7).getAsInt() : 0;
        }
        String[] skin = null;
        if (json.has("skin") && json.get("skin").isJsonObject()) {
            JsonObject texture = json.getAsJsonObject("skin");
            skin = new String[] {texture.get("value").getAsString(), texture.get("signature").getAsString()};
        }
        JsonArray gearRows = limited(json, "gear", MAX_SAMPLES);
        int[] gearTime = new int[gearRows.size()];
        String[][] gear = new String[gearRows.size()][];
        for (int i = 0; i < gearRows.size(); i++) {
            JsonArray row = gearRows.get(i).getAsJsonArray();
            gearTime[i] = row.get(0).getAsInt();
            gear[i] = new String[6];
            for (int slot = 0; slot < 6 && slot + 1 < row.size(); slot++) {
                gear[i][slot] = row.get(slot + 1).isJsonNull() ? null : row.get(slot + 1).getAsString();
            }
        }
        String name = text(json, "name", "Player");
        return new Track(name.length() > 16 ? name.substring(0, 16) : name,
                UUID.fromString(json.get("id").getAsString()),
                skin, null, false, null, null, 0, null, -1, time, x, y, z, yaw, pitch, state, ping,
                times(json, "swings"),
                times(json, "hurt"), gearTime, gear);
    }

    private static Track entity(JsonObject json) throws IOException {
        JsonArray samples = limited(json, "samples", MAX_SAMPLES);
        int n = samples.size();
        if (n == 0) {
            return null;
        }
        int[] time = new int[n];
        double[] x = new double[n];
        double[] y = new double[n];
        double[] z = new double[n];
        float[] yaw = new float[n];
        float[] pitch = new float[n];
        int[] state = new int[n];
        for (int i = 0; i < n; i++) {
            JsonArray row = samples.get(i).getAsJsonArray();
            time[i] = row.get(0).getAsInt();
            if (row.size() < 6) {
                // Gone from here on; it keeps its last position.
                state[i] = ABSENT;
                if (i > 0) {
                    x[i] = x[i - 1];
                    y[i] = y[i - 1];
                    z[i] = z[i - 1];
                }
                continue;
            }
            x[i] = finite(row.get(1).getAsDouble());
            y[i] = finite(row.get(2).getAsDouble());
            z[i] = finite(row.get(3).getAsDouble());
            yaw[i] = row.get(4).getAsFloat();
            pitch[i] = row.get(5).getAsFloat();
        }
        String name = json.has("name") ? json.get("name").getAsString() : null;
        JsonArray picked = json.has("picked") && json.get("picked").isJsonArray()
                ? json.getAsJsonArray("picked") : null;
        return new Track(name, null, null, text(json, "type", "minecraft:pig"),
                json.has("baby") && json.get("baby").getAsBoolean(),
                json.has("block") ? json.get("block").getAsString() : null,
                json.has("item") ? json.get("item").getAsString() : null,
                json.has("amount") ? Math.clamp(json.get("amount").getAsInt(), 1, 99) : 1,
                picked == null ? null : picked.get(1).getAsString(), picked == null ? -1 : picked.get(0).getAsInt(),
                time, x, y, z, yaw, pitch, state, new int[n], new int[0], times(json, "hurt"), new int[0],
                new String[0][]);
    }

    private static List<Hit> hits(JsonObject description, String key) throws IOException {
        List<Hit> result = new ArrayList<>();
        for (JsonElement element : limited(description, key, MAX_EVENTS)) {
            JsonObject hit = element.getAsJsonObject();
            result.add(new Hit(hit.get("t").getAsInt(), hit.has("other") ? hit.get("other").getAsString() : null,
                    text(hit, "entity", ""), hit.get("distance").getAsDouble(), hit.get("damage").getAsDouble()));
        }
        return result;
    }

    private static int[] times(JsonObject json, String key) throws IOException {
        JsonArray values = limited(json, key, MAX_EVENTS);
        int[] result = new int[values.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = values.get(i).getAsInt();
        }
        Arrays.sort(result);
        return result;
    }

    private static JsonArray limited(JsonObject json, String key, int max) throws IOException {
        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) {
            return new JsonArray();
        }
        JsonArray array = value.getAsJsonArray();
        if (array.size() > max) {
            throw new IOException("Too many " + key + " in the recording");
        }
        return array;
    }

    private static String text(JsonObject json, String key, String fallback) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static double finite(double value) throws IOException {
        if (!Double.isFinite(value) || Math.abs(value) > 30_000_000) {
            throw new IOException("A position outside the world");
        }
        return value;
    }
}
