package dev.argos.protocol.rpc;

import java.util.List;

public record PunishResult(List<PunishmentInfo> punishments) {

    public PunishResult {
        punishments = List.copyOf(punishments);
    }
}
