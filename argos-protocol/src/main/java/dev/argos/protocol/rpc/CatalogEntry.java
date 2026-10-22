package dev.argos.protocol.rpc;

/** @param kind what a first offence brings: {@code BAN}, {@code MUTE} or {@code WARN}; later levels may differ */
public record CatalogEntry(String code, String name, String kind) {
}
