package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.EatBlockGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Sheep and rabbits eat grass and turn it to dirt; both writes are judged at the eaten block. */
@Mixin(EatBlockGoal.class)
abstract class EatBlockGoalMixin {
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean nusacore$protectEating(Level level, BlockPos target, boolean drops) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.destroyBlock(target, drops);
    }

    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean nusacore$protectGrazing(Level level, BlockPos target, BlockState state, int flags) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.setBlock(target, state, flags);
    }
}