package dev.argos.protocol.rpc;

import java.util.List;

/** All punishments that are active right now and that servers enforce: bans of every kind and mutes. */
public record PunishmentSnapshot(List<PunishmentInfo> punishments) {

    public PunishmentSnapshot {
        punishments = List.copyOf(punishments);
    }
}
