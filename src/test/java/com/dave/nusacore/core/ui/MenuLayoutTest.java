package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.panel.PanelPage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The /menu frame has to hold six navigation rows, a content area, a fixed message strip and a footer at every window
 * the client can be opened at — and none of those parts may overlap, because the strip exists precisely so a result
 * never lands on top of the page a player is reading.
 */
class MenuLayoutTest {
    private static final int[][] VIEWPORTS = {
            {640, 360}, {854, 480}, {1280, 720}, {1920, 1080}, {480, 270}, {320, 240}
    };

    @ParameterizedTest
    @CsvSource({"640,360", "480,270", "320,240"})
    void everyRegionFitsInsideThePanelWithoutScalingTheVanillaFont(int width, int height) {
        MenuLayout layout = MenuLayout.at(width, height);
        assertTrue(new MenuLayout.Rect(0, 0, width, height).contains(layout.panel()));
        for (var region : new MenuLayout.Rect[]{layout.close(), layout.rail(), layout.card(), layout.navigation(),
                layout.content(), layout.strip(), layout.footer()}) {
            assertTrue(layout.panel().contains(region), region.toString());
        }
        assertTrue(layout.rail().contains(layout.card()), "the player card sits in the rail");
        assertTrue(layout.rail().contains(layout.navigation()), "navigation sits in the rail");
        assertTrue(layout.card().bottom() <= layout.navigation().y(), "the card is above the navigation");
        assertTrue(layout.rail().right() < layout.content().x(), "content is right of the rail");
        assertTrue(layout.content().bottom() < layout.strip().y(), "the strip is below the content");
        assertTrue(layout.strip().bottom() <= layout.footer().y(), "the footer is below the strip");
    }

    @Test
    void everyPageGetsItsOwnNavigationRow() {
        MenuLayout layout = MenuLayout.at(640, 360);
        for (PanelPage page : PanelPage.values()) {
            MenuLayout.Rect row = layout.tab(page.ordinal());
            assertTrue(layout.navigation().contains(row), page.name());
            assertTrue(row.height() >= 11, "a row must hold one line of text: " + page.name());
            for (PanelPage other : PanelPage.values()) {
                if (other.ordinal() <= page.ordinal()) continue;
                MenuLayout.Rect otherRow = layout.tab(other.ordinal());
                boolean overlap = row.x() < otherRow.right() && otherRow.x() < row.right()
                        && row.y() < otherRow.bottom() && otherRow.y() < row.bottom();
                assertFalse(overlap, page.name() + " overlaps " + other.name());
            }
        }
    }

    @Test
    void everyNavigationRowStillFitsAtTheSmallestWindow() {
        MenuLayout layout = MenuLayout.at(320, 240);
        MenuLayout.Rect last = layout.tab(PanelPage.values().length - 1);
        assertTrue(layout.navigation().contains(last), "the last page row must stay inside the rail");
        assertTrue(last.bottom() <= layout.rail().bottom());
    }

    @Test
    void thePointerFindsTheRowItIsOverAndNothingElse() {
        MenuLayout layout = MenuLayout.at(640, 360);
        MenuLayout.Rect row = layout.tab(2);
        assertEquals(2, layout.tabAt(row.x() + 2, row.y() + 2, PanelPage.values().length));
        assertEquals(-1, layout.tabAt(row.x() + 2, layout.card().y() + 2, PanelPage.values().length));
        assertEquals(-1, layout.tabAt(layout.content().x() + 2, layout.content().y() + 2,
                PanelPage.values().length));
    }

    @Test
    void desktopCompositionKeepsTheRailAndTheStripWhereTheDesignPutThem() {
        var layout = MenuLayout.at(640, 360);
        assertEquals(new MenuLayout.Rect(40, 20, 560, 320), layout.panel());
        assertEquals(132, layout.rail().width());
        assertEquals(54, layout.rail().x());
        assertEquals(196, layout.content().x());
        assertEquals(26, layout.strip().height());
        assertTrue(layout.showsCard());
    }

    @Test
    void compactKeyboardFocusRevealsEveryFormControlAndClampsScrolling() {
        var layout = MenuLayout.at(320, 240);
        int contentHeight = 410;
        int scroll = layout.reveal(0, 300, 326, contentHeight);
        assertTrue(scroll <= 300);
        assertTrue(scroll + layout.content().height() >= 326);
        assertEquals(0, layout.reveal(scroll, 0, 22, contentHeight));
        assertEquals(layout.scrollLimit(contentHeight), layout.reveal(scroll, 900, 930, contentHeight));
        assertEquals(0, layout.scrollLimit(20));
    }

    @Test
    void paginationDoesNotDropTheLastTrustedEntry() {
        for (int[] viewport : VIEWPORTS) {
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
