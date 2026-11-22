package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.npc.Villager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A villager harvesting or replanting is judged at the crop, not at the villager. */
@Mixin(HarvestFarmland.class)
abstract class HarvestFarmlandMixin {
    @Shadow private BlockPos aboveFarmlandPos;

    @Inject(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            at = @At("HEAD"), cancellable = true)
    private void nusacore$protectHarvest(ServerLevel level, Villager villager, long time, CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (aboveFarmlandPos != null && protection != null
                && !protection.canEnvironmentModify(level, aboveFarmlandPos)) {
            callback.cancel();
        }
    }
}