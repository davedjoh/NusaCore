package com.dave.nusacore.mixin;

import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.server.quest.QuestSignalRuntime;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Counts an item a player actually picked up.
 *
 * <p>The entity is discarded inside {@code playerTouch} only when the inventory accepted the whole stack, so the
 * removed flag is the success signal. A dropped item that stays on the ground because the inventory is full is not
 * counted, and the count is the stack size rather than one per item entity.
 */
@Mixin(ItemEntity.class)
abstract class ItemEntityQuestMixin {
    @Inject(method = "playerTouch", at = @At("RETURN"))
    private void nusacore$countPickup(Player player, CallbackInfo callback) {
        ItemEntity entity = (ItemEntity) (Object) this;
        if (player.level().isClientSide() || !entity.isRemoved() || entity.getItem().isEmpty()
                || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        QuestSignalRuntime.signal(serverPlayer, QuestObjectiveKind.ITEM_PICKUP,
                BuiltInRegistries.ITEM.getKey(entity.getItem().getItem()).toString(), entity.getItem().getCount());
    }
}