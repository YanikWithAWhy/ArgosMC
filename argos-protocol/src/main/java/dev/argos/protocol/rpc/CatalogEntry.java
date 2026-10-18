package dev.argos.protocol.rpc;

/** @param kind {@code BAN}, {@code MUTE} or {@code WARN} */
public record CatalogEntry(String code, String name, String kind) {
}
