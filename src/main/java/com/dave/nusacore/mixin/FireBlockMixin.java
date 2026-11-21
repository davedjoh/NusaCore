package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stops fire from destroying blocks in a claim, from spreading into one, and from spreading out of one.
 *
 * <p>Vanilla lights a neighbour through two separate calls, and each is judged on a different position:
 * <ul>
 *   <li>{@code checkBurnOut} consumes the flammable block at its own position, or primes the TNT there. That
 *       position is the destination of a spread, so a claimed one is refused.</li>
 *   <li>{@code getIgniteOdds} is asked once per candidate neighbour and the spread loop places the flame itself.
 *       Returning zero is vanilla's own "this position does not catch fire", so the loop moves on without placing
 *       anything. Again the position is the destination.</li>
 *   <li>Neither call receives the flame doing the spreading. That flame is {@code tick}'s own position, so the source
 *       is checked by intercepting the spread calls rather than by reading their arguments.</li>
 * </ul>
 *
 * <p>The result is that a flame inside a claim lights nothing at all — not deeper into the claim, not the wilderness
 * outside it, and not the claim next door — while still aging and going out normally, because the calls that age it
 * are left alone.
 */
@Mixin(FireBlock.class)
abstract class FireBlockMixin {
    /** Stops fire from consuming a claimed block, and from priming a claimed TNT. */
    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectBurnOut(Level level, BlockPos pos, int chance, RandomSource random, int age,
            CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canFire(level, pos)) {
            callback.cancel();
        }
    }

    /**
     * Stops a flame from igniting a neighbour that may not catch fire.
     *
     * <p>The zero is the same answer vanilla gives for a neighbour that is not flammable, so the loop simply tries
     * the next candidate. Nothing is placed, and the flame that asked is not disturbed.
     */
    @Inject(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"), cancellable = true)
    private void nusacore$protectIgniteTarget(LevelReader levelReader, BlockPos target,
            CallbackInfoReturnable<Integer> callback) {
        if (callback.getReturnValue() <= 0 || !(levelReader instanceof Level level)) {
            return;
        }
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canFire(level, target)) {
            callback.setReturnValue(0);
        }
    }

    /**
     * Stops a flame inside a claim from reaching any neighbour, whatever that neighbour's own state is.
     *
     * <p>Cancelling skips that one spread attempt; the flame still ages and disappears, because the age update later
     * in {@code tick} is a different call.
     */
    @Inject(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/FireBlock;checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;I)V"),
            cancellable = true)
    private void nusacore$protectSpreadFromAClaim(BlockState state, ServerLevel level, BlockPos pos,
            RandomSource random, CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canFireSpread(level, pos)) {
            callback.cancel();
        }
    }

    /**
     * Stops a flame inside a claim from igniting a neighbour the spread loop already judged eligible.
     *
     * <p>The two {@code setBlock} calls in {@code tick} are the flame's own age update and then the ignited
     * neighbour, so only the second is cancelled: a claim's own fireplace must still burn down and go out.
     */
    @Inject(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                    ordinal = 1),
            cancellable = true)
    private void nusacore$protectIgniteFromAClaim(BlockState state, ServerLevel level, BlockPos pos,
            RandomSource random, CallbackInfo callback) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection != null && !protection.canFireSpread(level, pos)) {
            callback.cancel();
        }
    }
}
