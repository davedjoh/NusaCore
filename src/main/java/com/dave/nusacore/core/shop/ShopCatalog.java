package com.dave.nusacore.core.shop;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/**
 * The items a shopkeeper will buy, and what one unit is worth.
 *
 * <p>Two ways an item gets a price. The named list carries the prices an administrator chose, item by item. The
 * {@code defaultPrice} covers everything else: when it is above zero the shop buys any item at that price, which is
 * what makes "sell everything" possible without pricing fifteen hundred registry ids by hand.
 *
 * <p>A default price is a floor, not a valuation. It is deliberately the cheapest number a sale can pay, because a
 * default that guessed at rarity would pay more than a crafted block is worth and turn every recipe into a money
 * printer. Raising one item is a line in the list, which always wins over the default.
 *
 * <p>Keys are registry ids, not display names. An id is stable across a language change and cannot collide with a
 * renamed item, and the server resolves a held stack to an id before it asks this catalog anything.
 *
 * @param prices the prices an administrator set, by registry id
 * @param defaultPrice what any other item pays, or 0 when the shop buys only the named items
 */
public record ShopCatalog(Map<String, Long> prices, long defaultPrice) {
    /** Most items one shop may price. A larger list is almost certainly a mistake or a corrupt file. */
    public static final int MAX_ENTRIES = 512;

    /** The largest unit price, shared with tax so one arithmetic mistake cannot overflow a wallet. */
    public static final long MAX_PRICE = 1_000_000_000L;

    /** A namespaced registry id: {@code minecraft:wheat}, {@code minecraft:oak_log}. */
    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    public ShopCatalog {
        Objects.requireNonNull(prices, "prices");
        if (prices.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("a shop may price at most " + MAX_ENTRIES + " items");
        }
        if (defaultPrice < 0 || defaultPrice > MAX_PRICE) {
            throw new IllegalArgumentException("defaultPrice must be between 0 and " + MAX_PRICE);
        }
        Map<String, Long> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : prices.entrySet()) {
            String id = entry.getKey();
            Long price = entry.getValue();
            if (id == null || !ITEM_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("not a registry id: " + id);
            }
            if (price == null || price < 1 || price > MAX_PRICE) {
                throw new IllegalArgumentException(id + " must be priced between 1 and " + MAX_PRICE);
            }
            copy.put(id, price);
        }
        prices = Collections.unmodifiableMap(copy);
    }

    /** A catalog that buys only the named items. */
    public ShopCatalog(Map<String, Long> prices) {
        this(prices, 0L);
    }

    /** A catalog that buys nothing, which is what a server without a shop has. */
    public static ShopCatalog empty() {
        return new ShopCatalog(Map.of(), 0L);
    }

    /**
     * The unit price of an item: the named price when there is one, otherwise the default.
     *
     * <p>Empty only when the item is not named and no default is configured.
     */
    public OptionalLong price(String itemId) {
        Long named = prices.get(itemId);
        if (named != null) return OptionalLong.of(named);
        return defaultPrice > 0 ? OptionalLong.of(defaultPrice) : OptionalLong.empty();
    }

    /** True when this shop buys the item at all. */
    public boolean buys(String itemId) {
        return prices.containsKey(itemId) || defaultPrice > 0;
    }

    /** True when the shop buys every item at the default price. */
    public boolean buysEverything() {
        return defaultPrice > 0;
    }

    /** How many items are named in the list, for the setup line and {@code /shop prices}. */
    public int size() {
        return prices.size();
    }
}
