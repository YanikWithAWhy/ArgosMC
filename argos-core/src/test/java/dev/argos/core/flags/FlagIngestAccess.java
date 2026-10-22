package dev.argos.core.flags;

/** Opens the scoring rules of {@link FlagIngest} to tests in other packages. */
public final class FlagIngestAccess {

    private FlagIngestAccess() {
    }

    public static int severity(int count) {
        return FlagIngest.severity(count);
    }

    public static double confidence(String source, boolean experimental) {
        return FlagIngest.confidence(source, experimental);
    }
}
