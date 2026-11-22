package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.world.entity.ai.goal.DoorInteractGoal;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A zombie breaking a door is checked at the door, not at the zombie. */
@Mixin(targets = "net.minecraft.world.entity.ai.goal.BreakDoorGoal")
abstract class BreakDoorGoalMixin extends DoorInteractGoal {
    protected BreakDoorGoalMixin(net.minecraft.world.entity.Mob mob) {
        super(mob);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectMutation(CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canEnvironmentModify(mob.level(), doorPos)) {
            callback.cancel();
        }
    }
}