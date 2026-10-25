package dev.argos.loadtest;

import java.util.Arrays;

/** Collects durations in milliseconds and reports percentiles. Thread-safe. */
final class Latencies {

    private long[] values = new long[1024];
    private int size;

    synchronized void add(long millis) {
        if (size == values.length) {
            values = Arrays.copyOf(values, size * 2);
        }
        values[size++] = millis;
    }

    /** The collected values, sorted, and starts over. */
    synchronized Summary drain() {
        long[] sorted = Arrays.copyOf(values, size);
        size = 0;
        Arrays.sort(sorted);
        return new Summary(sorted);
    }

    record Summary(long[] sorted) {

        int count() {
            return sorted.length;
        }

        /** @return -1 without values */
        long percentile(double share) {
            if (sorted.length == 0) {
                return -1;
            }
            int index = (int) Math.ceil(share * sorted.length) - 1;
            return sorted[Math.clamp(index, 0, sorted.length - 1)];
        }

        long max() {
            return sorted.length == 0 ? -1 : sorted[sorted.length - 1];
        }
    }
}
