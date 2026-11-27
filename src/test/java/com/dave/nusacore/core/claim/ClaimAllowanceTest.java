package com.dave.nusacore.core.claim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The claim price arithmetic, as pure functions. */
class ClaimAllowanceTest {

    @Test
    void aClaimInsideTheFreeAllowanceCostsNothing() {
        ClaimAllowance allowance = new ClaimAllowance(256, 5);

        assertEquals(0, allowance.chargeableBlocks(0, 256));
        assertEquals(0, allowance.priceOf(0, 256));
        assertEquals(0, allowance.priceOf(100, 156), "the remaining 156 blocks are still free");
    }

    @Test
    void theAllowanceIsSharedAcrossClaimsRatherThanGrantedPerClaim() {
        ClaimAllowance allowance = new ClaimAllowance(256, 5);

        // Three claims of 100 blocks: the third crosses the budget by 44 blocks.
        assertEquals(0, allowance.priceOf(0, 100));
        assertEquals(0, allowance.priceOf(100, 100));
        assertEquals(44 * 5, allowance.priceOf(200, 100));
    }

    @Test
    void aClaimThatStartsPastTheAllowanceIsPaidInFull() {
        ClaimAllowance allowance = new ClaimAllowance(256, 5);

        assertEquals(100 * 5, allowance.priceOf(256, 100));
        assertEquals(1000 * 5, allowance.priceOf(5000, 1000), "there is no ceiling, only a price");
    }

    @Test
    void aClaimLargerThanTheWholeAllowancePaysForItsExcess() {
        ClaimAllowance allowance = new ClaimAllowance(256, 5);

        assertEquals((1024 - 256) * 5, allowance.priceOf(0, 1024));
    }

    @Test
    void aZeroPriceMakesEveryBlockFree() {
        ClaimAllowance allowance = new ClaimAllowance(256, 0);

        assertEquals(0, allowance.priceOf(0, 100_000));
    }

    @Test
    void outOfRangeValuesAreRefusedRatherThanClamped() {
        assertThrows(IllegalArgumentException.class, () -> new ClaimAllowance(-1, 5));
        assertThrows(IllegalArgumentException.class, () -> new ClaimAllowance(256, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new ClaimAllowance(ClaimAllowance.MAX_FREE_BLOCKS + 1, 5));
    }

    @Test
    void anIncompleteConfigDisablesClaiming() {
        assertFalse(ClaimConfig.parse("{}").complete());
        assertFalse(ClaimConfig.parse("{\"freeBlocks\": 256}").complete(),
                "a free allowance without a price would give land away");
        assertFalse(ClaimConfig.parse("{\"pricePerBlock\": 5}").complete());

        ClaimConfig complete = ClaimConfig.parse("{\"freeBlocks\": 256, \"pricePerBlock\": 5}");
        assertTrue(complete.complete());
        assertEquals(256, complete.allowance().orElseThrow().freeBlocks());
        assertEquals(5, complete.allowance().orElseThrow().pricePerBlock());
    }
}
