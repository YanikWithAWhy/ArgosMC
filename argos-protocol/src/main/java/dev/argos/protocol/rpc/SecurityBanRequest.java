package dev.argos.protocol.rpc;

import java.util.UUID;

public record SecurityBanRequest(UUID actor, String target, String justification) {
}
