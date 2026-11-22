package com.dave.nusacore.core.tax;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The asset ring (GQ-065, GQ-068) and its bounds.
 *
 * <p>These tests are the evidence for the one shape claim the design rests on: expensive at the centre, cheapest
 * across the residential belt, punishing beyond the frontier, with no discontinuity a player can stand on.
 */
class TaxPolicyTest {
    /** 1000 at the core, 200 across the belt, 5000 at the frontier, frontier at 2 km, clan 300. */
    private static final TaxPolicy POLICY = new TaxPolicy(1_000, 200, 5_000, 2, 300);

    @Test
    void theCoreIsFlatAndTheMostExpensivePartOfTheCurve() {
        assertEquals(1_000, POLICY.assetPriceAt(0));
        assertEquals(1_000, POLICY.assetPriceAt(1));
        assertEquals(1_000, POLICY.assetPriceAt(TaxPolicy.CORE_RADIUS));
    }

    @Test
    void thePriceFallsMonotonicallyFromTheCoreToTheBelt() {
        long previous = POLICY.assetPriceAt(TaxPolicy.CORE_RADIUS);
        for (long distance = TaxPolicy.CORE_RADIUS + 1; distance <= TaxPolicy.BELT_START; distance += 50) {
            long price = POLICY.assetPriceAt(distance);
            assertTrue(price <= previous, "price rose at " + distance + ": " + price + " > " + previous);
            previous = price;
        }
        assertEquals(200, POLICY.assetPriceAt(TaxPolicy.BELT_START),
                "the descent reaches the belt price at exactly 1 km");
    }

    @Test
    void theBeltIsFlatUntilTheFrontier() {
        long frontierStart = 2_000;
        for (long distance = TaxPolicy.BELT_START; distance <= frontierStart; distance += 100) {
            assertEquals(200, POLICY.assetPriceAt(distance), "belt price at " + distance);
        }
    }

    @Test
    void theFrontierRampsUpAndThenCaps() {
        long frontierStart = 2_000;
        long mid = frontierStart + TaxPolicy.FRONTIER_RAMP / 2;
        long atMid = POLICY.assetPriceAt(mid);
        assertTrue(atMid > 200 && atMid < 5_000, "mid-ramp should be between the belt and the cap, got " + atMid);
        assertEquals(5_000, POLICY.assetPriceAt(frontierStart + TaxPolicy.FRONTIER_RAMP));
        assertEquals(5_000, POLICY.assetPriceAt(50_000), "the cap holds however far out the claim is");
    }

    @Test
    void thereIsNoJumpAtEitherBoundary() {
        long beforeBelt = POLICY.assetPriceAt(TaxPolicy.BELT_START - 1);
        long atBelt = POLICY.assetPriceAt(TaxPolicy.BELT_START);
        assertTrue(Math.abs(beforeBelt - atBelt) <= 1, "belt boundary jumps: " + beforeBelt + " -> " + atBelt);

        long beforeFrontier = POLICY.assetPriceAt(2_000);
        long atFrontier = POLICY.assetPriceAt(2_001);
        assertTrue(Math.abs(beforeFrontier - atFrontier) <= 10,
                "frontier boundary jumps: " + beforeFrontier + " -> " + atFrontier);
    }

    @Test
    void aThreeKilometreFrontierMovesTheBeltWithoutChangingItsPrice() {
        TaxPolicy wide = new TaxPolicy(1_000, 200, 5_000, 3, 300);
        assertEquals(200, wide.assetPriceAt(2_500), "still belt inside a 3 km frontier");
        assertEquals(200, wide.assetPriceAt(3_000));
        assertTrue(wide.assetPriceAt(3_001) > 200, "the penalty starts after 3 km");
    }

    @Test
    void anInvertedTariffIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(200, 1_000, 5_000, 2, 300),
                "a belt pricier than the core inverts the ring");
        assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(1_000, 200, 100, 2, 300),
                "a frontier cheaper than the belt inverts the penalty");
        assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(1_000, 200, 5_000, 1, 300),
                "the frontier must be 2 or 3 km");
        assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(1_000, 200, 5_000, 4, 300));
        assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(-1, 200, 5_000, 2, 300));
    }

    @Test
    void anUnpricedPolicyIsUnconfigured() {
        assertTrue(TaxPolicy.none().unconfigured());
        assertFalse(POLICY.unconfigured());
        assertFalse(POLICY.priced() == false);
    }

    @Test
    void theClanPriceIsFlat() {
        assertEquals(300, POLICY.clanPrice());
    }
}
