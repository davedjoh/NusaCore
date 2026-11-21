package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stops a dispenser from firing across a claim border in either direction.
 *
 * <p>A dispenser has no player actor, so the rule is that its output may not cross a claim border. A dispenser and
 * the block it fires at must be both unclaimed or both in the same claim, so a dispenser inside a claim may still
 * fire within it but not out of it. Anything the dispenser launches that travels further, such as an arrow, is then
 * judged again by the projectile mixin at the block it reaches.
 */
@Mixin(DispenserBlock.class)
abstract class DispenserBlockMixin {
    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectDispense(ServerLevel level, BlockState state, BlockPos pos, CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return;
        }
        Direction facing = state.getValue(DispenserBlock.FACING);
        if (!protection.canDispense(level, pos, pos.relative(facing))) {
            callback.cancel();
        }
    }
}
