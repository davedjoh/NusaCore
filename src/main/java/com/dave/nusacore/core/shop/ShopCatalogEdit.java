package com.dave.nusacore.core.shop;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** The catalog editor can activate only the items approved in GQ-080. Registry existence is not approval. */
public final class ShopCatalogEdit {
    private static final List<String> APPROVED = List.of(
            "minecraft:ancient_debris", "minecraft:diamond", "minecraft:raw_gold", "minecraft:raw_iron",
            "minecraft:coal", "minecraft:echo_shard", "minecraft:heart_of_the_sea", "minecraft:lapis_lazuli",
            "minecraft:quartz", "minecraft:redstone", "minecraft:raw_copper", "minecraft:sponge");

    public enum Action { ADD, UPDATE, REMOVE }
    public enum Status { CHANGE, UNCHANGED, INVALID, NOT_APPROVED, ALREADY_PRICED, NOT_PRICED, WILDCARD }

    public record Plan(Status status, ShopCatalog catalog) { }

    private ShopCatalogEdit() { }

    public static int approvedCount() { return APPROVED.size(); }

    public static boolean canPrice(String itemId, Predicate<String> registered) {
        return itemId != null && APPROVED.contains(itemId) && registered.test(itemId);
    }

    public static List<String> addable(ShopCatalog catalog, Predicate<String> registered) {
        if (catalog.buysEverything() || catalog.size() == ShopCatalog.MAX_ENTRIES) return List.of();
        return APPROVED.stream().filter(id -> !catalog.buys(id) && registered.test(id)).toList();
    }

    public static Plan plan(ShopCatalog current, Action action, String id, long price, Predicate<String> registered) {
        Objects.requireNonNull(current, "current");
        if (current.buysEverything()) return new Plan(Status.WILDCARD, current);
        if (action == null || !ShopLine.validId(id)
                || (action == Action.REMOVE ? price != 0 : price < 1 || price > ShopCatalog.MAX_PRICE)) {
            return new Plan(Status.INVALID, current);
        }
        Long before = current.prices().get(id);
        if (action == Action.ADD && before != null) return new Plan(Status.ALREADY_PRICED, current);
        if (action != Action.ADD && before == null) return new Plan(Status.NOT_PRICED, current);
        if (action != Action.REMOVE && !canPrice(id, registered)) return new Plan(Status.NOT_APPROVED, current);
        if (action == Action.ADD && current.size() >= ShopCatalog.MAX_ENTRIES) return new Plan(Status.INVALID, current);
        if (action == Action.UPDATE && before == price) return new Plan(Status.UNCHANGED, current);

        var prices = new LinkedHashMap<>(current.prices());
        if (action == Action.REMOVE) prices.remove(id);
        else prices.put(id, price);
        return new Plan(Status.CHANGE, new ShopCatalog(prices));
    }
}
