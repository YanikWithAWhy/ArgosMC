package dev.argos.protocol;

/** Confirms that the Core stored the {@link EventBatch} with this sequence number. */
public record Ack(long sequence) implements Message {
}
