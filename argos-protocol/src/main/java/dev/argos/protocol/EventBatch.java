package dev.argos.protocol;

import java.util.List;

/**
 * Events sent together. The Core confirms every batch with an {@link Ack} carrying the same sequence number;
 * unconfirmed batches are sent again after a reconnect.
 */
public record EventBatch(long sequence, List<Event> events) implements Message {

    public EventBatch {
        events = List.copyOf(events);
    }
}
