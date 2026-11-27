package com.dave.nusacore.core.shop;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The staging box's lines: what may be asked for, and what a sale is allowed to take.
 *
 * <p>The clamp is the only thing standing between a request and the inventory, so it is tested for the cases a player
 * actually hits: a stack that was emptied between the click and the sale, two stacks of the same type, and a box full
 * of types the keeper does not buy.
 */
class ShopLineTest {
    @Test
    void aLineCarriesOneToTheDomainLimitOfUnits() {
        assertEquals(1, new ShopLine("minecraft:wheat", 1).count());
        assertEquals(BulkPricing.MAX_UNITS, new ShopLine("minecraft:wheat", BulkPricing.MAX_UNITS).count());
        assertThrows(IllegalArgumentException.class, () -> new ShopLine("minecraft:wheat", 0));
        assertThrows(IllegalArgumentException.class, () -> new ShopLine("minecraft:wheat", BulkPricing.MAX_UNITS + 1));
    }

    @Test
    void anItemIdMustLookLikeARegistryId() {
        assertThrows(IllegalArgumentException.class, () -> new ShopLine("", 1));
        assertThrows(IllegalArgumentException.class, () -> new ShopLine("wheat", 1));
        assertThrows(IllegalArgumentException.class, () -> new ShopLine("Minecraft:Wheat", 1));
        assertThrows(IllegalArgumentException.class, () -> new ShopLine("minecraft:" + "x".repeat(ShopLine.MAX_ID), 1));
        assertTrue(ShopLine.validId("minecraft:wheat"));
        assertTrue(ShopLine.validId("nusacore:test_item"));
    }

    @Test
    void aSaleNeverTakesMoreThanThePlayerCarries() {
        List<ShopLine> clamped = ShopLine.clamp(
                List.of(new ShopLine("minecraft:wheat", 64), new ShopLine("minecraft:diamond", 5)),
                Map.of("minecraft:wheat", 37, "minecraft:diamond", 5));

        assertEquals(List.of(new ShopLine("minecraft:wheat", 37), new ShopLine("minecraft:diamond", 5)), clamped);
    }

    @Test
    void aTypeThatIsGoneIsDroppedRatherThanRefusingTheWholeSale() {
        List<ShopLine> clamped = ShopLine.clamp(
                List.of(new ShopLine("minecraft:wheat", 64), new ShopLine("minecraft:carrot", 3)),
                Map.of("minecraft:carrot", 3));

        assertEquals(List.of(new ShopLine("minecraft:carrot", 3)), clamped);
    }

    @Test
    void oneLinePerTypeAndNoMoreThanTheBoxHolds() {
        List<ShopLine> repeated = ShopLine.clamp(
                List.of(new ShopLine("minecraft:wheat", 10), new ShopLine("minecraft:wheat", 20)),
                Map.of("minecraft:wheat", 64));
        assertEquals(List.of(new ShopLine("minecraft:wheat", 10)), repeated,
                "the second line of the same type cannot be priced against the first one's penalty");

        List<ShopLine> many = new java.util.ArrayList<>();
        Map<String, Integer> carried = new java.util.HashMap<>();
        for (int index = 0; index < ShopLine.MAX_LINES + 5; index++) {
            many.add(new ShopLine("minecraft:item_" + index, 1));
            carried.put("minecraft:item_" + index, 1);
        }
        assertEquals(ShopLine.MAX_LINES, ShopLine.clamp(many, carried).size());
    }

    @Test
    void anEmptyRequestStaysEmpty() {
        assertTrue(ShopLine.clamp(List.of(), Map.of()).isEmpty());
        assertTrue(ShopLine.clamp(List.of(new ShopLine("minecraft:wheat", 64)), Map.of()).isEmpty());
    }
}
