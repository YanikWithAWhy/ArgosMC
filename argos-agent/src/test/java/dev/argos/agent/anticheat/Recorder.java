package dev.argos.agent.anticheat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Remembers the flags of a check under test. */
final class Recorder implements Flagger {

    final List<Check> checks = new ArrayList<>();
    final List<String> details = new ArrayList<>();

    @Override
    public void flag(Check check, double amount, Supplier<String> details) {
        checks.add(check);
        this.details.add(details.get());
    }

    long count(Check check) {
        return checks.stream().filter(check::equals).count();
    }
}
