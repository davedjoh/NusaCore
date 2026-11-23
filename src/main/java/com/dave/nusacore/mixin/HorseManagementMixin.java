package com.dave.nusacore.mixin;

import com.dave.nusacore.core.revival.RevivalRules;
import com.dave.nusacore.server.revival.RevivalFee;

import net.minecraft.server.level.ServerPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Charges the revival fee on the third-party revive button.
 *
 * <p>{@code icy.betterhorses.net.HorseManagement.revive(ServerPlayer, UUID)} is a public static method that returns its
 * own {@code Outcome} record. It is targeted by name so this class compiles without that mod on the classpath, and every
 * injection uses {@code require = 0}: if the target method ever changes shape, mixin logs a warning and NusaCore simply
 * does not charge, rather than failing the game.
 *
 * <p>Two injections, not one, because a single one cannot be both safe and correct:
 * <ul>
 *   <li>{@code HEAD} refuses the revival when the wallet cannot cover the price, before anything is spawned.</li>
 *   <li>{@code RETURN} charges only when the third-party call reported success, so Scrip is never taken for a revival
 *       that failed on its own terms — a missing horse, no XP levels, an unsafe landing spot.</li>
 * </ul>
 * Nothing can spend the player's Scrip between the two, because the whole call happens inside one server tick.
 *
 * <p>The returned {@code Outcome} is read reflectively for the same reason the target is named: NusaCore has no compile
 * dependency on that mod.
 */
@Mixin(targets = "icy.betterhorses.net.HorseManagement")
public abstract class HorseManagementMixin {

    /** The reflective handle to {@code Outcome.fail(String)}, resolved once. */
    private static volatile Method nusacore$failFactory;

    /** The reflective handle to {@code Outcome.ok()}, resolved once. */
    private static volatile Method nusacore$okReader;

    @Inject(method = "revive", at = @At("HEAD"), cancellable = true, require = 0)
    private static void nusacore$refuseWithoutScrip(ServerPlayer player, UUID horseId,
            CallbackInfoReturnable<Object> cir) {
        RevivalRules.Decision decision;
        try {
            decision = RevivalFee.decide(player);
        } catch (RuntimeException failure) {
            // A decision that cannot be made must not block a revival.
            return;
        }
        if (decision.allowed()) {
            return;
        }
        Object refusal = nusacore$refusal();
        if (refusal == null) {
            // Could not build the mod's own failure value; let the revival through rather than break it.
            return;
        }
        player.sendSystemMessage(RevivalFee.refusedMessage());
        cir.setReturnValue(refusal);
    }

    @Inject(method = "revive", at = @At("RETURN"), require = 0)
    private static void nusacore$chargeForRevival(ServerPlayer player, UUID horseId,
            CallbackInfoReturnable<Object> cir) {
        if (!nusacore$succeeded(cir.getReturnValue())) {
            return;
        }
        try {
            RevivalFee.charge(player, horseId);
        } catch (RuntimeException failure) {
            // The horse is already back; a failed charge must not undo that or crash the tick.
        }
    }

    /** True when the third-party outcome reported success. An unreadable value counts as failure. */
    private static boolean nusacore$succeeded(Object outcome) {
        if (outcome == null) {
            return false;
        }
        try {
            Method reader = nusacore$okReader;
            if (reader == null) {
                reader = outcome.getClass().getMethod("ok");
                reader.setAccessible(true);
                nusacore$okReader = reader;
            }
            return Boolean.TRUE.equals(reader.invoke(outcome));
        } catch (ReflectiveOperationException | RuntimeException unreadable) {
            return false;
        }
    }

    /** Builds the mod's own failure value, or {@code null} when it cannot be built. */
    private static Object nusacore$refusal() {
        try {
            Method factory = nusacore$failFactory;
            if (factory == null) {
                Class<?> outcome = Class.forName("icy.betterhorses.net.HorseManagement$Outcome");
                factory = outcome.getMethod("fail", String.class);
                factory.setAccessible(true);
                nusacore$failFactory = factory;
            }
            return factory.invoke(null, "message.icys-better-horses.manage.failed");
        } catch (ReflectiveOperationException | RuntimeException unbuildable) {
            return null;
        }
    }
}
