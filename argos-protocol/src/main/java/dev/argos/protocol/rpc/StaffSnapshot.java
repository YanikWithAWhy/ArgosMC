package dev.argos.protocol.rpc;

import java.util.List;

public record StaffSnapshot(List<StaffMember> staff) {

    public StaffSnapshot {
        staff = List.copyOf(staff);
    }
}
