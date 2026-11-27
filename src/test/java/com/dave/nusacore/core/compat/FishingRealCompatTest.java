package com.dave.nusacore.core.compat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The decision that keeps Fishing Real from converting a fish before Stardew Fishing's minigame decides its fate.
 *
 * <p>Only the state machine is exercised here. Whether a real {@code ItemStack} carries
 * {@code stardew_fishing:starts_minigame} needs a bootstrapped registry, and a stack of {@code null} is the one input
 * that answers that question without one: it can never be a minigame reward, so every branch that returns true for a
 * real fish returns false here. What these cases pin is the part that has no registry behind it — that the patch is
 * inert outside the retrieve window and inert without the minigame mod installed.
 */
class FishingRealCompatTest {

    @AfterEach
    void closeAnyOpenWindow() {
        FishingRealCompat.closeRetrieveWindow();
    }

    @Test
    void nothingIsDeferredWhileNoRetrieveIsRunning() {
        FishingRealCompat.closeRetrieveWindow();
        assertFalse(FishingRealCompat.deferredToMinigame(null, FishingRealCompat.retrieveInProgress(), true));
        assertFalse(FishingRealCompat.deferredToMinigame(null, false, true));
    }

    @Test
    void nothingIsDeferredWithoutTheMinigameMod() {
        FishingRealCompat.openRetrieveWindow();
        assertFalse(FishingRealCompat.deferredToMinigame(null, FishingRealCompat.retrieveInProgress(), false));
    }

    @Test
    void anAbsentStackIsNeverAMinigameReward() {
        FishingRealCompat.openRetrieveWindow();
        assertTrue(FishingRealCompat.retrieveInProgress());
        assertFalse(FishingRealCompat.deferredToMinigame(null, FishingRealCompat.retrieveInProgress(), true));
    }

    @Test
    void theWindowOpensOnRetrieveAndClosesOnReturn() {
        FishingRealCompat.closeRetrieveWindow();
        assertFalse(FishingRealCompat.retrieveInProgress());
        FishingRealCompat.openRetrieveWindow();
        assertTrue(FishingRealCompat.retrieveInProgress());
        FishingRealCompat.closeRetrieveWindow();
        assertFalse(FishingRealCompat.retrieveInProgress());
    }

    @Test
    void aLeakedWindowExpiresInsteadOfDisablingThePatchForever() {
        FishingRealCompat.openRetrieveWindow();
        FishingRealCompat.backdateWindow(FishingRealCompat.WINDOW_NANOS + 1_000_000L);
        assertFalse(FishingRealCompat.retrieveInProgress(),
                "an unclosed window must not outlive the retrieve that opened it");
        assertFalse(FishingRealCompat.deferredToMinigame(null, FishingRealCompat.retrieveInProgress(), true));
    }
}
