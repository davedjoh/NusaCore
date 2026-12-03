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
        var changed = ShopCatalogEdit.plan(initial, UPDATE, DIAMOND, 30, REGISTERED);
        assertEquals(CHANGE, changed.status());
        assertEquals(30, changed.catalog().price(DIAMOND).orElseThrow());
        assertEquals(25, initial.price(DIAMOND).orElseThrow());
        var empty = ShopCatalogEdit.plan(changed.catalog(), REMOVE, DIAMOND, 0, REGISTERED).catalog();
        assertEquals(0, empty.size());
        assertTrue(ShopCatalogEdit.addable(empty, REGISTERED).contains(DIAMOND));
        assertEquals(CHANGE, ShopCatalogEdit.plan(empty, ADD, DIAMOND, 27, REGISTERED).status());
        assertFalse(empty.buys(INGOT));
    }

    @Test
    void approvalIsSeparateFromRegistryAndFromAnOldConfiguredPrice() {
        var empty = ShopCatalog.empty();
        assertFalse(ShopCatalogEdit.addable(empty, REGISTERED).contains(INGOT));
        assertEquals(NOT_APPROVED, ShopCatalogEdit.plan(empty, ADD, INGOT, 1, REGISTERED).status());
        assertEquals(NOT_APPROVED, ShopCatalogEdit.plan(empty, ADD, DIAMOND, 25, id -> false).status());
        var legacy = new ShopCatalog(Map.of(INGOT, 1L));
        assertEquals(NOT_APPROVED, ShopCatalogEdit.plan(legacy, UPDATE, INGOT, 2, REGISTERED).status());
        assertEquals(CHANGE, ShopCatalogEdit.plan(legacy, REMOVE, INGOT, 0, id -> false).status());
    }

    @Test
    void changingPricesRequiresExplicitOperationsAndPositiveWholeValues() {
        var catalog = new ShopCatalog(Map.of(DIAMOND, 25L));
        assertEquals(ALREADY_PRICED, ShopCatalogEdit.plan(catalog, ADD, DIAMOND, 50, REGISTERED).status());
        assertEquals(NOT_PRICED, ShopCatalogEdit.plan(catalog, UPDATE, "minecraft:sponge", 50, REGISTERED).status());
        assertEquals(UNCHANGED, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, 25, REGISTERED).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, 0, REGISTERED).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, ShopCatalog.MAX_PRICE + 1, REGISTERED).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, REMOVE, DIAMOND, -1, REGISTERED).status());
        assertEquals(INVALID, ShopCatalogEdit.plan(catalog, ADD, "diamond", 3, REGISTERED).status());
        assertEquals(CHANGE, ShopCatalogEdit.plan(catalog, UPDATE, DIAMOND, ShopCatalog.MAX_PRICE, REGISTERED).status());
        var wildcard = new ShopCatalog(Map.of(DIAMOND, 25L), 1);
        assertEquals(WILDCARD, ShopCatalogEdit.plan(wildcard, REMOVE, DIAMOND, 0, REGISTERED).status());
        assertTrue(ShopCatalogEdit.addable(wildcard, REGISTERED).isEmpty());
    }
}
