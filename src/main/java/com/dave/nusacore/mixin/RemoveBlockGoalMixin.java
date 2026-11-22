package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A mob goal that removes a block is judged at that block, never at the mob's own position. */
@Mixin(RemoveBlockGoal.class)
abstract class RemoveBlockGoalMixin {
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean nusacore$protectRemoval(Level level, BlockPos target, boolean moving) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.removeBlock(target, moving);
    }
}