package dev.argos.core;

import dev.argos.common.ArgosLogger;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class RecordingLogger implements ArgosLogger {

    private final List<String> warnings = new CopyOnWriteArrayList<>();

    @Override
    public void info(String message) {
    }

    @Override
    public void warn(String message) {
        warnings.add(message);
    }

    @Override
    public void error(String message, Throwable error) {
        warnings.add(message + ": " + error);
    }

    public boolean warned(String fragment) {
        return warnings.stream().anyMatch(warning -> warning.contains(fragment));
    }
}
