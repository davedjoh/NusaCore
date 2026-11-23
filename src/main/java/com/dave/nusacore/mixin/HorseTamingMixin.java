package com.dave.nusacore.mixin;

import com.dave.nusacore.core.horse.HorseCapRules;
import com.dave.nusacore.server.horse.HorseCap;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Refuses a taming when the player already owns the maximum number of horses.
 *
 * <p>The refusal is at the head of {@code tameWithName}, before the tamed flag and the owner are written, so a refused
 * taming leaves the animal exactly as it was: wild, unowned, and tameable again later. That is the whole reason the cap
 * is not enforced in {@code setOwnerUUID} — cancelling there would leave a horse marked tamed with no owner, which is a
 * state the player cannot recover from.
 *
 * <p>{@code priority = 1500} puts this after the horse mod's own creative-taming injection, so a staff member in
 * creative mode is refused too rather than taming instantly around the cap.
 */
@Mixin(value = AbstractHorse.class, priority = 1500)
abstract class HorseTamingMixin {

    @Inject(method = "tameWithName", at = @At("HEAD"), cancellable = true)
    private void nusacore$refuseOverCap(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        AbstractHorse horse = (AbstractHorse) (Object) this;
        if (horse.isTamed()) {
            // Vanilla answers false here anyway; nothing to refuse and nothing to announce.
            return;
        }
        HorseCapRules.Decision decision;
        try {
            decision = HorseCap.decide(serverPlayer);
        } catch (RuntimeException failure) {
            // A decision that cannot be made must not block a taming.
            return;
        }
        if (decision.allowed()) {
            return;
        }
        serverPlayer.sendSystemMessage(HorseCap.refusalMessage());
        cir.setReturnValue(false);
    }
}
