package dev.argos.protocol.rpc;

/** @param validUntil when the code stops working, epoch milliseconds in the Core's time */
public record AppealCodeResult(long validUntil) {
}
