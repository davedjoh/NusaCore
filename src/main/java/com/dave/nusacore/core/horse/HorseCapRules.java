package com.dave.nusacore.core.horse;

import java.util.Objects;

/**
 * Whether one player may take on another horse, decided from a cap and a count.
 *
 * <p>Pure on purpose: the mixin that guards ownership assignment asks this, and a unit test asks exactly the same thing.
 * Nothing here reads a roster or a game object.
 */
public final class HorseCapRules {

    private HorseCapRules() {
    }

    /** The answer for one attempt to take on a horse. */
    public enum Decision {
        /** There is room. */
        ALLOW,

        /** No cap is configured, so the attempt passes through untouched. */
        UNCAPPED,

        /** The player already holds the maximum. */
        FULL;

        /** True when the attempt should not be blocked. */
        public boolean allowed() {
            return this != FULL;
        }
    }

    /**
     * Decides one attempt.
     *
     * <p>An uncapped policy answers {@link Decision#UNCAPPED} rather than {@link Decision#ALLOW}, so a caller can tell
     * "there is room" from "nobody is counting", and never has to ask whether a count was even meaningful.
     */
    public static Decision decide(HorseCapPolicy policy, int alreadyOwned) {
        Objects.requireNonNull(policy, "policy");
        if (!policy.capped()) {
            return Decision.UNCAPPED;
        }
        return policy.withinCap(alreadyOwned) ? Decision.ALLOW : Decision.FULL;
    }
}
