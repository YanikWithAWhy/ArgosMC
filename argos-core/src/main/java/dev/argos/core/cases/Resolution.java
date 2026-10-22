package dev.argos.core.cases;

/** The verdict of a case. */
public enum Resolution {
    /** The player broke the rules; the verdict names the reasons from the catalogue. */
    JUSTIFIED,
    UNJUSTIFIED,
    /** Not enough evidence either way. */
    UNCLEAR
}
