package com.dave.nusacore.item;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/** The mod's items. One item today: the one-shot claim wand the menu hands out. */
public final class ModItems {
    /** Marks the claim wand. A plain stick stays the inspection tool it already was. */
    public static final Item CLAIM_WAND = Registry.register(BuiltInRegistries.ITEM,
            ResourceLocation.fromNamespaceAndPath("nusacore", "claim_wand"),
            new ClaimWandItem(new Item.Properties().stacksTo(1)));

    private ModItems() {
    }

    /** Touching this class is what registers the items, so the server entrypoint calls it once. */
    public static void install() {
        // Registration happens in the static initialiser above.
    }
}
