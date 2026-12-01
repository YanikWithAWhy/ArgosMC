package dev.argos.protocol.rpc;

import java.util.UUID;

/**
 * Plays a blackbox recording to a staff member in game.
 *
 * @param viewer the staff member who watches; the Agent does nothing unless they are on its server
 * @param recording the recording's id in the Core
 * @param player the recorded player
 * @param trigger {@code flag}, {@code report} or {@code panoptes}
 * @param detail the check or the report category
 * @param recordedAt epoch milliseconds of the flag or report
 * @param server where it was recorded
 * @param replay base64 of a {@link dev.argos.protocol.replay.ReplayPack}
 */
public record BlackboxReplay(UUID viewer, long recording, UUID player, String playerName, String trigger,
        String detail, long recordedAt, String server, String replay) {
}
