package dev.argos.gateway.velocity;

import dev.argos.common.ArgosLogger;
import org.slf4j.Logger;

record Slf4jLogger(Logger delegate) implements ArgosLogger {

    @Override
    public void info(String message) {
        delegate.info(message);
    }

    @Override
    public void warn(String message) {
        delegate.warn(message);
    }

    @Override
    public void error(String message, Throwable error) {
        delegate.error(message, error);
    }
}
