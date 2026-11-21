package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuInteractionState.Form;
import com.dave.nusacore.core.ui.MenuInteractionState.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MenuInteractionStateTest {
    private static final Location HERE = new Location("minecraft:overworld", 1, -2);
    private static final Location THERE = new Location("minecraft:overworld", 2, -2);

    @Test void snapshotsAndForeignResultsNeverFinishThePendingRequest() {
        var state = new MenuInteractionState(12, 1, HERE);
        state.openForm(Form.TRUST, "ActualPlayerInput");
        long request = state.beginRequest(100);
        assertTrue(state.acceptSnapshot(12, 2, HERE));
        assertTrue(state.pending());
        assertFalse(state.canMutate());
        assertFalse(state.acceptResult(13, request, true));
        assertFalse(state.acceptResult(12, request + 1, true));
        assertTrue(state.acceptResult(12, request, true));
        assertFalse(state.pending());
        assertTrue(state.canMutate());
        assertEquals(Form.NONE, state.form());
        assertTrue(state.beginRequest(200) > request);
    }

    @Test void successBeforeSnapshotBlocksAnotherMutationUntilCommittedStateArrives() {
        var state = new MenuInteractionState(12, 3, HERE);
        long request = state.beginRequest(0);
        assertTrue(state.acceptResult(12, request, true));
        assertTrue(state.awaitingSnapshot());
        assertFalse(state.canMutate());
        assertFalse(state.acceptSnapshot(12, 3, HERE));
        assertFalse(state.acceptSnapshot(11, 4, HERE));
        assertTrue(state.acceptSnapshot(12, 4, HERE));
        assertTrue(state.canMutate());
    }

    @Test void failuresRetainFormAndIndependentScopesForCorrection() {
        var state = new MenuInteractionState(12, 1, HERE);
        state.openForm(Form.TRUST, "UserInput");
        state.toggleScope(2);
        state.toggleScope(4);
        assertEquals(1, state.scopeMask());
        long request = state.beginRequest(100);
        state.target("IgnoredWhilePending");
        state.toggleScope(2);
        assertTrue(state.acceptResult(12, request, false));
        assertEquals("UserInput", state.target());
        assertEquals(1, state.scopeMask());
        assertEquals(Form.TRUST, state.form());
        assertTrue(state.canMutate());
    }

    @Test void crossingChunkOrDimensionClearsTargetAndConfirmationImmediately() {
        for (Location destination : new Location[]{THERE, new Location("minecraft:the_nether", 1, -2)}) {
            var state = new MenuInteractionState(12, 1, HERE);
            state.openForm(Form.UNTRUST, "SelectedUuid");
            assertTrue(state.observeLocation(destination));
            assertEquals(Form.NONE, state.form());
            assertEquals("", state.target());
            assertFalse(state.canMutate());
            state.openForm(Form.UNCLAIM, "");
            assertEquals(Form.NONE, state.form());
            assertTrue(state.acceptSnapshot(12, 2, destination));
            assertTrue(state.canMutate());
        }
    }

    @Test void returningToOldChunkDoesNotReviveOldConfirmationWithoutFreshSnapshot() {
        var state = new MenuInteractionState(12, 1, HERE);
        state.openForm(Form.UNCLAIM, "");
        state.observeLocation(THERE);
        state.observeLocation(HERE);
        assertTrue(state.stale());
        assertFalse(state.canMutate());
        assertEquals(Form.NONE, state.form());
        assertTrue(state.acceptSnapshot(12, 2, HERE));
        assertTrue(state.canMutate());
    }

    @Test void timeoutIsUnknownAndNeverRetriesButStillAcceptsTheLateCorrelatedResult() {
        var state = new MenuInteractionState(12, 1, HERE);
        long request = state.beginRequest(50);
        assertFalse(state.checkTimeout(50 + MenuInteractionState.TIMEOUT_MILLIS - 1));
        assertTrue(state.checkTimeout(50 + MenuInteractionState.TIMEOUT_MILLIS));
        assertFalse(state.checkTimeout(100_000));
        assertTrue(state.timedOut());
        assertTrue(state.pending());
        assertEquals(0, state.beginRequest(100_000));
        state.acceptSnapshot(12, 2, HERE);
        assertTrue(state.pending());
        assertTrue(state.acceptResult(12, request, true));
        assertFalse(state.timedOut());
        assertTrue(state.canMutate());
    }
}
