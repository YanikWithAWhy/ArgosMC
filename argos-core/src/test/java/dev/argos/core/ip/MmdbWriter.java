package dev.argos.core.ip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes small MaxMind DB files for tests, in the MaxMind DB format 2.0: IPv4 only, 24-bit records, networks that do
 * not overlap. Strings, booleans, maps, lists, {@code Integer} (uint16), {@code Long} (uint32) and
 * {@code BigInteger} (uint64) values.
 */
final class MmdbWriter {

    private final String type;
    private final Map<String, Map<String, Object>> networks = new LinkedHashMap<>();

    MmdbWriter(String type) {
        this.type = type;
    }

    /** @param cidr e.g. {@code 1.2.3.0/24} */
    MmdbWriter add(String cidr, Map<String, Object> data) {
        networks.put(cidr, data);
        return this;
    }

    void write(Path file) throws IOException {
        Files.write(file, bytes());
    }

    byte[] bytes() throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        Node root = new Node();
        List<Node> nodes = new ArrayList<>(List.of(root));
        for (Map.Entry<String, Map<String, Object>> network : networks.entrySet()) {
            String[] parts = network.getKey().split("/");
            byte[] address = InetAddress.getByName(parts[0]).getAddress();
            int bits = ((address[0] & 0xff) << 24) | ((address[1] & 0xff) << 16) | ((address[2] & 0xff) << 8)
                    | (address[3] & 0xff);
            int length = Integer.parseInt(parts[1]);
            int offset = data.size();
            encode(data, network.getValue());
            Node node = root;
            for (int i = 0; i < length; i++) {
                int bit = (bits >>> (31 - i)) & 1;
                if (i == length - 1) {
                    node.side[bit] = offset;
                } else {
                    if (!(node.side[bit] instanceof Node)) {
                        Node child = new Node();
                        nodes.add(child);
                        node.side[bit] = child;
                    }
                    node = (Node) node.side[bit];
                }
            }
        }
        int count = nodes.size();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Node node : nodes) {
            for (Object side : node.side) {
                long record = side == null ? count : side instanceof Node child ? nodes.indexOf(child)
                        : count + 16L + (Integer) side;
                out.write((int) (record >>> 16));
                out.write((int) (record >>> 8));
                out.write((int) record);
            }
        }
        out.write(new byte[16]);
        out.writeBytes(data.toByteArray());
        out.writeBytes(new byte[] {(byte) 0xAB, (byte) 0xCD, (byte) 0xEF});
        out.writeBytes("MaxMind.com".getBytes(StandardCharsets.US_ASCII));
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("node_count", (long) count);
        metadata.put("record_size", 24);
        metadata.put("ip_version", 4);
        metadata.put("database_type", type);
        metadata.put("languages", List.of("en"));
        metadata.put("binary_format_major_version", 2);
        metadata.put("binary_format_minor_version", 0);
        metadata.put("build_epoch", BigInteger.valueOf(1_762_000_000L));
        metadata.put("description", Map.of("en", "Argos test database"));
        encode(out, metadata);
        return out.toByteArray();
    }

    private static final class Node {
        /** Per bit: a child {@link Node}, a data offset ({@code Integer}) or nothing. */
        final Object[] side = new Object[2];
    }

    private static void encode(ByteArrayOutputStream out, Object value) {
        switch (value) {
            case String text -> {
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                control(out, 2, bytes.length);
                out.writeBytes(bytes);
            }
            case Integer number -> unsigned(out, 5, number);
            case Long number -> unsigned(out, 6, number);
            case BigInteger number -> unsigned(out, 9, number.longValueExact());
            case Boolean flag -> control(out, 14, flag ? 1 : 0);
            case Map<?, ?> map -> {
                control(out, 7, map.size());
                map.forEach((key, entry) -> {
                    encode(out, key);
                    encode(out, entry);
                });
            }
            case List<?> list -> {
                control(out, 11, list.size());
                list.forEach(entry -> encode(out, entry));
            }
            default -> throw new IllegalArgumentException("Cannot write " + value.getClass());
        }
    }

    private static void unsigned(ByteArrayOutputStream out, int type, long value) {
        byte[] bytes = BigInteger.valueOf(value).toByteArray();
        int skip = bytes[0] == 0 ? 1 : 0;
        int length = value == 0 ? 0 : bytes.length - skip;
        control(out, type, length);
        out.write(bytes, skip, length);
    }

    /** The control byte: type and size, with the extended type and the longer size after it where needed. */
    private static void control(ByteArrayOutputStream out, int type, int size) {
        if (size >= 285) {
            throw new IllegalArgumentException("The test writer only writes sizes below 285");
        }
        int sizeBits = Math.min(size, 29);
        if (type <= 7) {
            out.write((type << 5) | sizeBits);
        } else {
            out.write(sizeBits);
            out.write(type - 7);
        }
        if (size >= 29) {
            out.write(size - 29);
        }
    }
}
