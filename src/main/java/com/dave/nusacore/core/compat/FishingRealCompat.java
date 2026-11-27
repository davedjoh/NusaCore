package com.dave.nusacore.core.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Keeps Fishing Real from turning a fish into a live entity before Stardew Fishing's minigame has had its say.
 *
 * <p>Both mods hook the same vanilla method, in the wrong order. Fishing Real converts the rolled loot to an entity
 * immediately after {@code LootTable.getRandomItems}, and Stardew Fishing intercepts a few instructions later to open
 * its minigame. Left alone the fish is already swimming by the time the bar appears, so the minigame decides nothing:
 * winning and losing both leave the same fish in the water.
 *
 * <p>This class marks the stretch of {@code FishingHook.retrieve} that rolls the loot. Fishing Real's conversion asks
 * {@link #deferredToMinigame} whether the stack belongs to the minigame, and only inside that stretch is the answer
 * "leave it alone". The conversion Stardew Fishing performs itself after a won minigame runs outside the stretch, so
 * the fish still arrives as a real entity — just at the moment the player earned it.
 *
 * <p>The stretch is a time window rather than a stack frame, because a Mixin injection cannot wrap a method in
 * {@code try/finally}. A window that is never closed — an exception thrown inside {@code retrieve} — would otherwise
 * disable the patch for the rest of the server run, so it expires after {@link #WINDOW_NANOS} instead. Two seconds is
 * four orders of magnitude longer than a retrieve takes and still short enough that a leaked window cannot affect the
 * next cast.
 *
 * <p>Known limitation: if a player has turned the minigame off with {@code /stardew_fishing toggle_minigame}, the
 * reward is deferred and never converted, so that player receives the fish as an item. The server has no player in
 * that state, and the fix is to turn the minigame back on rather than to reorder the mods at runtime.
 */
public final class FishingRealCompat {

    /** How long a retrieve window may stay open before it is treated as leaked. */
    static final long WINDOW_NANOS = 2_000_000_000L;

    /** Stardew Fishing's own tag for the items that open the minigame. Empty when that mod is absent. */
    private static final TagKey<Item> MINIGAME_REWARDS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("stardew_fishing", "starts_minigame"));

    /** {@code System.nanoTime()} of the open window, or {@link Long#MIN_VALUE} when no window is open. */
    private static volatile long windowOpenedAt = Long.MIN_VALUE;

    private FishingRealCompat() {
    }

    /** Called from the head of {@code FishingHook.retrieve}. */
    public static void openRetrieveWindow() {
        windowOpenedAt = System.nanoTime();
    }

    /** Called from every return of {@code FishingHook.retrieve}. */
    public static void closeRetrieveWindow() {
        windowOpenedAt = Long.MIN_VALUE;
    }

    /** Test seam: backdates the open window so the expiry branch is reachable without sleeping. */
    static void backdateWindow(long ageNanos) {
        windowOpenedAt = System.nanoTime() - ageNanos;
    }

    /** True while a {@code FishingHook.retrieve} call is running, and false once a window has leaked. */
    public static boolean retrieveInProgress() {
        long openedAt = windowOpenedAt;
        if (openedAt == Long.MIN_VALUE) {
            return false;
        }
        if (System.nanoTime() - openedAt > WINDOW_NANOS) {
            windowOpenedAt = Long.MIN_VALUE;
            return false;
        }
        return true;
    }

    /**
     * Whether Fishing Real must leave this stack for the minigame to hand out.
     *
     * <p>Both mods present is a precondition rather than an assumption: without Stardew Fishing the tag is empty and
     * the answer would be false anyway, but naming it here keeps the decision readable and testable without a
     * registry.
     */
    public static boolean deferredToMinigame(ItemStack stack, boolean retrieveInProgress, boolean minigameInstalled) {
        if (!retrieveInProgress || !minigameInstalled || stack == null || stack.isEmpty()) {
            return false;
        }
        return stack.is(MINIGAME_REWARDS);
    }

    /** Whether Stardew Fishing is on this side of the game. Read on demand so the class can load without the loader. */
    public static boolean minigameInstalled() {
        return FabricLoader.getInstance().isModLoaded("stardew_fishing");
    }
}
