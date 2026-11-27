package com.dave.nusacore.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;

/**
 * The wand's stored state: the first corner, and the allowance snapshot the preview chip reads.
 *
 * <p>It lives in the item package rather than the server package because the client reads the same stack to draw its
 * chip. Only the server ever writes it.
 */
public final class ClaimWandData {
    private static final String TAG = "nusacore_claim_wand";
    private static final String CORNER = "corner";
    private static final String DIMENSION = "dim";
    private static final String FREE = "free";
    private static final String PRICE = "price";

    private ClaimWandData() {
    }

    /** A wand stamped with what this player has left of the free allowance, and the unit price. */
    public static ItemStack of(long freeRemaining, long pricePerBlock) {
        ItemStack stack = new ItemStack(ModItems.CLAIM_WAND);
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            CompoundTag wand = new CompoundTag();
            wand.putLong(FREE, Math.max(0L, freeRemaining));
            wand.putLong(PRICE, Math.max(0L, pricePerBlock));
            tag.put(TAG, wand);
        });
        return stack;
    }

    /** True when the stack is the wand this mod issued, not a plain stick. */
    public static boolean isWand(ItemStack stack) {
        return stack.is(ModItems.CLAIM_WAND);
    }

    /** The stored selection, or empty when the first corner has not been set. */
    public static Optional<Selection> selection(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains(TAG)) return Optional.empty();
        CompoundTag wand = tag.getCompound(TAG);
        String dimension = wand.getString(DIMENSION);
        if (!wand.contains(CORNER) || dimension.isEmpty()) return Optional.empty();
        return Optional.of(new Selection(dimension, wand.getLong(FREE), wand.getLong(PRICE),
                BlockPos.of(wand.getLong(CORNER))));
    }

    /** Stores corner 1 together with the dimension it was set in. */
    public static void storeCorner(ItemStack stack, String dimension, BlockPos pos) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            CompoundTag wand = tag.contains(TAG) ? tag.getCompound(TAG) : new CompoundTag();
            wand.putString(DIMENSION, dimension);
            wand.putLong(CORNER, pos.asLong());
            tag.put(TAG, wand);
        });
    }

    /** Forgets corner 1 and keeps the allowance snapshot. */
    public static void clearCorner(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (!tag.contains(TAG)) return;
            CompoundTag wand = tag.getCompound(TAG);
            wand.remove(CORNER);
            wand.remove(DIMENSION);
            tag.put(TAG, wand);
        });
    }

    /**
     * The stored selection.
     *
     * @param free the free allowance this player had left when the wand was issued, for the preview only
     * @param price the unit price when the wand was issued, for the preview only
     */
    public record Selection(String dimension, long free, long price, BlockPos corner) {
    }
}
