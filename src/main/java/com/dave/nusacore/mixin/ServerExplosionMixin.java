package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps explosion block destruction and fire placement claim-aware without changing entity effects. */
@Mixin(Explosion.class)
abstract class ServerExplosionMixin {
    @Shadow @Final private Level level;

    @Inject(method = "finalizeExplosion", at = @At("HEAD"))
    private void nusacore$filterFinalizedBlocks(boolean spawnParticles, CallbackInfo callback) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) return;
        Explosion explosion = (Explosion) (Object) this;
        Entity source = nusacore$sourceFor(explosion);
        explosion.getToBlow().removeIf(pos -> !protection.canExplode(serverLevel, pos, source));
    }

    @Redirect(method = "finalizeExplosion", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean nusacore$filterFire(Level level, BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel serverLevel) {
            ClaimProtection protection = ProtectionRuntime.get();
            if (protection != null) {
                Explosion explosion = (Explosion) (Object) this;
                Entity source = nusacore$sourceFor(explosion);
                if (!protection.canFire(serverLevel, pos, source)) return false;
            }
        }
        return level.setBlockAndUpdate(pos, state);
    }

    @Unique
    private static Entity nusacore$sourceFor(Explosion explosion) {
        Entity indirect = explosion.getIndirectSourceEntity();
        return indirect != null ? indirect : explosion.getDirectSourceEntity();
    }
}
