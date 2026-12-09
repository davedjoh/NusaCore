package com.dave.nusacore.core.shop;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Predicate;

import static com.dave.nusacore.core.shop.ShopCatalogEdit.Action.*;
import static com.dave.nusacore.core.shop.ShopCatalogEdit.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class ShopCatalogEditTest {
    private static final String DIAMOND = "minecraft:diamond";
    private static final String INGOT = "minecraft:iron_ingot";
    private static final Predicate<String> REGISTERED = item -> true;

    @Test
    void removingTheLastPriceDoesNotRemoveApprovalToAddItBack() {
        var initial = new ShopCatalog(Map.of(DIAMOND, 25L));
        var changed = ShopCatalogEdit.plan(initial, UPDATE, DIAMOND, 30, REGISTERED, null);
        assertEquals(CHANGE, changed.status());
        assertEquals(30, changed.catalog().price(DIAMOND).orElseThrow());
        assertEquals(25, initial.price(DIAMOND).orElseThrow());
        var empty = ShopCatalogEdit.plan(changed.catalog(), REMOVE, DIAMOND, 0, REGISTERED, null).catalog();
        assertEquals(0, empty.size());
        assertTrue(ShopCatalogEdit.addable(empty, REGISTERED).contains(DIAMOND));
        assertEquals(CHANGE, ShopCatalogEdit.plan(empty, ADD, DIAMOND, 27, REGISTERED, null).status());
        assertFalse(empty.buys(INGOT));
    }

    @Test
    void rosterItemsCanBeAddedWithoutHoldingThem() {
        var empty = ShopCatalog.empty();
        assertEquals(CHANGE, ShopCatalogEdit.plan(empty, ADD, DIAMOND, 25, REGISTERED, null).status());
        assertTrue(ShopCatalogEdit.addable(empty, REGISTERED).contains(DIAMOND));
    }

    @Test
    void aHeldNonRosterItemCanBeAddedOnlyWhileItIsTheHeldId() {
        var empty = ShopCatalog.empty();
        assertEquals(CHANGE, ShopCatalogEdit.plan(empty, ADD, INGOT, 5, REGISTERED, INGOT).status());
        assertEquals(NOT_APPROVED, ShopCatalogEdit.plan(empty, ADD, INGOT, 5, REGISTERED, null).status());
        assertEquals(NOT_APPROVED,
                ShopCatalogEdit.plan(empty, ADD, INGOT, 5, REGISTERED, "minecraft:gold_ingot").status());
    }

    @Test
    void aHeldItemStillHasToBeRegistered() {
        var empty = ShopCatalog.empty();
        assertEquals(NOT_APPROVED, ShopCatalogEdit.plan(empty, ADD, INGOT, 5, item -> false, INGOT).status());
    }

    @Test
    void aPricedNonRosterItemCanBeUpdatedWithoutHoldingIt() {
        var catalog = new ShopCatalog(Map.of(INGOT, 1L));
        var changed = ShopCatalogEdit.plan(catalog, UPDATE, INGOT, 7, REGISTERED, null);
        assertEquals(CHANGE, changed.status());
        assertEquals(7, changed.catalog().price(INGOT).orElseThrow());
    }

    @Test
    void anUnregisteredPricedItemCanOnlyBeRemoved() {
        var catalog = new ShopCatalog(Map.of(INGOT, 1L));
        assertEquals(NOT_APPROVED, ShopCatalogEdit.plan(catalog, UPDATE, INGOT, 2, item -> false, null).status());
        assertEquals(CHANGE, ShopCatalogEdit.plan(catalog, REMOVE, INGOT, 0, item -> false, null).status());
    }

    @Test
    void thePickerStaysRosterOnly() {
        var empty = ShopCatalog.empty();
        assertFalse(ShopCatalogEdit.addable(empty, REGISTERED).contains(INGOT));
        assertTrue(ShopCatalogEdit.addable(empty, REGISTERED).contains(DIAMOND));
    }

    @Test
    void changingPricesRequiresExplicitOperationsAndPositiveWholeValues() {
        var catalog = new ShopCatalog(Map.of(DIAMOND, 25L));
        assertEquals(ALREADY_PRICED, ShopCatalogEdit.plan(catalog, ADD, DIAMOND, 50, REGISTERED, null).status());
        assertEquals(NOT_PRICED,
                ShopCatalogEdit.plan(catalog, UPDATE, "minecraft:sponge", 50, REGISTERED, null).status());
        assertEquals(UNCHANGED, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, 25, REGISTERED, null).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, 0, REGISTERED, null).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, ShopCatalog.MAX_PRICE + 1, REGISTERED,
                null).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, REMOVE, DIAMOND, -1, REGISTERED, null).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, ADD, "diamond", 3, REGISTERED, null).status());
        assertEquals(CHANGE, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, ShopCatalog.MAX_PRICE, REGISTERED,
                null).status());
        var wildcard = new ShopCatalog(Map.of(DIAMOND, 25L), 1);
        assertEquals(WILDCARD, ShopCatalogEdit.plan(wildcard, REMOVE, DIAMOND, 0, REGISTERED, null).status());
        assertTrue(ShopCatalogEdit.addable(wildcard, REGISTERED).isEmpty());
    }
}
