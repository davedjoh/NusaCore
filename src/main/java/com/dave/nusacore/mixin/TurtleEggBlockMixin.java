package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A mob trampling turtle eggs is refused; players and environmental damage keep vanilla rules. */
@Mixin(TurtleEggBlock.class)
abstract class TurtleEggBlockMixin {
    @Inject(method = "destroyEgg(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;I)V",
            at = @At("HEAD"), cancellable = true)
    private void nusacore$protectTrampling(Level level, BlockState state, BlockPos target, Entity actor, int chance,
            CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (actor instanceof Mob && protection != null && !protection.canEnvironmentModify(level, target)) {
            callback.cancel();
        }
    }
}