package dev.argos.protocol.rpc;

import java.util.UUID;

/**
 * @param enable {@code true} to switch the emergency mode on, {@code false} to end it, {@code null} to only ask
 * @param justification required when switching it on
 */
public record EmergencyRequest(UUID actor, Boolean enable, String justification) {
}
