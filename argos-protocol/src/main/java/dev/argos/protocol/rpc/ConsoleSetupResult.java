package dev.argos.protocol.rpc;

/**
 * @param url one-time link, only for the player who asked
 * @param expiresAt epoch milliseconds
 */
public record ConsoleSetupResult(String url, long expiresAt) {
}
