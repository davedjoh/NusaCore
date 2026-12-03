package com.dave.nusacore.core.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The counter has to show both inventories, the receipt and the result at once.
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
            assertTrue(layout.fits(), where);
            var panel = layout.panel();
            assertTrue(new MenuLayout.Rect(0, 0, viewport[0], viewport[1]).contains(panel), where);
            for (var region : List.of(layout.staging(), layout.bag(), layout.strip(), layout.hint(), layout.receipt())) {
                assertTrue(panel.contains(region), where + ": " + region);
            }
            assertTrue(layout.staging().contains(layout.stagingGrid()), where);
            assertTrue(layout.bag().contains(layout.bagGrid()), where);
            assertTrue(layout.header().contains(layout.close()), where);
            assertTrue(layout.slot() >= 12, where);
        }
    }

    @Test
    void theGridsReceiptAndFixedResultNeverOverlap() {
        for (int[] viewport : VIEWPORTS) {
            ShopLayout layout = ShopLayout.at(viewport[0], viewport[1]);
            String where = viewport[0] + "x" + viewport[1];
            assertDisjoint(List.of(layout.header(), layout.staging(), layout.bag(), layout.hint(), layout.receipt(),
                    layout.strip()), where);
            var receiptParts = List.of(layout.details(), layout.total(), layout.sell(), layout.clear());
            for (var part : receiptParts) assertTrue(layout.receipt().contains(part), where + ": " + part);
            assertDisjoint(receiptParts, where);
            assertTrue(layout.details().height() >= 44, "item and two bulk-warning lines fit at " + where);
            assertTrue(layout.sell().height() >= 22, where);
        }
    }

    @Test
    void aWideWindowShowsTheBagBelowTheTrayAndActionsSideBySide() {
        ShopLayout layout = ShopLayout.at(640, 360);
        assertTrue(layout.slot() >= 18);
        assertEquals(layout.staging().x(), layout.bag().x());
        assertTrue(layout.staging().bottom() < layout.bag().y());
        assertTrue(layout.staging().right() < layout.receipt().x());
        assertEquals(layout.sell().y(), layout.clear().y());
    }

    @Test
    void theCompactCounterRetainsTheReceiptAndStacksTheActions() {
        ShopLayout small = ShopLayout.at(320, 240);
        assertTrue(small.slot() < ShopLayout.at(640, 360).slot());
        assertEquals(small.sell().x(), small.clear().x());
        assertTrue(small.sell().bottom() < small.clear().y());
        assertTrue(small.staging().right() < small.receipt().x());
    }

    @Test
    void aWindowBelowTheMinimumLeavesNoInvisibleSalesControls() {
        ShopLayout tooSmall = ShopLayout.at(200, 140);
        assertFalse(tooSmall.fits());
        assertEquals(0, tooSmall.sell().width());
        assertEquals(0, tooSmall.clear().width());
        assertEquals(-1, tooSmall.slotAt(tooSmall.bagGrid(), 100, 70, ShopLayout.BAG_ROWS));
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
        assertEquals(-1, layout.slotAt(grid, third.right(), third.y() + 1, ShopLayout.BAG_ROWS));
    }

    private static void assertDisjoint(List<MenuLayout.Rect> areas, String where) {
        for (int i = 0; i < areas.size(); i++) {
            for (int j = i + 1; j < areas.size(); j++) {
                assertFalse(overlaps(areas.get(i), areas.get(j)), where + ": " + areas.get(i) + " overlaps " + areas.get(j));
            }
        }
    }

    private static boolean overlaps(MenuLayout.Rect a, MenuLayout.Rect b) {
        return a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
    }
}
