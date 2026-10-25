package dev.argos.agent.anticheat;

/**
 * Autoclickers, from the arm swings of left clicks counted per client tick. Swings while breaking a block or right
 * after placing one are not clicks of their own and do not count. Confined to the player's packet thread.
 *
 * <ul>
 *   <li>AutoClickerCps: more clicks in a second than {@code max-cps}.</li>
 *   <li>AutoClickerPattern: a long run of clicks all the same number of ticks apart. Even a very steady person
 *       varies by a tick now and then.</li>
 * </ul>
 */
final class ClickChecks {

    static final int MAX_CPS = 22;
    static final int PATTERN_CLICKS = 40;
    /** A pause longer than this starts a new run. */
    static final int MAX_GAP_TICKS = 5;
    private static final int TICKS_PER_SECOND = 20;

    private final Flagger flagger;
    private final CheckConfig config;
    private final int[] perTick = new int[TICKS_PER_SECOND];
    private int tickIndex;
    private int swingsThisTick;
    private boolean otherUseThisTick;
    private boolean digging;

    private int ticksSinceClick = -1;
    private int runLength;
    private int runGap = -1;

    ClickChecks(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    void swing() {
        swingsThisTick++;
    }

    /** A placement, use or interaction, which swings the arm as well. */
    void used() {
        otherUseThisTick = true;
    }

    void digging(boolean digging) {
        this.digging = digging;
        if (digging) {
            otherUseThisTick = true;
        }
    }

    void tickEnd() {
        int clicks = digging || otherUseThisTick ? 0 : swingsThisTick;
        if (swingsThisTick == 0) {
            // Breaking swings the arm every tick; blocks that break at once are never reported as finished.
            digging = false;
        }
        swingsThisTick = 0;
        otherUseThisTick = false;

        perTick[tickIndex] = clicks;
        tickIndex = (tickIndex + 1) % TICKS_PER_SECOND;
        if (tickIndex == 0) {
            int second = 0;
            for (int count : perTick) {
                second += count;
            }
            int max = (int) config.settings(Check.AUTO_CLICKER_CPS).option("max-cps", MAX_CPS);
            if (second > max && config.active(Check.AUTO_CLICKER_CPS)) {
                int cps = second;
                flagger.flag(Check.AUTO_CLICKER_CPS, 1, () -> cps + " clicks in one second");
            }
        }

        if (ticksSinceClick >= 0) {
            ticksSinceClick++;
        }
        for (int i = 0; i < clicks; i++) {
            click(i == 0 ? ticksSinceClick : 0);
            ticksSinceClick = 0;
        }
    }

    /** @param gap ticks since the last click, -1 for the first */
    private void click(int gap) {
        if (gap < 0 || gap > MAX_GAP_TICKS || gap != runGap) {
            runGap = gap < 0 || gap > MAX_GAP_TICKS ? -1 : gap;
            runLength = 1;
            return;
        }
        runLength++;
        if (runLength >= PATTERN_CLICKS) {
            int length = runLength;
            int ticks = runGap;
            runLength = 0;
            runGap = -1;
            if (config.active(Check.AUTO_CLICKER_PATTERN)) {
                flagger.flag(Check.AUTO_CLICKER_PATTERN, 1, () -> length + " clicks exactly " + ticks * 50
                        + " ms apart");
            }
        }
    }
}
