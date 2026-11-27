package com.dave.nusacore.core.shop;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * One item type a player asked to sell, and how many of it.
 *
 * <p>The staging box holds one entry per type, so a sale is a list of these rather than a single item. The count is
 * what the player chose; the server never trusts it past what the inventory actually holds, which is what
 * {@link #clamp} exists for.
 *
 * <p>Bounds are checked here rather than at the screen, because the list crosses the wire: a modified client that
 * sends nineteen types or a count of zero is refused before it reaches the shop.
 */
public record ShopLine(String itemId, int count) {
    /** Most types one sale may carry, matching the staging box. */
    public static final int MAX_LINES = 18;
    /** Longest registry id, matching the shop schema. */
    public static final int MAX_ID = 96;

    public ShopLine {
        Objects.requireNonNull(itemId, "itemId");
        if (!validId(itemId)) throw new IllegalArgumentException("Bad item id: " + itemId);
        if (count < 1 || count > BulkPricing.MAX_UNITS) {
            throw new IllegalArgumentException("A line carries 1.." + BulkPricing.MAX_UNITS + " units, not " + count);
        }
    }

    /** True for a registry id shaped like {@code namespace:path}. */
    public static boolean validId(String itemId) {
        return itemId != null && !itemId.isEmpty() && itemId.length() <= MAX_ID
                && itemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    /**
     * The lines a sale may actually take.
     *
     * <p>Capped by what the player carries, one line per type, in the order asked. A type the player no longer carries
     * is dropped rather than refused: a sale of five types still pays for the four that remain, which is what a player
     * who emptied a stack between the click and the sale expects.
     */
    public static List<ShopLine> clamp(List<ShopLine> requested, Map<String, Integer> carried) {
        Objects.requireNonNull(requested, "requested");
        Objects.requireNonNull(carried, "carried");
        List<ShopLine> lines = new ArrayList<>(Math.min(requested.size(), MAX_LINES));
        Set<String> seen = new HashSet<>();
        for (ShopLine line : requested) {
            if (lines.size() >= MAX_LINES) break;
            if (!seen.add(line.itemId())) continue;
            int count = Math.min(line.count(), carried.getOrDefault(line.itemId(), 0));
            if (count < 1) continue;
            lines.add(new ShopLine(line.itemId(), count));
        }
        return List.copyOf(lines);
    }
}
