package dev.argos.core.cases;

/** What opened a case. */
public enum CaseOrigin {
    REPORT,
    /** Argos itself, after anticheat flags pushed the risk over the threshold. */
    FLAGS,
    SECURITY_BAN,
    /** A staff member in the Console. */
    STAFF,
    /** Panoptes, the automatic rules for what players write; opened and closed with its verdict at once. */
    PANOPTES
}
