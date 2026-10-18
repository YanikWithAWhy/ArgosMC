package dev.argos.protocol.rpc;

import java.util.UUID;

public record GotoRequest(UUID actor, String target) {
}
