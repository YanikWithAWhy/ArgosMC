package dev.argos.protocol.rpc;

import java.util.UUID;

/**
 * Something that happened in the Core that Panoptes' rules may react to, sent to every Agent; the one the player is
 * on runs the rules.
 *
 * @param trigger e.g. {@link PanoptesRules#REPORT}
 * @param detail e.g. the category of a report
 */
public record PanoptesTrigger(UUID player, String trigger, String detail) {
}
