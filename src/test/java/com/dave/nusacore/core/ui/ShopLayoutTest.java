package com.dave.nusacore.core.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The chest layout has to hold at every window the client can be opened at, because the whole point of it is that
 * nothing scrolls. A region that leaves the panel, or a strip that lands on the footer, would silently bring back the
 * behaviour this layout replaced.
 */
class ShopLayoutTest {
    private static final int[][] VIEWPORTS = {
            {640, 360}, {854, 480}, {1280, 720}, {1920, 1080}, {480, 270}, {320, 240}
    };

    @Test
    void everyRegionStaysInsideThePanelAtEveryViewport() {
        for (int[] viewport : VIEWPORTS) {
            ShopLayout layout = ShopLayout.at(viewport[0], viewport[1]);
            String where = viewport[0] + "x" + viewport[1];
            MenuLayout.Rect panel = layout.frame().panel();
            assertTrue(panel.contains(layout.staging()), "staging leaves the panel at " + where);
            assertTrue(panel.contains(layout.bag()), "bag leaves the panel at " + where);
            assertTrue(panel.contains(layout.strip()), "strip leaves the panel at " + where);
            assertTrue(layout.stagingGrid().right() <= layout.staging().right(), where);
            assertTrue(layout.bagGrid().right() <= layout.bag().right(), where);
            assertTrue(layout.stagingGrid().bottom() <= layout.staging().bottom(), where);
            assertTrue(layout.bagGrid().bottom() <= layout.bag().bottom(), where);
            assertTrue(layout.strip().bottom() <= layout.frame().footer().y(), where);
            // 18 units is the design; at a window too small for even 12 the slot shrinks further rather than a row
            // being hidden, which is the same trade the whole layout makes.
            assertTrue(layout.slot() >= 6, "a slot below 6 units cannot show an item at " + where);
        }
    }

    @Test
    void theTwoGridsNeverOverlapEachOtherOrTheStrip() {
        for (int[] viewport : VIEWPORTS) {
            ShopLayout layout = ShopLayout.at(viewport[0], viewport[1]);
            String where = viewport[0] + "x" + viewport[1];
            assertFalse(overlaps(layout.staging(), layout.bag()), "grids overlap at " + where);
            assertFalse(overlaps(layout.staging(), layout.strip()), "staging meets the strip at " + where);
            assertFalse(overlaps(layout.bag(), layout.strip()), "bag meets the strip at " + where);
        }
    }

    @Test
    void aFullWindowGetsVanillaSizedSlotsStacked() {
        ShopLayout layout = ShopLayout.at(640, 360);
        assertEquals(18, layout.slot());
        assertFalse(layout.sideBySide());
        assertTrue(layout.staging().y() < layout.bag().y());
    }

    @Test
    void aShortWindowStillFitsBySteppingDownOrSittingSideBySide() {
        ShopLayout small = ShopLayout.at(480, 270);
        assertTrue(small.slot() < 18 || small.sideBySide(),
                "a 480x270 window cannot hold two 18-unit grids stacked");
        assertTrue(small.staging().right() <= small.frame().content().right());
    }

    @Test
    void everySlotSitsInsideItsGridAndNoneOverlap() {
        ShopLayout layout = ShopLayout.at(640, 360);
        for (int index = 0; index < ShopLayout.COLUMNS * ShopLayout.BAG_ROWS; index++) {
            MenuLayout.Rect slot = layout.slotRect(layout.bagGrid(), index);
            assertTrue(layout.bagGrid().contains(slot), "slot " + index);
            for (int other = index + 1; other < ShopLayout.COLUMNS * ShopLayout.BAG_ROWS; other++) {
                assertFalse(overlaps(slot, layout.slotRect(layout.bagGrid(), other)), index + " vs " + other);
            }
        }
    }

    @Test
    void thePointerFindsTheSlotItIsOverAndNothingOutside() {
        ShopLayout layout = ShopLayout.at(640, 360);
        MenuLayout.Rect grid = layout.bagGrid();
        MenuLayout.Rect third = layout.slotRect(grid, 3);
        assertEquals(3, layout.slotAt(grid, third.x() + 1, third.y() + 1, ShopLayout.BAG_ROWS));
        assertEquals(-1, layout.slotAt(grid, grid.x() - 4, grid.y() - 4, ShopLayout.BAG_ROWS));
        assertEquals(-1, layout.slotAt(grid, grid.right() + 4, grid.y() + 2, ShopLayout.BAG_ROWS));
        assertEquals(-1, layout.slotAt(grid, grid.x() + 2, grid.bottom() + 6, ShopLayout.BAG_ROWS));
    }

    private static boolean overlaps(MenuLayout.Rect a, MenuLayout.Rect b) {
        return a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
    }
}
