package dev.argos.common;

import java.util.logging.Level;
import java.util.logging.Logger;

/** {@link ArgosLogger} for platforms that log through {@code java.util.logging}, like Spigot and BungeeCord. */
public record JulLogger(Logger delegate) implements ArgosLogger {

    @Override
    public void info(String message) {
        delegate.info(message);
    }

    @Override
    public void warn(String message) {
        delegate.warning(message);
    }

    @Override
    public void error(String message, Throwable error) {
        delegate.log(Level.SEVERE, message, error);
    }
}
