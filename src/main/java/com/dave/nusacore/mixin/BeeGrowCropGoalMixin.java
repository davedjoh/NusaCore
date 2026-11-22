package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A bee growing a crop is a bonemeal effect and a state write, both judged at the crop. */
@Mixin(targets = "net.minecraft.world.entity.animal.Bee$BeeGrowCropGoal")
abstract class BeeGrowCropGoalMixin {
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BonemealableBlock;performBonemeal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void nusacore$protectGrowth(BonemealableBlock crop, ServerLevel level, RandomSource random, BlockPos target,
            BlockState state) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null || protection.canEnvironmentModify(level, target)) {
            crop.performBonemeal(level, random, target, state);
        }
    }

    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean nusacore$protectMutation(Level level, BlockPos target, BlockState state) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.setBlockAndUpdate(target, state);
    }
}