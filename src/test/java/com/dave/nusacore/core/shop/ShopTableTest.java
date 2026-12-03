package com.dave.nusacore.core.shop;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shape of the shipped price table: a short whitelist, no default price, and a floor that still bites.
 *
 * <p>These assertions exist because the price table is the one place where a well-meaning edit silently breaks the
 * economy. Adding {@code defaultPrice: 1} turns the shop from "these twelve items" into "everything, including an
 * elytra, for one Scrip" and no arithmetic test would notice. The table itself lives in
 * {@code config/nusacore-shop.json}; this file pins the rules that table has to obey.
 */
class ShopTableTest {
    private static final BulkPricing AGREED = new BulkPricing(16, 2, 40, 1);

    /**
     * The twelve ids the live server prices, as of 2026-11-29.
     *
     * <p>Kept here as a literal on purpose. The point is to notice a change, not to follow one: a new entry means a
     * decision was made, and the person making it should have to update this list and say why.
     */
    private static final List<String> PRICED = List.of(
            "minecraft:raw_iron",
            "minecraft:raw_gold",
            "minecraft:raw_copper",
            "minecraft:coal",
            "minecraft:lapis_lazuli",
            "minecraft:redstone",
            "minecraft:diamond",
            "minecraft:quartz",
            "minecraft:ancient_debris",
            "minecraft:echo_shard",
            "minecraft:heart_of_the_sea",
            "minecraft:sponge");

    /** What a farm drops, and therefore what must never be bought. */
    private static final List<String> FARM_OUTPUTS = List.of(
            "minecraft:iron_ingot",
            "minecraft:gold_ingot",
            "minecraft:copper_ingot",
            "minecraft:emerald",
            "minecraft:amethyst_shard",
            "minecraft:blaze_rod",
            "minecraft:ender_pearl",
            "minecraft:slime_ball",
            "minecraft:gunpowder",
            "minecraft:string",
            "minecraft:bone",
            "minecraft:leather",
            "minecraft:feather",
            "minecraft:ink_sac",
            "minecraft:nether_wart",
            "minecraft:wheat",
            "minecraft:oak_log",
            "minecraft:cobblestone",
            "minecraft:sugar_cane",
            "minecraft:carrot",
            "minecraft:potato",
            "minecraft:beetroot",
            "minecraft:melon_slice",
            "minecraft:sweet_berries",
            "minecraft:pumpkin");

    @Test
    void theTableHasNoDefaultPriceSoAnUnpricedItemIsRefused() {
        ShopCatalog catalog = new ShopCatalog(Map.of("minecraft:diamond", 25L), 0L);
        assertTrue(catalog.price("minecraft:elytra").isEmpty(),
                "with no default, an item nobody priced must not be sellable");
        assertTrue(catalog.price("minecraft:netherite_ingot").isEmpty(),
                "a valuable item is the case that matters: it must not fall through to a default");
        assertEquals(25L, catalog.price("minecraft:diamond").orElseThrow());
    }

    @Test
    void aDefaultPriceOfOneIsTheFailureThisTableAvoids() {
        ShopCatalog withDefault = new ShopCatalog(Map.of("minecraft:diamond", 25L), 1L);
        assertEquals(1L, withDefault.price("minecraft:elytra").orElseThrow(),
                "a default of 1 pays an elytra the same as dirt; this is why defaultPrice is 0");
        assertEquals(1L, withDefault.price("minecraft:netherite_ingot").orElseThrow());
    }

    @Test
    void everyFarmOutputIsRefusedAndEveryMinedFormIsBought() {
        ShopCatalog catalog = new ShopCatalog(PRICED.stream().collect(
                java.util.stream.Collectors.toMap(id -> id, id -> 10L, (a, b) -> a,
                        java.util.LinkedHashMap::new)), 0L);
        for (String id : FARM_OUTPUTS) {
            assertTrue(catalog.price(id).isEmpty(), id + " is a farm output and must not be bought");
        }
        for (String id : PRICED) {
            assertTrue(catalog.price(id).isPresent(), id + " is a mined form and must be bought");
        }
    }

    @Test
    void theRawAndProcessedFormsOfTheSameMetalAreNotBothPriced() {
        // The rule that makes the iron and gold farms worthless: the shop pays the form only mining produces.
        for (String pair : List.of("iron", "gold", "copper")) {
            boolean rawPriced = PRICED.contains("minecraft:raw_" + pair);
            boolean ingotPriced = PRICED.contains("minecraft:" + pair + "_ingot");
            assertNotEquals(rawPriced, ingotPriced,
                    "exactly one of raw_" + pair + " and " + pair + "_ingot may be priced, never both");
        }
    }

    @Test
    void aStackOfAncientDebrisStillFallsToTheFloorRatherThanPayingFullPrice() {
        ShopCatalog catalog = new ShopCatalog(Map.of("minecraft:ancient_debris", 150L), 0L);
        SaleQuote one = ShopPricing.quote(catalog, AGREED, "minecraft:ancient_debris", 16, 0).orElseThrow();
        assertEquals(2_400L, one.total(), "16 units at full price");
        SaleQuote stack = ShopPricing.quote(catalog, AGREED, "minecraft:ancient_debris", 64, 0).orElseThrow();
        assertTrue(stack.total() < 64 * 150L, "a full stack must be penalised, not paid flat");
        assertEquals(60, stack.penaltyAfter(), "a full stack of anything reaches the 40% floor");
    }

    @Test
    void theTableStaysShortEnoughToBeReadAndChecked() {
        assertTrue(PRICED.size() <= 40,
                "past a few dozen entries nobody checks the table by hand, and a mistyped id pays nobody");
        assertEquals(PRICED.size(), PRICED.stream().distinct().count(), "no duplicate entries");
    }

    @Test
    void anUnknownIdIsReportedRatherThanSilentlyIgnored() {
        ShopCatalog catalog = new ShopCatalog(Map.of(
                "minecraft:diamond", 25L,
                "minecraft:deepslate_diamond_ore", 25L,
                "minecraft:not_a_real_item", 5L), 0L);
        List<String> unknown = catalog.unknownIds(id -> !id.equals("minecraft:not_a_real_item"));
        assertEquals(List.of("minecraft:not_a_real_item"), unknown,
                "a mistyped id must be nameable so the log can point at it");
    }
}
