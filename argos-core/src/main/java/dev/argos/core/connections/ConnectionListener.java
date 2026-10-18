package dev.argos.core.connections;

/** Gets to send its initial state to a server right after the {@link dev.argos.protocol.Welcome}. */
public interface ConnectionListener {

    void onConnected(Connection connection);
}
