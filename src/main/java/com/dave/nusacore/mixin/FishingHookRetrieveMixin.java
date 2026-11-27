package com.dave.nusacore.mixin;

import com.dave.nusacore.core.compat.FishingRealCompat;

import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Marks the stretch of {@code FishingHook.retrieve} in which the loot table is rolled.
 *
 * <p>Fishing Real converts that loot into entities a few instructions after the roll, and Stardew Fishing decides
 * whether to open its minigame a few instructions after that. Both hooks live inside {@code retrieve}, so the only
 * place a patch can tell them apart is here: while this method runs, a Fishing Real conversion is the premature one.
 * {@link FishingRealCompat} owns the flag and the reason it expires.
 *
 * <p>The injections are {@code require = 0} although the config is strict. Losing this hook costs the fish ordering,
 * not protection: Fishing Real would convert early again and the minigame would stop deciding the outcome. That is a
 * cosmetic regression, so a Minecraft update that renames {@code retrieve} should not stop the server.
 */
@Mixin(FishingHook.class)
abstract class FishingHookRetrieveMixin {

    @Inject(method = "retrieve", at = @At("HEAD"), require = 0)
    private void nusacore$openRetrieveWindow(ItemStack rod, CallbackInfoReturnable<Integer> callback) {
        FishingRealCompat.openRetrieveWindow();
    }

    @Inject(method = "retrieve", at = @At("RETURN"), require = 0)
    private void nusacore$closeRetrieveWindow(ItemStack rod, CallbackInfoReturnable<Integer> callback) {
        FishingRealCompat.closeRetrieveWindow();
    }
}
