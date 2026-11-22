package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Waking friends breaks infested blocks; both the removal and the replacement are guarded. */
@Mixin(targets = "net.minecraft.world.entity.monster.Silverfish$SilverfishWakeUpFriendsGoal")
abstract class SilverfishWakeUpGoalMixin {
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"))
    private boolean nusacore$protectBreak(Level level, BlockPos target, boolean drops, Entity actor) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target))
                && level.destroyBlock(target, drops, actor);
    }

    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean nusacore$protectMutation(Level level, BlockPos target, BlockState state, int flags) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.setBlock(target, state, flags);
    }
}