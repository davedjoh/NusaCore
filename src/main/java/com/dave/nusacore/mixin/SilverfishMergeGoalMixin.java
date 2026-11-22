package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.entity.monster.Silverfish$SilverfishMergeWithStoneGoal")
abstract class SilverfishMergeGoalMixin extends RandomStrollGoal {
    protected SilverfishMergeGoalMixin(PathfinderMob mob, double speed) {
        super(mob, speed);
    }

    @Inject(method = "start()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/LevelAccessor;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            cancellable = true)
    private void nusacore$protectMutation(CallbackInfo callback, @Local(ordinal = 0) BlockPos target) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canEnvironmentModify(mob.level(), target)) {
            // Cancel the enclosing action too: no infested block and no discarded silverfish.
            callback.cancel();
        }
    }
}