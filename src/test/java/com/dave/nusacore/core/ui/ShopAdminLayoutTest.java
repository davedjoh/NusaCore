package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuLayout.Rect;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShopAdminLayoutTest {
    @Test
    void eachPageFitsAboveTheResultStripWithoutScrolling() {
        for (var screen : new int[][]{{640, 360}, {480, 270}, {456, 250}, {320, 240}, {300, 230}}) {
            var layout = ShopAdminLayout.at(screen[0], screen[1]);
            assertTrue(layout.fits());
            var whole = new Rect(0, 0, screen[0], screen[1]);
            assertTrue(whole.contains(layout.panel()));
            assertTrue(layout.panel().contains(layout.header()));
            assertTrue(layout.panel().contains(layout.status()));
            assertTrue(layout.header().bottom() < layout.catalog().y());
            assertTrue(layout.status().y() > layout.catalog().bottom());
            assertTrue(layout.status().y() > layout.detail().bottom());
            assertTrue(layout.catalog().contains(layout.search()));
            assertTrue(layout.catalog().contains(layout.add()));
            assertTrue(layout.search().right() < layout.add().x());
            assertTrue(layout.pagerY() > layout.catalogRow(layout.catalogRows() - 1).bottom());
            assertTrue(layout.actionY() > layout.pickerRow(layout.pickerRows() - 1).bottom());
            assertEquals(22, layout.catalogRow(0).height());
            if (layout.wide()) assertTrue(layout.catalog().right() < layout.detail().x());
            else assertTrue(layout.back().bottom() < layout.detail().y());
        }
    }

    @Test
    void aSmallerWindowKeepsOnlyTheResizeHint() {
        var layout = ShopAdminLayout.at(220, 130);
        assertFalse(layout.fits());
        assertTrue(layout.panel().contains(layout.status()));
    }
}
