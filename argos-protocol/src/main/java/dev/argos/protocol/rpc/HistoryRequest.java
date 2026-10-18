package dev.argos.protocol.rpc;

import java.util.UUID;

public record HistoryRequest(UUID actor, String target) {
}
