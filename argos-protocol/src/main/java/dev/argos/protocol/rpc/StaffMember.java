package dev.argos.protocol.rpc;

import dev.argos.protocol.StaffRole;
import java.util.UUID;

public record StaffMember(UUID id, String name, StaffRole role) {
}
