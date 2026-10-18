package dev.argos.protocol;

/** Staff roles, lowest first. Every role may do everything the roles below it may do. */
public enum StaffRole {

    /** Reads cases and player files, changes nothing. */
    SUPPORTER,
    MODERATOR,
    SENIOR_MODERATOR,
    ADMIN,
    /** Owner and lead developer: manages servers, roles and Console access. */
    SENIOR_ADMIN;

    public boolean atLeast(StaffRole other) {
        return compareTo(other) >= 0;
    }
}
