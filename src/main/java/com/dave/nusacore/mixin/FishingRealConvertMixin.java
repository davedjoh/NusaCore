package com.dave.nusacore.mixin;

import com.dave.nusacore.core.compat.FishingRealCompat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes Fishing Real hand a minigame fish back to Stardew Fishing instead of spawning it before the player plays.
 *
 * <p>{@code FishingReal.convertItemStack} is the single conversion point: Fishing Real calls it from its own
 * {@code FishingHook.retrieve} hook, and Stardew Fishing calls the same method from
 * {@code FishingRealProxy.fishUpEntity} when it pays out a won minigame. Returning {@code null} is Fishing Real's own
 * "nothing to convert" answer — its caller then leaves the stack untouched, so the fish stays in the loot list that
 * Stardew Fishing is about to read.
 *
 * <p>Because both callers share the method, the decision cannot be "is this a fish": it has to be "is this the
 * premature conversion". {@link FishingRealCompat} answers that from the retrieve window, which is open only for the
 * first caller. The payout after a won minigame therefore still becomes a real entity.
 *
 * <p>Targeted by name with {@code require = 0}, because Fishing Real is suggested rather than required: this class
 * must not be a compile dependency, and a version of that mod without this method should cost the ordering, not the
 * server.
 */
@Mixin(targets = "koala.fishingreal.FishingReal")
abstract class FishingRealConvertMixin {

    @Inject(method = "convertItemStack", at = @At("HEAD"), cancellable = true, require = 0)
    private static void nusacore$deferToMinigame(ItemStack stack, Player player, Vec3 hookPosition,
            CallbackInfoReturnable<Entity> callback) {
        boolean defer = FishingRealCompat.deferredToMinigame(stack, FishingRealCompat.retrieveInProgress(),
                FishingRealCompat.minigameInstalled());
        if (defer) {
            callback.setReturnValue(null);
        }
    }
}
