package dev.argos.core.staff;

/**
 * How the rank of the one who acts compares with the rank of the other one involved: the issuer of a punishment, the
 * one who decided a verdict, the staff member a case goes to. The owner role is above every rank.
 */
public enum RankRule {

    /** Only above the other's rank. */
    HIGHER,
    /** The same rank or above. */
    SAME_OR_HIGHER,
    /** Whatever the ranks. */
    ANY,
    /** Never, whatever the ranks; only offered where nobody at all is a choice, such as punishing staff. */
    NONE;

    public boolean allows(int actorRank, int otherRank) {
        return switch (this) {
            case HIGHER -> actorRank > otherRank;
            case SAME_OR_HIGHER -> actorRank >= otherRank;
            case ANY -> true;
            case NONE -> false;
        };
    }

    public boolean allows(Role actor, Role other) {
        return allows(actor.effectiveRank(), other.effectiveRank());
    }

    /** "a higher rank", "the same or a higher rank", "any rank", for messages. */
    public String phrase() {
        return switch (this) {
            case HIGHER -> "a higher rank";
            case SAME_OR_HIGHER -> "the same or a higher rank";
            case ANY -> "any rank";
            case NONE -> "nobody";
        };
    }
}
