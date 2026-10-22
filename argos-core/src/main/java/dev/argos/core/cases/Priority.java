package dev.argos.core.cases;

/** Buckets of risk plus urgency, P1 first. */
public enum Priority {
    P1,
    P2,
    P3,
    P4;

    public static Priority of(int score) {
        if (score >= 80) {
            return P1;
        }
        if (score >= 50) {
            return P2;
        }
        return score >= 20 ? P3 : P4;
    }
}
