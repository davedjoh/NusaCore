package com.dave.nusacore.core.shop;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The bulk price rules of GQ-064, GQ-070 and GQ-074.
 *
 * <p>The numbers here are the agreed ones: a 16-unit threshold, 2% per unit above it, a 40% floor, and 1% recovery
 * per hour. A test that only checked "the total went down" would pass on arithmetic that is wrong by a factor, so each
 * case asserts an exact figure.
 */
class ShopPricingTest {
    private static final BulkPricing AGREED = new BulkPricing(16, 2, 40, 1);
    private static final ShopCatalog CATALOG = new ShopCatalog(Map.of(
            "minecraft:wheat", 100L,
            "minecraft:oak_log", 100L));

    private static long total(int count) {
        return ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", count, 0).orElseThrow().total();
    }

    @Test
    void aSaleAtOrBelowTheThresholdPaysFullPrice() {
        assertEquals(100L, total(1));
        assertEquals(1_600L, total(16), "16 units of 100 is 1600, with no penalty yet");
    }

    @Test
    void eachUnitAboveTheThresholdIsPaidTwoPercentLess() {
        // Units 1-16 at 100, unit 17 at 98.
        assertEquals(1_698L, total(17));
        // Unit 18 is 2% below unit 17's price.
        assertEquals(1_794L, total(18));
        // A full stack: 16 at 100, then 98 down to 42 for units 17-45, then the 40% floor for units 46-64.
        long stack = 1_600L + sumFrom(98, 2, 29) + 19L * 40L;
        assertEquals(stack, total(64));
        assertEquals(4_390L, stack, "the floor is what makes the tail of a full stack flat");
    }

    @Test
    void thePriceNeverFallsBelowTheFloor() {
        // From 40% the price is 40 for every further unit.
        SaleQuote quote = ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", 2_000, 0).orElseThrow();
        assertEquals(60, quote.penaltyAfter(), "the floor caps the penalty at 60 points");
        assertEquals(40, ShopPricing.unitPriceAt(100, 60, AGREED));
        assertEquals(40, ShopPricing.unitPriceAt(100, 99, AGREED), "a stored penalty above the floor still prices at it");
    }

    @Test
    void aPenaltyCarriesIntoTheNextSale() {
        SaleQuote first = ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", 32, 0).orElseThrow();
        assertEquals(32, first.penaltyAfter(), "16 units above the threshold at 2 points each");

        SaleQuote second = ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", 1, first.penaltyAfter()).orElseThrow();
        assertEquals(68L, second.total(), "one unit at 32% off 100");
        assertEquals(0, second.penaltyAfter() - 32, "one unit is at the threshold, so it adds nothing");
    }

    @Test
    void thePenaltyRecoversOnePointPerHour() {
        Instant sold = Instant.parse("2026-01-01T00:00:00Z");
        assertEquals(30, ShopPricing.penaltyAt(30, sold, sold, AGREED));
        assertEquals(30, ShopPricing.penaltyAt(30, sold, sold.plus(Duration.ofMinutes(59)), AGREED),
                "a partial hour has not recovered yet");
        assertEquals(29, ShopPricing.penaltyAt(30, sold, sold.plus(Duration.ofHours(1)), AGREED));
        assertEquals(0, ShopPricing.penaltyAt(30, sold, sold.plus(Duration.ofHours(30)), AGREED));
        assertEquals(0, ShopPricing.penaltyAt(30, sold, sold.plus(Duration.ofHours(500)), AGREED),
                "recovery stops at zero rather than going negative");
    }

    @Test
    void recoveryRunsWithoutTheSellerSellingAgain() {
        Instant sold = Instant.parse("2026-01-01T00:00:00Z");
        Instant muchLater = sold.plus(Duration.ofHours(10));
        // Nothing is written between the two readings; the penalty is derived from the stored instant.
        assertEquals(20, ShopPricing.penaltyAt(30, sold, muchLater, AGREED));
    }

    @Test
    void anItemTheShopDoesNotBuyHasNoQuote() {
        assertTrue(ShopPricing.quote(CATALOG, AGREED, "minecraft:diamond", 1, 0).isEmpty());
        assertFalse(CATALOG.buys("minecraft:diamond"));
        assertTrue(CATALOG.buys("minecraft:wheat"));
    }

    @Test
    void aDefaultPriceMakesEveryItemSellableAndTheNamedPriceStillWins() {
        ShopCatalog everything = new ShopCatalog(Map.of("minecraft:diamond", 25L), 1L);

        assertTrue(everything.buysEverything());
        assertTrue(everything.buys("minecraft:hay_block"), "an item nobody priced is still bought");
        assertEquals(1L, everything.price("minecraft:hay_block").orElseThrow());

        SaleQuote unnamed = ShopPricing.quote(everything, AGREED, "minecraft:hay_block", 1, 0).orElseThrow();
        assertEquals(1L, unnamed.total(), "the default is a floor, not a valuation");

        SaleQuote named = ShopPricing.quote(everything, AGREED, "minecraft:diamond", 1, 0).orElseThrow();
        assertEquals(25L, named.total(), "a named price always beats the default");
    }

    @Test
    void aDefaultPriceOfZeroLeavesTheShopBuyingOnlyNamedItems() {
        ShopCatalog named = new ShopCatalog(Map.of("minecraft:wheat", 1L), 0L);

        assertFalse(named.buysEverything());
        assertFalse(named.buys("minecraft:hay_block"));
        assertThrows(IllegalArgumentException.class, () -> new ShopCatalog(Map.of(), -1L));
    }

    @Test
    void theQuoteReportsWhatThePenaltyCost() {
        SaleQuote quote = ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", 64, 0).orElseThrow();
        assertEquals(6_400L, quote.undiscounted());
        assertEquals(quote.undiscounted() - quote.total(), quote.withheld());
        assertTrue(quote.withheld() > 0, "a bulk sale of 64 units is not paid at full price");
        assertTrue(quote.effectivePercent() < 100 && quote.effectivePercent() > 40);
    }

    @Test
    void aSaleMustBeBounded() {
        assertThrows(IllegalArgumentException.class,
                () -> ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> ShopPricing.quote(CATALOG, AGREED, "minecraft:wheat", BulkPricing.MAX_UNITS + 1, 0));
    }

    @Test
    void theConfigurationIsValidatedRatherThanGuessed() {
        assertThrows(IllegalArgumentException.class, () -> new BulkPricing(0, 2, 40, 1));
        assertThrows(IllegalArgumentException.class, () -> new BulkPricing(16, 0, 40, 1));
        assertThrows(IllegalArgumentException.class, () -> new BulkPricing(16, 2, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new BulkPricing(16, 2, 100, 1));
        assertThrows(IllegalArgumentException.class, () -> new BulkPricing(16, 2, 40, -1));
        assertThrows(IllegalArgumentException.class, () -> new ShopCatalog(Map.of("wheat", 3L)));
        assertThrows(IllegalArgumentException.class, () -> new ShopCatalog(Map.of("minecraft:wheat", 0L)));
    }

    @Test
    void aStackOfTheCheapestItemStillFallsInPrice() {
        // The bug this guards: flooring each unit at one Scrip turned the 40% floor into a 100% floor at a price of 1,
        // so a stack of wheat could never fall. The total is now summed as percentages and rounded once.
        ShopCatalog cheap = new ShopCatalog(Map.of("minecraft:wheat", 1L));
        assertEquals(43L, ShopPricing.quote(cheap, AGREED, "minecraft:wheat", 64, 0).orElseThrow().total());
        assertEquals(69L, ShopPricing.quote(cheap, AGREED, "minecraft:wheat", 128, 0).orElseThrow().total(),
                "two stacks pay 69, not 128");
        assertEquals(1L, ShopPricing.quote(cheap, AGREED, "minecraft:wheat", 1, 0).orElseThrow().total(),
                "one unit still pays its one Scrip");
    }

    @Test
    void theFloorIsAShareOfTheSaleNotAFloorOfOnePerUnit() {
        ShopCatalog cheap = new ShopCatalog(Map.of("minecraft:wheat", 1L));
        // 64 units at the 40% floor is 25.6 Scrip, which rounds to 25 — the floor biting on the cheapest item.
        assertEquals(25L, ShopPricing.quote(cheap, AGREED, "minecraft:wheat", 64, 60).orElseThrow().total());
    }

    @Test
    void aSaleThatRoundsToNothingQuotesZeroRatherThanStealingTheItem() {
        ShopCatalog cheap = new ShopCatalog(Map.of("minecraft:wheat", 1L));
        SaleQuote quote = ShopPricing.quote(cheap, AGREED, "minecraft:wheat", 1, 60).orElseThrow();
        assertEquals(0L, quote.total(), "the service refuses this rather than taking an item for nothing");
    }

    @Test
    void aMidTierItemIsNotDistortedByTheOldPerUnitFloor() {
        // Price 2 used to pay 80 a stack because the tail of the stack was floored at 1; the honest sum is 87.
        ShopCatalog two = new ShopCatalog(Map.of("minecraft:oak_log", 2L));
        assertEquals(87L, ShopPricing.quote(two, AGREED, "minecraft:oak_log", 64, 0).orElseThrow().total());
    }

    /** The sum of an arithmetic sequence, for the stack case. */
    private static long sumFrom(long first, long step, int terms) {
        long total = 0;
        long value = first;
        for (int index = 0; index < terms; index++) {
            total += value;
            value -= step;
        }
        return total;
    }
}
