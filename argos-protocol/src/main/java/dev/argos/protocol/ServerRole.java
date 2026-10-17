package dev.argos.protocol;

/** What kind of server is talking to the Core. */
public enum ServerRole {

    /** Plugin on a Spigot or Paper server. */
    AGENT,

    /** Plugin on a Velocity or BungeeCord proxy. */
    GATEWAY
}
