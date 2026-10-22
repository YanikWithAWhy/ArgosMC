package dev.argos.protocol.rpc;

/** @param confirmed {@code false} if the number was wrong; the login attempt is then cancelled */
public record ConsoleConfirmResult(boolean confirmed) {
}
