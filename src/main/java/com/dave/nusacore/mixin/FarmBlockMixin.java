package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A mob trampling farmland is refused; a player and environmental fall damage keep vanilla rules. */
@Mixin(FarmBlock.class)
abstract class FarmBlockMixin {
    @Inject(method = "turnToDirt(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V",
            at = @At("HEAD"), cancellable = true)
    private static void nusacore$protectTrampling(Entity actor, BlockState state, Level level, BlockPos target,
            CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (actor instanceof Mob && protection != null && !protection.canEnvironmentModify(level, target)) {
            callback.cancel();
        }
    }
}