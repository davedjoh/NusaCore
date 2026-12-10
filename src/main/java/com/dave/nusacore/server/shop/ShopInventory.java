package com.dave.nusacore.server.shop;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads and empties a player's inventory for a sale.
 *
 * <p>Every method works on the server's own copy of the inventory, never on anything the client said. The count is
 * derived from the stacks actually present, so a modified client cannot ask to sell items it is not carrying, and a
 * stack that changes between the click and the sale cannot pay for more than it holds.
 *
 * <p>{@link #remove} takes the stacks out and hands them back as a list, which is what makes a failed sale refundable:
 * the caller keeps the list and returns it when the answer is a definite failure. Nothing is deleted until the sale
 * commits.
 */
final class ShopInventory {
    private ShopInventory() {
    }

    /** The registry id of a stack's item, or empty for an empty stack. */
    static Optional<String> idOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Optional.empty();
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return Optional.of(key.toString());
    }

    /** The item behind a registry id, or empty when no item has that id. */
    static Optional<Item> itemOf(String itemId) {
        ResourceLocation key = ResourceLocation.tryParse(itemId);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) return Optional.empty();
        return Optional.of(BuiltInRegistries.ITEM.get(key));
    }

    /** A readable name for a registry id, falling back to the id so an unknown entry is still visible. */
    static String displayName(String itemId) {
        return itemOf(itemId)
                .map(item -> net.minecraft.network.chat.Component.translatable(item.getDescriptionId()).getString())
                .orElse(itemId);
    }

    /** How many units of this item the player is carrying, main inventory and offhand together. */
    static int count(ServerPlayer player, Item item) {
        return counts(player).getOrDefault(item, 0);
    }

    /** Every item the player carries, with how many units. One pass, so a shop snapshot costs one scan. */
    static java.util.Map<Item, Integer> counts(ServerPlayer player) {
        java.util.Map<Item, Integer> totals = new java.util.HashMap<>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            tally(totals, inventory.items.get(slot));
        }
        for (int slot = 0; slot < inventory.offhand.size(); slot++) {
            tally(totals, inventory.offhand.get(slot));
        }
        return totals;
    }

    private static void tally(java.util.Map<Item, Integer> totals, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        totals.merge(stack.getItem(), stack.getCount(), Integer::sum);
    }

    /** The item in the player's main hand, or empty. */
    static Optional<Item> mainHand(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        return held.isEmpty() ? Optional.empty() : Optional.of(held.getItem());
    }

    /** The registry id of the item in the player's main hand, or empty. */
    static Optional<String> handId(ServerPlayer player) {
        return idOf(player.getMainHandItem());
    }

    /**
     * Takes up to {@code limit} units of an item out of the inventory.
     *
     * @return the stacks that were removed, in the order they were taken; empty when nothing was carried
     */
    static List<ItemStack> remove(ServerPlayer player, Item item, int limit) {
        List<ItemStack> taken = new ArrayList<>();
        int remaining = limit;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.items.size() && remaining > 0; slot++) {
            remaining = takeFrom(inventory.items, slot, item, remaining, taken);
        }
        for (int slot = 0; slot < inventory.offhand.size() && remaining > 0; slot++) {
            remaining = takeFrom(inventory.offhand, slot, item, remaining, taken);
        }
        return taken;
    }

    /** Puts stacks back, dropping whatever will not fit so a full inventory cannot destroy a refund. */
    static void giveBack(ServerPlayer player, List<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
    }

    private static int takeFrom(net.minecraft.core.NonNullList<ItemStack> slots, int slot, Item item, int remaining,
            List<ItemStack> taken) {
        ItemStack stack = slots.get(slot);
        if (stack.isEmpty() || !stack.is(item)) return remaining;
        int take = Math.min(remaining, stack.getCount());
        ItemStack removed = stack.copy();
        removed.setCount(take);
        taken.add(removed);
        stack.shrink(take);
        if (stack.isEmpty()) slots.set(slot, ItemStack.EMPTY);
        return remaining - take;
    }
}
