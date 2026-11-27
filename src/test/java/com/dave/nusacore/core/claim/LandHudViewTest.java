package com.dave.nusacore.core.claim;

import org.junit.jupiter.api.Test;
import com.dave.nusacore.core.currency.CurrencyHudState;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class LandHudViewTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID viewer = UUID.randomUUID();
    private final Claim claim = Claim.created(ClaimKey.fromChunk("minecraft:overworld", 0, 0),
            ClaimOwner.player(owner), Instant.EPOCH);

    @Test void waitingIsNotUnclaimed() {
        var chip = LandHudView.chip(false, null, viewer, 0);
        assertEquals(ClaimMenuView.Status.UNKNOWN, chip.status());
    }
    @Test void wildernessAndAdminAreDistinct() {
        assertEquals(ClaimMenuView.Status.WILDERNESS, LandHudView.chip(true, null, viewer, 0).status());
        var admin = LandHudView.chip(true, Claim.created(claim.key(), ClaimOwner.ADMIN, Instant.EPOCH), viewer, 0);
        assertEquals(ClaimMenuView.Status.ADMIN, admin.status());
    }
    @Test void ownerSeesCountNotNames() {
        var one = claim.withTrust(viewer, Set.of(TrustedPermission.BUILD));
        var chip = LandHudView.chip(true, one, owner, 1);
        assertEquals(ClaimMenuView.Status.OWN, chip.status());
        assertTrue(chip.detail().contains("1"));
        assertFalse(chip.detail().contains(viewer.toString()), "the chip is one line and carries no names");
    }
    @Test void trustedViewerSeesScopes() {
        var trusted = claim.withTrust(viewer, Set.of(TrustedPermission.BUILD, TrustedPermission.USE));
        var chip = LandHudView.chip(true, trusted, viewer, 0);
        assertEquals(ClaimMenuView.Status.OTHER, chip.status());
        assertTrue(chip.detail().contains("build"));
        assertTrue(chip.detail().contains("use"));
    }
    @Test void untrustedViewerSeesNoAccess() {
        var chip = LandHudView.chip(true, claim, viewer, 0);
        assertEquals(ClaimMenuView.Status.OTHER, chip.status());
        assertFalse(chip.detail().contains("build"));
    }
    @Test void detailIsBounded() {
        assertThrows(IllegalArgumentException.class,
                () -> new LandHudView.Chip(ClaimMenuView.Status.OWN, "x".repeat(65), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new LandHudView.Chip(ClaimMenuView.Status.OWN, "", -1));
    }

    /* ---------- client-side gate ---------- */

    @Test void hudStateIgnoresIdenticalAnswersAndTracksChunks() {
        var state = new ClaimHudState();
        assertFalse(state.hasAnswer());
        assertTrue(state.accept("minecraft:overworld", 1, 2, ClaimMenuView.Status.OWN, "x", 1,
                CurrencyHudState.HIDDEN, 0));
        assertFalse(state.accept("minecraft:overworld", 1, 2, ClaimMenuView.Status.OWN, "x", 1,
                CurrencyHudState.HIDDEN, 0),
                "an identical answer is not a redraw");
        assertTrue(state.accept("minecraft:overworld", 1, 3, ClaimMenuView.Status.WILDERNESS, "y", 1,
                CurrencyHudState.READY, Long.MAX_VALUE));
        assertTrue(state.describes("minecraft:overworld", 1, 3));
        assertFalse(state.describes("minecraft:overworld", 1, 2), "a chip for the previous chunk is stale");
        assertFalse(state.describes("minecraft:the_nether", 1, 3));
        state.reset();
        assertFalse(state.hasAnswer());
    }
    @Test void hudStateClampsNegativeCounts() {
        var state = new ClaimHudState();
        state.accept("minecraft:overworld", 0, 0, ClaimMenuView.Status.WILDERNESS, null, -5,
                CurrencyHudState.LOADING, 0);
        assertEquals(0, state.ownedClaimCount());
        assertEquals("", state.detail());
    }

    @Test void walletIsViewerScopedAndChangesRedrawEvenWhenChunkDoesNot() {
        var state = new ClaimHudState();
        assertTrue(state.accept("minecraft:overworld", 0, 0, ClaimMenuView.Status.WILDERNESS, "x", 0,
                CurrencyHudState.READY, 0));
        assertFalse(state.accept("minecraft:overworld", 0, 0, ClaimMenuView.Status.WILDERNESS, "x", 0,
                CurrencyHudState.READY, 0));
        assertTrue(state.accept("minecraft:overworld", 0, 0, ClaimMenuView.Status.WILDERNESS, "x", 0,
                CurrencyHudState.READY, Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, state.scripBalance());
        assertTrue(state.accept("minecraft:overworld", 0, 0, ClaimMenuView.Status.WILDERNESS, "x", 0,
                CurrencyHudState.HIDDEN, 0));
        assertEquals(0, state.scripBalance());
    }
}
