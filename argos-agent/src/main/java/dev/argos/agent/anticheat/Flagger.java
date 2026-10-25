package dev.argos.agent.anticheat;

import java.util.function.Supplier;

/** Where a check reports a violation of one player. */
@FunctionalInterface
public interface Flagger {

    /**
     * @param amount how much the violation level rises, usually 1
     * @param details what was seen, e.g. {@code 3.42 blocks}; only built when it is kept
     */
    void flag(Check check, double amount, Supplier<String> details);
}
