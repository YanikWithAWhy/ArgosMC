package dev.argos.protocol.replay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A blackbox recording as it travels from the Agent that made it, through the Core, to the Agent that replays it:
 * one gzip stream holding a JSON description of everyone who moved and a terrain block in {@link TerrainCodec}'s
 * format. The Core keeps it as it came and never looks inside except to check {@link #unpack}'s limits, so a
 * recording that would blow up on decompression never reaches another server.
 *
 * <p>The description holds {@code start} (epoch milliseconds of the first moment), {@code end} (the flag or
 * report), {@code world}, {@code subject} (the player's id), {@code players}, {@code entities}, {@code hits},
 * {@code explosions}, {@code changes} and {@code chat} (the public chat of the players in it); times inside are
 * milliseconds since {@code start}.
 */
public final class ReplayPack {

    public static final int VERSION = 2;
    /** Base64 of this still fits comfortably in one WebSocket message. */
    public static final int MAX_PACKED_BYTES = 8 * 1024 * 1024;
    public static final int MAX_UNPACKED_BYTES = 96 * 1024 * 1024;
    private static final int MAGIC = 0x41524752; // "ARGR"

    public record Contents(JsonObject description, byte[] terrain) {
    }

    private ReplayPack() {
    }

    public static byte[] pack(JsonObject description, byte[] terrain) throws IOException {
        byte[] json = description.toString().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(json.length / 4 + terrain.length);
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes, 64 * 1024))) {
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeInt(json.length);
            out.write(json);
            out.write(terrain);
        }
        if (bytes.size() > MAX_PACKED_BYTES) {
            throw new IOException("The recording is " + bytes.size() / 1024 + " KB packed, more than "
                    + MAX_PACKED_BYTES / 1024 + " KB");
        }
        return bytes.toByteArray();
    }

    /** @throws IOException if this is not a recording, or it is larger than the limits once unpacked */
    public static Contents unpack(byte[] packed) throws IOException {
        if (packed.length > MAX_PACKED_BYTES) {
            throw new IOException("The recording is too large");
        }
        try (DataInputStream in = new DataInputStream(new Limited(new GZIPInputStream(
                new ByteArrayInputStream(packed), 64 * 1024), MAX_UNPACKED_BYTES))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("Not a blackbox recording");
            }
            int version = in.readUnsignedByte();
            if (version != VERSION) {
                throw new IOException("Recording version " + version + " is not known here");
            }
            int length = in.readInt();
            if (length < 2 || length > MAX_UNPACKED_BYTES) {
                throw new IOException("Broken recording");
            }
            byte[] json = in.readNBytes(length);
            if (json.length != length) {
                throw new IOException("Broken recording");
            }
            JsonObject description;
            try {
                description = JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (RuntimeException e) {
                throw new IOException("Broken recording", e);
            }
            return new Contents(description, in.readAllBytes());
        }
    }

    /** Stops reading once more than the limit came out of the stream. */
    private static final class Limited extends InputStream {

        private final InputStream in;
        private long left;

        Limited(InputStream in, long limit) {
            this.in = in;
            this.left = limit;
        }

        @Override
        public int read() throws IOException {
            int value = in.read();
            if (value >= 0) {
                count(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = in.read(buffer, offset, length);
            if (read > 0) {
                count(read);
            }
            return read;
        }

        private void count(int bytes) throws IOException {
            left -= bytes;
            if (left < 0) {
                throw new IOException("The recording is too large once unpacked");
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
