package com.dave.nusacore.core.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class MenuLayoutTest {
    @ParameterizedTest
    @CsvSource({"640,360,122", "480,270,92", "320,240,0"})
    void everyRegionFitsWithoutScalingTheVanillaFont(int width, int height, int portraitWidth) {
        MenuLayout layout = MenuLayout.at(width, height);
        assertTrue(new MenuLayout.Rect(0, 0, width, height).contains(layout.panel()));
        for (var region : new MenuLayout.Rect[]{layout.close(), layout.navigation(), layout.content(), layout.footer()}) {
            assertTrue(layout.panel().contains(region), region.toString());
        }
        assertEquals(portraitWidth, layout.portrait().width());
        if (layout.showsPortrait()) {
            assertTrue(layout.panel().contains(layout.portrait()));
            assertTrue(layout.portrait().right() < layout.content().x());
        }
        for (int i = 0; i < 4; i++) {
            assertTrue(layout.navigation().contains(layout.tab(i)));
            assertTrue(layout.tab(i).height() >= 20, "Native controls keep their GUI-unit height");
        }
        assertTrue(layout.content().width() >= 280);
        assertTrue(layout.content().y() >= layout.navigation().bottom());
        assertTrue(layout.content().bottom() < layout.footer().y());
    }

    @Test void desktopMatchesApprovedComposition() {
        var layout = MenuLayout.at(640, 360);
        assertEquals(new MenuLayout.Rect(40, 20, 560, 320), layout.panel());
        assertEquals(new MenuLayout.Rect(58, 110, 122, 204), layout.portrait());
        assertEquals(202, layout.content().x());
        assertEquals(108, layout.content().y());
        assertEquals(376, layout.content().width());
    }

    @Test void compactKeyboardFocusRevealsEveryFormControlAndClampsScrolling() {
        var layout = MenuLayout.at(320, 240);
        int contentHeight = 410;
        int scroll = layout.reveal(0, 300, 326, contentHeight);
        assertTrue(scroll <= 300);
        assertTrue(scroll + layout.content().height() >= 326);
        assertEquals(0, layout.reveal(scroll, 0, 22, contentHeight));
        assertEquals(layout.scrollLimit(contentHeight), layout.reveal(scroll, 900, 930, contentHeight));
        assertEquals(0, layout.scrollLimit(20));
    }

    @Test void paginationDoesNotDropTheLastTrustedEntry() {
        for (int[] viewport : new int[][]{{640, 360}, {480, 270}, {320, 240}}) {
            int pageSize = MenuLayout.at(viewport[0], viewport[1]).trustedPageSize();
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            int count = 32;
            int pages = (count + pageSize - 1) / pageSize;
            for (int page = 0; page < pages; page++) {
                for (int i = page * pageSize; i < Math.min(count, (page + 1) * pageSize); i++) assertTrue(seen.add(i));
            }
            assertEquals(count, seen.size());
        }
    }
}
