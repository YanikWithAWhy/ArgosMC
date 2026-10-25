package dev.argos.agent.anticheat;

import java.util.UUID;
import java.util.function.Supplier;

/** What the checks need from the rest of the Agent. */
public interface AnticheatHost {

    /**
     * A violation, for the flag clusters sent to the Core. Called from packet threads and the main thread.
     *
     * @param level the check's violation level after it
     * @param ping milliseconds, {@code null} if unknown
     * @param silent the check is in silent mode
     */
    void flag(UUID playerId, String playerName, Check check, double level, Supplier<String> details, Integer ping,
            boolean silent);

    /** A violation level reached a threshold of the check's actions. Called on the main thread. */
    void act(UUID playerId, Check check, double level, CheckSettings.Action action);
}
