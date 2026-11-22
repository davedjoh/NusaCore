package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.entity.PathfinderMob;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A turtle laying eggs cannot add the egg block inside a claim. */
@Mixin(targets = "net.minecraft.world.entity.animal.Turtle$TurtleLayEggGoal")
abstract class TurtleLayEggGoalMixin extends MoveToBlockGoal {
    protected TurtleLayEggGoalMixin(PathfinderMob mob, double speed, int range) {
        super(mob, speed, range);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectLaying(CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canEnvironmentModify(mob.level(), blockPos.above())) {
            callback.cancel();
        }
    }
}