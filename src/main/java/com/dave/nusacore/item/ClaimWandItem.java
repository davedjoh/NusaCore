package com.dave.nusacore.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * The claim wand: a stick a player is given by the claim page, spent when a claim is created.
 *
 * <p>It is a separate item rather than a tagged vanilla stick because a plain stick is already the inspection tool
 * ({@code ClaimInspectRuntime}). Two behaviours on one item id would be a rule the player has to guess.
 */
public final class ClaimWandItem extends Item {
    public ClaimWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.nusacore.claim_wand.hint").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.nusacore.claim_wand.cancel").withStyle(ChatFormatting.DARK_GRAY));
    }
}
