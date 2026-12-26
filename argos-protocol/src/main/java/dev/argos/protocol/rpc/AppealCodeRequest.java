package dev.argos.protocol.rpc;

import java.util.UUID;

/**
 * @param player who sees the code on their ban screen; their login was checked with Mojang, or Xbox for Bedrock
 * @param code a {@link dev.argos.protocol.AppealCode}
 */
public record AppealCodeRequest(UUID player, String code) {
}
