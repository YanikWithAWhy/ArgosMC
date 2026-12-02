package dev.argos.core.cases;

public enum CaseStatus {
    NEW,
    IN_PROGRESS,
    /** Waiting for something, e.g. more evidence or the player's statement. */
    WAITING,
    /**
     * A verdict that bans permanently waits for a second person. The case is unassigned until someone who may approve it
     * takes it and reviews the verdict.
     */
    APPROVAL,
    CLOSED
}
