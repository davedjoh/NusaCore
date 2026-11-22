package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Stops a claimed position from setting an entity alight.
 *
 * <p>{@code BaseFireBlock.entityInside} is the 1.21.1 entry point that puts an entity on fire. The entity it receives
 * is the one catching fire, not whoever lit the flame, and the flame has no owner at all.
 *
 * <p>The two fire-setting calls are redirected narrowly. Contact damage and the superclass call remain vanilla, while
 * claimed fire blocks no longer accumulate fire ticks or invoke the ignition timer.
 */
@Mixin(BaseFireBlock.class)
abstract class BaseFireBlockMixin {
    @Redirect(method = "entityInside", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;setRemainingFireTicks(I)V"))
    private void nusacore$protectTicks(Entity entity, int ticks, BlockState state, Level level, BlockPos pos,
            Entity entering) {
        if (!(level instanceof ServerLevel serverLevel) || nusacore$canIgnite(serverLevel, pos)) {
            entity.setRemainingFireTicks(ticks);
        }
    }

    @Redirect(method = "entityInside", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"))
    private void nusacore$protectIgnite(Entity entity, float seconds, BlockState state, Level level, BlockPos pos,
            Entity entering) {
        if (!(level instanceof ServerLevel serverLevel) || nusacore$canIgnite(serverLevel, pos)) {
            entity.igniteForSeconds(seconds);
        }
    }

    @Unique
    private static boolean nusacore$canIgnite(ServerLevel level, BlockPos pos) {
        ClaimProtection protection = ProtectionRuntime.get();
        return protection == null || protection.canIgnite(null, false, ClaimKeys.dimensionOf(level), pos);
    }
}
