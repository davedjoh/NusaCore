package com.dave.nusacore.mixin;

import com.dave.nusacore.server.protection.PlayerMutationContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Both bucket directions are judged at the source and destination block, not at the player. */
@Mixin(BucketItem.class)
abstract class BucketItemMutationMixin {
    @WrapOperation(method = "use", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack nusacore$protectPickup(BucketPickup pickup, Player actor, LevelAccessor level, BlockPos pos,
            BlockState state, Operation<ItemStack> original) {
        if (actor != null && level instanceof Level world && !PlayerMutationContext.canBuild(actor, world, pos)) {
            return ItemStack.EMPTY;
        }
        return original.call(pickup, actor, level, pos, state);
    }

    @Inject(method = "emptyContents", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectEmpty(Player actor, Level level, BlockPos target, BlockHitResult hit,
            CallbackInfoReturnable<Boolean> callback) {
        if (actor != null && !PlayerMutationContext.canBuild(actor, level, target)) {
            callback.setReturnValue(false);
        }
    }
}