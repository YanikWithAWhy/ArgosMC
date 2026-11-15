package dev.argos.protocol.rpc;

import java.util.UUID;

/** Starts the replay the Agent prepared for this staff member with {@link BlackboxReplay}. */
public record BlackboxReplayStart(UUID viewer, long recording) {
}
