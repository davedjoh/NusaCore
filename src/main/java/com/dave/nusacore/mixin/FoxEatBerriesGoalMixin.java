package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A fox reaching a berry bush is stopped before the bush is picked or replaced. */
@Mixin(targets = "net.minecraft.world.entity.animal.Fox$FoxEatBerriesGoal")
abstract class FoxEatBerriesGoalMixin extends MoveToBlockGoal {
    protected FoxEatBerriesGoalMixin(net.minecraft.world.entity.PathfinderMob mob, double speed, int range) {
        super(mob, speed, range);
    }

    @Inject(method = "onReachedTarget()V", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectMutation(CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canEnvironmentModify(mob.level(), blockPos)) {
            callback.cancel();
        }
    }
}