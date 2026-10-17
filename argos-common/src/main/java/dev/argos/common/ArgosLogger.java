package dev.argos.common;

/** Minimal logging facade, so shared code works with the logger of every platform. */
public interface ArgosLogger {

    void info(String message);

    void warn(String message);

    void error(String message, Throwable error);
}
