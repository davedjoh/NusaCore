package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A rabbit raiding a carrot crop is stopped before the crop is eaten. */
@Mixin(targets = "net.minecraft.world.entity.animal.Rabbit$RaidGardenGoal")
abstract class RabbitRaidGardenGoalMixin extends MoveToBlockGoal {
    protected RabbitRaidGardenGoalMixin(net.minecraft.world.entity.PathfinderMob mob, double speed, int range) {
        super(mob, speed, range);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectMutation(CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canEnvironmentModify(mob.level(), blockPos.above())) {
            callback.cancel();
        }
    }
}