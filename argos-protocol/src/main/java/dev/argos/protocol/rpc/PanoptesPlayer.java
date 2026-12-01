package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * What Panoptes' rules need to know about a player from the rest of the network. The Core sends it with
 * {@code facts} when the player joins a game server, and with a single hit whenever another server counted one, so
 * a rule's count follows the player.
 *
 * @param facts what the Core knows about the player; {@code null} when only hits are sent
 * @param hits the hits that may still count, in any order
 */
public record PanoptesPlayer(UUID player, Facts facts, List<Hit> hits) {

    public PanoptesPlayer {
        hits = hits == null ? List.of() : List.copyOf(hits);
    }

    /**
     * @param rule the rule's id
     * @param at when, in epoch milliseconds
     * @param reset whether the count of the rule started over here
     * @param detail the trigger's detail, for counts of the same detail; {@code null} if it had none
     */
    public record Hit(long rule, long at, boolean reset, String detail) {

        public Hit(long rule, long at, boolean reset) {
            this(rule, at, reset, null);
        }
    }

    /**
     * @param playtimeMinutes in the whole network
     * @param firstSeen epoch milliseconds
     * @param punishments when the player's punishments of the last year began, epoch milliseconds; revoked ones
     *     not included
     * @param openCases cases about the player that are not closed
     * @param bannedLinks accounts that are banned now and played from the same internet connection, strongly
     *     linked; 0 from a Core that does not know links
     */
    public record Facts(long playtimeMinutes, long firstSeen, List<Long> punishments, int openCases, int bannedLinks) {

        public Facts {
            punishments = punishments == null ? List.of() : List.copyOf(punishments);
        }
    }
}
