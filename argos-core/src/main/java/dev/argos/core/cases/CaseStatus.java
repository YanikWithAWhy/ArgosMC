package dev.argos.core.cases;

public enum CaseStatus {
    NEW,
    IN_PROGRESS,
    /** Waiting for something, e.g. more evidence or the player's statement. */
    WAITING,
    CLOSED
}
