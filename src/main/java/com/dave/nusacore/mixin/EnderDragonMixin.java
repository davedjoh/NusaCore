package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The dragon's wall breaking is judged at each removed block. */
@Mixin(targets = "net.minecraft.world.entity.boss.enderdragon.EnderDragon")
abstract class EnderDragonMixin {
    @Redirect(method = "checkWalls(Lnet/minecraft/world/phys/AABB;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean nusacore$protectMutation(Level level, BlockPos target, boolean moving) {
        ClaimProtection protection = ProtectionRuntime.get();
        return (protection == null || protection.canEnvironmentModify(level, target)) && level.removeBlock(target, moving);
    }
}