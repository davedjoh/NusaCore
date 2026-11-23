package com.dave.nusacore.core.revival;

import java.util.Objects;

/**
 * Whether one revival may proceed, decided from a price and a balance.
 *
 * <p>Pure on purpose: the mixin that guards the third-party revive button asks this, and a unit test asks exactly the
 * same thing. Nothing here reads a wallet or a game object.
 */
public final class RevivalRules {

    private RevivalRules() {
    }

    /** The answer for one revival attempt. */
    public enum Decision {
        /** The revival may proceed and is charged. */
        ALLOW,

        /** No price is configured, so the revival is free and passes through untouched. */
        FREE,

        /** The wallet cannot cover the price, so the revival is refused before anything happens. */
        INSUFFICIENT;

        /** True when the revival should not be blocked. */
        public boolean allowed() {
            return this != INSUFFICIENT;
        }

        /** True when this attempt should be charged. */
        public boolean charges() {
            return this == ALLOW;
        }
    }

    /**
     * Decides one revival.
     *
     * <p>A free policy answers {@link Decision#FREE} rather than {@link Decision#ALLOW}, so the caller never charges a
     * zero amount and never has to ask whether a charge happened.
     */
    public static Decision decide(RevivalPolicy policy, long balance) {
        Objects.requireNonNull(policy, "policy");
        if (policy.free()) {
            return Decision.FREE;
        }
        if (balance < policy.revivalPrice()) {
            return Decision.INSUFFICIENT;
        }
        return Decision.ALLOW;
    }
}
