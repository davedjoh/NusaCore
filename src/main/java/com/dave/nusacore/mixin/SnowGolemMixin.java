package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A snow golem leaving a snow trail cannot add snow inside a claim. */
@Mixin(targets = "net.minecraft.world.entity.animal.SnowGolem")
abstract class SnowGolemMixin {
    @Redirect(method = "aiStep()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean nusacore$protectMutation(Level level, BlockPos target, BlockState state) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.setBlockAndUpdate(target, state);
    }
}