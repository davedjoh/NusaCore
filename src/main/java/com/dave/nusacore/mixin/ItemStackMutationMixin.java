package com.dave.nusacore.mixin;

import com.dave.nusacore.server.protection.PlayerMutationContext;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.server.quest.QuestSignalRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the synchronous window in which every block write belongs to the using player. */
@Mixin(ItemStack.class)
abstract class ItemStackMutationMixin {
    @WrapOperation(method = "useOn", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/Item;useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult nusacore$useOn(Item item, UseOnContext context, Operation<InteractionResult> original) {
        ServerPlayer previous = PlayerMutationContext.enter(context.getPlayer(), context.getLevel());
        try {
            return original.call(item, context);
        } finally {
            PlayerMutationContext.restore(previous);
        }
    }

    @WrapOperation(method = "use", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/Item;use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;"))
    private InteractionResultHolder<ItemStack> nusacore$use(Item item, Level level, Player player, InteractionHand hand,
            Operation<InteractionResultHolder<ItemStack>> original) {
        ServerPlayer previous = PlayerMutationContext.enter(player, level);
        try {
            return original.call(item, level, player, hand);
        } finally {
            PlayerMutationContext.restore(previous);
        }
    }

    /** Feeds a completed food, potion, or other usable item to the quest engine. */
    @Inject(method = "finishUsingItem", at = @At("RETURN"))
    private void nusacore$countUse(Level level, LivingEntity entity, CallbackInfoReturnable<ItemStack> callback) {
        if (level.isClientSide() || !(entity instanceof ServerPlayer player)) {
            return;
        }
        ItemStack stack = (ItemStack) (Object) this;
        QuestSignalRuntime.signal(player, QuestObjectiveKind.ITEM_CONSUME,
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }
}