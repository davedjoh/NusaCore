package com.dave.nusacore.mixin;

import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.server.quest.QuestSignalRuntime;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Counts a crafted stack when the player takes it out of a crafting result slot.
 *
 * <p>The slot is shared by the crafting table and the 2x2 inventory grid, so both count. The count is the stack size,
 * not one per click, because a quest that asks for four planks should not call a single shift-click a whole quest.
 */
@Mixin(ResultSlot.class)
abstract class ResultSlotQuestMixin {
    @Inject(method = "onTake", at = @At("HEAD"))
    private void nusacore$countCraft(Player player, ItemStack stack, CallbackInfo callback) {
        if (player.level().isClientSide() || stack.isEmpty() || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        QuestSignalRuntime.signal(serverPlayer, QuestObjectiveKind.ITEM_CRAFT,
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount());
    }
}