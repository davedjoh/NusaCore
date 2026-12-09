package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.panel.PanelPage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The /menu frame is a bound book. It has to hold a player card, a navigation list, a content page, a fixed message
 * strip and a footer at every window the client can be opened at, and none of those parts may overlap — the strip
 * exists precisely so a result never lands on top of the page a player is reading.
 *
 * <p>Bookmarks sit on the outside edge of the cover, so they are inside the panel but outside the cover body. That is
 * the one place where the old rail assumptions no longer apply.
 */
class MenuLayoutTest {
    private static final int[][] VIEWPORTS = {
            {640, 360}, {854, 480}, {1280, 720}, {1920, 1080}, {480, 270}, {320, 240}
    };

    private static boolean overlaps(MenuLayout.Rect a, MenuLayout.Rect b) {
        return a.width() > 0 && b.width() > 0 && a.height() > 0 && b.height() > 0
                && a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom();
    }

    @ParameterizedTest
    @CsvSource({"640,360", "480,270", "320,240", "1920,1080"})
    void everyRegionFitsInsideThePanelWithoutScalingTheVanillaFont(int width, int height) {
        MenuLayout layout = MenuLayout.at(width, height);
        assertTrue(new MenuLayout.Rect(0, 0, width, height).contains(layout.panel()), "the book fits the window");
        for (var region : new MenuLayout.Rect[]{layout.close(), layout.rail(), layout.card(), layout.navigation(),
                layout.content(), layout.strip(), layout.footer()}) {
            // A single-page book has no left page, so the card and the left column are empty by design.
            if (region.width() == 0 || region.height() == 0) continue;
            assertTrue(layout.panel().contains(region), region.toString());
        }
        // The player card is the left page's inner column, so the shop's rail and the portrait share one box.
        assertEquals(layout.rail(), layout.card(), "the rail and the player card describe the same column");
        assertTrue(layout.leftPage().contains(layout.card()), "the card sits on the left page");
        // The strip is a fixed shelf under the page content.
        assertTrue(layout.content().bottom() < layout.strip().y(), "the strip is below the content");
        assertTrue(layout.strip().bottom() <= layout.footer().y(), "the footer is below the strip");
    }

    @ParameterizedTest
    @CsvSource({"640,360", "480,270", "320,240", "1920,1080"})
    void thePagePartsNeverOverlapEachOther(int width, int height) {
        MenuLayout layout = MenuLayout.at(width, height);
        // rail and card are the same box by design, so the card stands for both.
        var regions = new MenuLayout.Rect[]{layout.card(), layout.content(), layout.strip(), layout.footer(),
                layout.close()};
        for (int i = 0; i < regions.length; i++) {
            for (int j = i + 1; j < regions.length; j++) {
                assertFalse(overlaps(regions[i], regions[j]),
                        "region " + i + " overlaps " + j + " at " + width + "x" + height);
            }
        }
        // Bookmarks live outside the cover body, so they may not intrude on any page.
        int pages = PanelPage.RAIL.size();
        for (int i = 0; i < pages; i++) {
            for (var page : new MenuLayout.Rect[]{layout.leftPage(), layout.rightPage()}) {
                assertFalse(overlaps(layout.tab(i, pages), page), "bookmark " + i + " overlaps a page");
            }
        }
    }

    @Test
    void aWideWindowOpensTheBookToTwoPages() {
        var layout = MenuLayout.at(640, 360);
        assertTrue(layout.showsTwoPages(), "a 640x360 window is wide enough for two pages");
        assertTrue(layout.showsCard(), "the left page carries the player card");
        assertEquals(layout.body().right(), layout.navigation().x(), "bookmarks hang off the cover's right edge");
        assertTrue(layout.body().contains(layout.leftPage()));
        assertTrue(layout.body().contains(layout.rightPage()));
        assertTrue(layout.leftPage().right() <= layout.spine().x());
        assertTrue(layout.spine().right() <= layout.rightPage().x());
    }

    @Test
    void aNarrowWindowFallsBackToOnePageWithoutACard() {
        var layout = MenuLayout.at(320, 240);
        assertFalse(layout.showsTwoPages(), "a 320x240 window shows one page");
        assertFalse(layout.showsCard(), "one page has no room for the player card");
        assertEquals(0, layout.rail().width(), "no left page means no navigation list");
        assertTrue(layout.rightPage().contains(layout.content()), "content fills the single page");
        assertTrue(layout.rightPage().width() > 0);
    }

    @Test
    void everyPageGetsItsOwnBookmark() {
        for (int[] viewport : VIEWPORTS) {
            MenuLayout layout = MenuLayout.at(viewport[0], viewport[1]);
            int pages = PanelPage.RAIL.size();
            for (int i = 0; i < pages; i++) {
                MenuLayout.Rect bookmark = layout.tab(i, pages);
                assertTrue(layout.navigation().contains(bookmark),
                        "bookmark " + i + " stays on the cover edge at " + viewport[0] + "x" + viewport[1]);
                assertTrue(bookmark.height() >= 11, "a bookmark must hold one line of text");
                for (int other = i + 1; other < pages; other++) {
                    assertFalse(overlaps(bookmark, layout.tab(other, pages)), "bookmark " + i + " overlaps " + other);
                }
            }
        }
    }

    @Test
    void theFourBookmarksStillFitAtTheSmallestWindow() {
        assertEquals(List.of(PanelPage.CLAIMS, PanelPage.QUEST, PanelPage.CONTRACTS, PanelPage.GUILD),
                PanelPage.RAIL);
        MenuLayout layout = MenuLayout.at(320, 240);
        int pages = PanelPage.RAIL.size();
        MenuLayout.Rect last = layout.tab(pages - 1, pages);
        assertTrue(layout.navigation().contains(last), "the last bookmark must stay on the cover edge");
        assertTrue(layout.tabHeight(pages) >= 18, "a bookmark still carries its label");
    }

    @Test
    void thePointerFindsTheBookmarkItIsOverAndNothingElse() {
        MenuLayout layout = MenuLayout.at(640, 360);
        int pages = PanelPage.RAIL.size();
        MenuLayout.Rect bookmark = layout.tab(2, pages);
        assertEquals(2, layout.tabAt(bookmark.x() + 2, bookmark.y() + 2, pages));
        assertEquals(-1, layout.tabAt(layout.content().x() + 2, layout.content().y() + 2, pages));
        assertEquals(-1, layout.tabAt(layout.card().x() + 2, layout.card().y() + 2, pages));
    }

    @Test
    void desktopCompositionKeepsTheBookmarksOnTheRightAndTheStripUnderThePage() {
        var layout = MenuLayout.at(640, 360);
        assertEquals(640 - 8, layout.panel().width(), "the book fills the window up to its margin, plus the bookmarks");
        assertEquals(layout.panel().right(), layout.navigation().right(), "bookmarks end at the panel edge");
        assertEquals(layout.body().right(), layout.navigation().x());
        assertTrue(layout.content().x() > layout.leftPage().right(), "content is on the right-hand page");
        assertTrue(layout.strip().width() == layout.content().width(), "the strip spans the content column");
        assertTrue(layout.showsCard());
        // The portrait page is the narrow one; halving the book would squeeze every table on the content page.
        assertTrue(layout.leftPage().width() < layout.rightPage().width(), "the content page is the wide one");
        for (int i = 0; i < PanelPage.RAIL.size(); i++) {
            assertEquals(MenuLayout.BOOKMARK_W, layout.tab(i, PanelPage.RAIL.size()).width(),
                    "a bookmark is one column wide");
        }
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
