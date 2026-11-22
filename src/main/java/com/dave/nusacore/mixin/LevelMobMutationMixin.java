package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.PlayerMutationContext;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Checks the final write overloads before drops, events, or block changes occur. */
@Mixin(Level.class)
abstract class LevelMobMutationMixin {
    @Shadow public abstract ResourceKey<Level> dimension();

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"), cancellable = true)
    private void nusacore$protectWrite(BlockPos target, BlockState state, int flags, int recursion,
            CallbackInfoReturnable<Boolean> callback) {
        if (!PlayerMutationContext.canWrite(dimension(), target)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
            at = @At("HEAD"), cancellable = true)
    private void nusacore$protectMobDestroy(BlockPos target, boolean drops, Entity actor, int recursion,
            CallbackInfoReturnable<Boolean> callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (!PlayerMutationContext.canWrite(dimension(), target)
                || actor instanceof Mob && protection != null
                        && !protection.canEnvironmentModify(dimension().location().toString(), target)) {
            callback.setReturnValue(false);
        }
    }
}