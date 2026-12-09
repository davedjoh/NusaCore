package com.dave.nusacore.core.claim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClaimKeyTest {
    @Test
    void cornersClickedInEitherOrderGiveTheSamePlot() {
        ClaimKey ordered = new ClaimKey("minecraft:overworld", -5, -9, 10, 4);
        ClaimKey backwards = ClaimKey.between("minecraft:overworld", 10, 4, -5, -9);

        assertEquals(ordered, backwards);
        assertEquals(ordered.blockCount(), backwards.blockCount());
    }

    @Test
    void aCornerReversedOnOneAxisStillCoversTheClickedBlocks() {
        ClaimKey key = ClaimKey.between("minecraft:overworld", 0, 0, -3, 5);

        assertEquals(new ClaimKey("minecraft:overworld", -3, 0, 0, 5), key);
        assertTrue(key.contains(-1, 2), "a block between the two clicks is inside the plot");
        assertFalse(key.contains(1, 2), "a block east of the first click is outside it");
    }

    @Test
    void aSingleBlockStaysAValidPlot() {
        assertEquals(1, ClaimKey.between("minecraft:overworld", 7, 7, 7, 7).blockCount());
    }

    @Test
    void theTwoHundredFiftySixLimitHoldsWhicheverCornerComesFirst() {
        assertEquals(256, ClaimKey.between("minecraft:overworld", 0, 0, 255, 0).blockCount());

        assertThrows(IllegalArgumentException.class,
                () -> ClaimKey.between("minecraft:overworld", 0, 0, 256, 0));
        assertThrows(IllegalArgumentException.class,
                () -> ClaimKey.between("minecraft:overworld", 256, 0, 0, 0));
    }

    @Test
    void aMalformedDimensionIsStillRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> ClaimKey.between("not a dimension", 0, 0, 1, 1));
    }
}