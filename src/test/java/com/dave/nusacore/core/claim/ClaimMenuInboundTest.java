package com.dave.nusacore.core.claim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClaimMenuInboundTest {
    @Test
    void aSnapshotFromAReplacedConnectionIsDroppedFirst() {
        assertEquals(ClaimMenuInbound.IGNORE_STALE_SESSION,
                ClaimMenuInbound.decide(false, true, true, true),
                "a stale session is refused even when everything else is valid");
        assertFalse(ClaimMenuInbound.IGNORE_STALE_SESSION.renders());
    }

    @Test
    void aForeignProtocolNeverRendersEvenWhenTheOrderWouldAcceptIt() {
        assertEquals(ClaimMenuInbound.IGNORE_PROTOCOL, ClaimMenuInbound.decide(true, false, true, true));
        assertFalse(ClaimMenuInbound.IGNORE_PROTOCOL.renders(),
                "a mismatched server must leave the menu showing data unavailable");
    }

    @Test
    void theOrderingGateIsReportedSeparately() {
        assertEquals(ClaimMenuInbound.IGNORE_ORDER, ClaimMenuInbound.decide(true, true, false, true));
        assertFalse(ClaimMenuInbound.IGNORE_ORDER.renders());
    }

    @Test
    void anAcceptedSnapshotOpensOrRepaints() {
        assertEquals(ClaimMenuInbound.OPEN, ClaimMenuInbound.decide(true, true, true, true));
        assertEquals(ClaimMenuInbound.UPDATE, ClaimMenuInbound.decide(true, true, true, false));
        assertTrue(ClaimMenuInbound.OPEN.renders());
        assertTrue(ClaimMenuInbound.UPDATE.renders());
    }

    @Test
    void openingIsDecidedByTheSnapshotFlagNotByTheOrderingResult() {
        for (boolean ordered : new boolean[] {true, false}) {
            for (boolean open : new boolean[] {true, false}) {
                boolean renders = ClaimMenuInbound.decide(true, true, ordered, open).renders();
                assertEquals(ordered, renders, "ordered=" + ordered + " open=" + open);
            }
        }
    }
}
