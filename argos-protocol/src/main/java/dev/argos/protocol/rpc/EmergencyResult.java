package dev.argos.protocol.rpc;

/**
 * @param until epoch milliseconds when the emergency mode ends by itself, {@code null} while it is off
 * @param enabledBy name of whoever switched it on
 */
public record EmergencyResult(boolean active, Long until, String enabledBy) {
}
