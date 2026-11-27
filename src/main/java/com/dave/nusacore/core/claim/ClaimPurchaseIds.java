package com.dave.nusacore.core.claim;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Deterministic ledger operation ids for claim purchases.
 *
 * <p>The id is derived from the step, the player and the claim key, so a request that is retried after a timeout is
 * answered from the ledger instead of moving Scrip again. A charge and its refund therefore have different ids, and
 * two claims by the same player never share one.
 */
final class ClaimPurchaseIds {
    private ClaimPurchaseIds() {
    }

    static UUID of(String step, UUID player, ClaimKey key) {
        String seed = "nusacore-claim:" + step + ":" + player + ":" + key;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }
}
