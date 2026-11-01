package dev.argos.protocol.replay;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The terrain of a recording: chunk columns, each from a lowest block up, as runs of block states. Air above the
 * ground and the stone below it shrink to a few runs, so a corridor along an Elytra flight stays small.
 */
public final class TerrainCodec {

    public static final int MAX_COLUMNS = 2048;
    public static final int MAX_HEIGHT = 4096;
    public static final int MAX_PALETTE = 4096;
    private static final int MAX_STATE_LENGTH = 1024;

    private TerrainCodec() {
    }

    /** Called with each block of a column, in the order y, then z, then x. */
    @FunctionalInterface
    public interface BlockVisitor {
        void block(int x, int y, int z, int paletteIndex);
    }

    /**
     * @param palette block states as {@code BlockData#getAsString} writes them
     * @param runs pairs of a run length and the palette index of that run
     */
    public record Column(int chunkX, int chunkZ, int minY, int height, List<String> palette, int[] runs) {

        public Column {
            palette = List.copyOf(palette);
        }

        public void forEach(BlockVisitor visitor) {
            int position = 0;
            for (int i = 0; i < runs.length; i += 2) {
                int index = runs[i + 1];
                for (int end = position + runs[i]; position < end; position++) {
                    visitor.block(position & 15, minY + (position >> 8), (position >> 4) & 15, index);
                }
            }
        }
    }

    /** Collects a column block by block, in the order {@link Column#forEach} walks it. */
    public static final class ColumnBuilder {

        private final int chunkX;
        private final int chunkZ;
        private final int minY;
        private final int height;
        private int[] runs = new int[64];
        private int size;
        private int current = -1;
        private int length;

        public ColumnBuilder(int chunkX, int chunkZ, int minY, int height) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.minY = minY;
            this.height = height;
        }

        public void next(int paletteIndex) {
            if (paletteIndex == current) {
                length++;
                return;
            }
            flush();
            current = paletteIndex;
            length = 1;
        }

        public Column build(List<String> palette) {
            flush();
            return new Column(chunkX, chunkZ, minY, height, palette, Arrays.copyOf(runs, size));
        }

        private void flush() {
            if (length == 0) {
                return;
            }
            if (size + 2 > runs.length) {
                runs = Arrays.copyOf(runs, runs.length * 2);
            }
            runs[size++] = length;
            runs[size++] = current;
            length = 0;
        }
    }

    public static byte[] encode(List<Column> columns) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarInt(out, columns.size());
        for (Column column : columns) {
            writeVarInt(out, zigzag(column.chunkX()));
            writeVarInt(out, zigzag(column.chunkZ()));
            writeVarInt(out, zigzag(column.minY()));
            writeVarInt(out, column.height());
            writeVarInt(out, column.palette().size());
            for (String state : column.palette()) {
                byte[] bytes = state.getBytes(StandardCharsets.UTF_8);
                writeVarInt(out, bytes.length);
                out.write(bytes, 0, bytes.length);
            }
            writeVarInt(out, column.runs().length / 2);
            for (int run : column.runs()) {
                writeVarInt(out, run);
            }
        }
        return out.toByteArray();
    }

    /** @throws IOException if the data is broken or beyond the limits */
    public static List<Column> decode(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = readVarInt(in);
        if (count < 0 || count > MAX_COLUMNS) {
            throw new IOException("Too many terrain columns: " + count);
        }
        List<Column> columns = new ArrayList<>(count);
        for (int c = 0; c < count; c++) {
            int chunkX = unzigzag(readVarInt(in));
            int chunkZ = unzigzag(readVarInt(in));
            int minY = unzigzag(readVarInt(in));
            int height = readVarInt(in);
            if (height < 1 || height > MAX_HEIGHT) {
                throw new IOException("Broken terrain column height " + height);
            }
            int paletteSize = readVarInt(in);
            if (paletteSize < 1 || paletteSize > MAX_PALETTE) {
                throw new IOException("Broken terrain palette");
            }
            List<String> palette = new ArrayList<>(paletteSize);
            for (int i = 0; i < paletteSize; i++) {
                int length = readVarInt(in);
                if (length < 1 || length > MAX_STATE_LENGTH) {
                    throw new IOException("Broken block state");
                }
                palette.add(new String(in.readNBytes(length), StandardCharsets.UTF_8));
            }
            int runCount = readVarInt(in);
            long blocks = 256L * height;
            if (runCount < 1 || runCount > blocks) {
                throw new IOException("Broken terrain runs");
            }
            int[] runs = new int[runCount * 2];
            long total = 0;
            for (int i = 0; i < runs.length; i += 2) {
                runs[i] = readVarInt(in);
                runs[i + 1] = readVarInt(in);
                if (runs[i] < 1 || runs[i + 1] < 0 || runs[i + 1] >= paletteSize) {
                    throw new IOException("Broken terrain run");
                }
                total += runs[i];
            }
            if (total != blocks) {
                throw new IOException("Terrain column " + chunkX + "," + chunkZ + " has " + total + " blocks, not "
                        + blocks);
            }
            columns.add(new Column(chunkX, chunkZ, minY, height, palette, runs));
        }
        return columns;
    }

    private static int zigzag(int value) {
        return (value << 1) ^ (value >> 31);
    }

    private static int unzigzag(int value) {
        return (value >>> 1) ^ -(value & 1);
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException("Terrain data ends early");
            }
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("Broken number in terrain data");
    }
}
