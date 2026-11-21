package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stops a claimed position from setting an entity alight.
 *
 * <p>{@code BaseFireBlock.fireIgnite} is the single vanilla entry point that puts an entity on fire, and it is
 * reached from a block effect consumer, so no callback exposes it. The entity it receives is the one catching fire,
 * not whoever lit the flame, and the flame has no owner at all: it is the fire block the entity is standing in.
 *
 * <p>With no actor to weigh, the rule is the one {@link ClaimProtection#canIgnite} already states for an unattributed
 * flame — a claimed position refuses. A fire beside unclaimed ground still burns whatever walks into it, and death
 * by fire, item destruction, and every other fire-adjacent vanilla behaviour is untouched, because this cancels the
 * act of catching fire rather than any damage.
 */
@Mixin(BaseFireBlock.class)
abstract class BaseFireBlockMixin {
    @Inject(method = "fireIgnite", at = @At("HEAD"), cancellable = true)
    private static void nusacore$protectIgnite(Entity entity, CallbackInfo callback) {
        if (!(entity.level() instanceof Level level)) {
            return;
        }
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return;
        }
        BlockPos pos = BlockPos.containing(entity.getX(), entity.getY(), entity.getZ());
        if (!protection.canIgnite(null, false, ClaimKeys.dimensionOf(level), pos)) {
            callback.cancel();
        }
    }
}