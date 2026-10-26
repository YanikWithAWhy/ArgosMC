package dev.argos.agent.anticheat;

import java.util.HashSet;
import java.util.Set;

/**
 * MultiAura and NoSwing, from what a client does within one of its ticks.
 *
 * <ul>
 *   <li>MultiAura: the vanilla client attacks what its crosshair pointed at when the tick began, so all attacks of
 *       one tick go to the same target. Only judged for clients that end each tick with a packet (1.21.2 and
 *       later); for older ones the ticks cannot be told apart while they stand still.</li>
 *   <li>NoSwing: every attack of a vanilla client comes with an arm swing in the same tick.</li>
 * </ul>
 *
 * <p>Confined to the player's packet thread.
 */
final class AuraChecks {

    private final Flagger flagger;
    private final CheckConfig config;
    private final Set<Integer> targets = new HashSet<>();
    private int attacks;
    private boolean swung;

    AuraChecks(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    void attack(int target) {
        attacks++;
        targets.add(target);
    }

    void swing() {
        swung = true;
    }

    /** @param exactTicks whether the client marks the end of every tick */
    void tickEnd(boolean exactTicks) {
        if (attacks > 0) {
            int count = targets.size();
            if (exactTicks && count > 1 && config.active(Check.MULTI_AURA)) {
                flagger.flag(Check.MULTI_AURA, count - 1, () -> count + " targets in one tick");
            }
            if (!swung && config.active(Check.NO_SWING)) {
                int hits = attacks;
                flagger.flag(Check.NO_SWING, 1, () -> hits + (hits == 1 ? " attack" : " attacks") + " without a swing");
            }
        }
        attacks = 0;
        swung = false;
        targets.clear();
    }
}
