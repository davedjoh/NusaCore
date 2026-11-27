package com.dave.nusacore.server.protection;

import com.dave.nusacore.core.claim.ClaimKey;

import java.util.Objects;
import java.util.Set;

/**
 * The claims that tax has suspended, as the last committed answer.
 *
 * <p>GQ-047: a claim whose asset tax is still in arrears after grace stops accepting interaction but may still be
 * walked through, and only an authorised administrator may act inside it. This holder is how that decision reaches
 * protection, which otherwise knows nothing about money.
 *
 * <p>The set is derived from committed invoice rows, never stored as a flag, so a server that was stopped for a month
 * comes back with the correct answer. It is replaced wholesale on every publish, so a reader either sees the previous
 * set or the next one.
 *
 * <p>Protection is separate from this: a suspended claim is denied for everyone without the bypass node, including
 * the owner and anyone trusted. That is the intended reading of GQ-047 and is why the check sits before the owner
 * comparison rather than after it.
 */
public final class SuspensionRuntime {
    private static volatile Set<ClaimKey> suspended = Set.of();

    private SuspensionRuntime() {
    }

    /** Replaces the suspended set with the latest committed answer. */
    public static void publish(Set<ClaimKey> keys) {
        Objects.requireNonNull(keys, "keys");
        suspended = Set.copyOf(keys);
    }

    /** True when this claim is suspended. */
    public static boolean isSuspended(ClaimKey key) {
        if (key == null) return false;
        // The suspension set is rebuilt from tax invoice keys, which are chunk-based. Comparing by overlap means a
        // rectangle claim is suspended when any invoice on its land is overdue, whatever its exact bounds.
        for (ClaimKey suspendedKey : suspended) {
            if (suspendedKey.overlaps(key)) return true;
        }
        return false;
    }

    /** The current set, for diagnostics and tests. */
    public static Set<ClaimKey> suspended() {
        return suspended;
    }

    /** Drops every suspension, for a stop or a storage failure. */
    public static void clear() {
        suspended = Set.of();
    }
}
