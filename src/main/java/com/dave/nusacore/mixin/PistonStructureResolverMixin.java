package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Stops a piston from moving or destroying blocks across a claim border.
 *
 * <p>Vanilla resolves the whole movement before it touches the world, and that resolved plan is exactly what the
 * check needs. Returning {@code false} from {@code resolve} makes the piston behave as if it were blocked, so no
 * block is moved and nothing is dropped. The check covers both ends of the move: every block that leaves its
 * position and every position it lands on must be both unclaimed or both in the same claim. Without the destination,
 * a piston just outside a claim could shove an unclaimed block into it, and without the source rule, a piston inside
 * a claim could shove a claimed block out into the wilderness.
 */
@Mixin(PistonStructureResolver.class)
abstract class PistonStructureResolverMixin {
    @Shadow
    @Final
    private Level level;

    @Shadow
    @Final
    private BlockPos pistonPos;

    @Shadow
    @Final
    private Direction pushDirection;

    @Shadow
    @Final
    private List<BlockPos> toPush;

    @Shadow
    @Final
    private List<BlockPos> toDestroy;

    @Inject(method = "resolve", at = @At("RETURN"), cancellable = true)
    private void nusacore$protectPiston(CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValue()) {
            return;
        }
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null
                && !protection.canPiston(level, pistonPos, pushDirection, toPush, toDestroy)) {
            callback.setReturnValue(false);
        }
    }
}
