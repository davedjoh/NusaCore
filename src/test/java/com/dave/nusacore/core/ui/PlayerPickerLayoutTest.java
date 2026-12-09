package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuLayout.Rect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerPickerLayoutTest {
    @Test
    void thePanelStaysOnScreenAtTheSmallestSupportedSize() {
        PlayerPickerLayout layout = PlayerPickerLayout.at(320, 240, 6);

        assertTrue(layout.panel().x() >= 0 && layout.panel().right() <= 320);
        assertTrue(layout.panel().y() >= 0 && layout.panel().bottom() <= 240);
        assertTrue(layout.cancel().bottom() <= layout.panel().bottom());
        assertTrue(layout.rows().size() >= 1, "even a 240-unit screen keeps a name visible");
    }

    @Test
    void sixNamesFitOnATallScreen() {
        PlayerPickerLayout layout = PlayerPickerLayout.at(640, 480, 6);

        assertEquals(6, layout.rows().size());
        assertTrue(layout.rows().getLast().bottom() < layout.cancel().y());
    }

    @Test
    void aShortScreenDropsRowsInsteadOfPushingTheButtonOff() {
        PlayerPickerLayout layout = PlayerPickerLayout.at(320, 150, 6);

        assertTrue(layout.rows().size() < 6);
        assertTrue(layout.cancel().bottom() <= layout.panel().bottom());
        assertTrue(layout.panel().bottom() <= 150);
    }

    @Test
    void rowsSitUnderTheSearchLineInOrder() {
        PlayerPickerLayout layout = PlayerPickerLayout.at(640, 480, 3);

        assertEquals(3, layout.rows().size());
        assertTrue(layout.title().bottom() <= layout.search().y());
        assertTrue(layout.search().bottom() <= layout.rows().getFirst().y());
        for (int index = 1; index < layout.rows().size(); index++) {
            assertEquals(layout.rows().get(index - 1).bottom() + 1, layout.rows().get(index).y());
        }
    }

    @Test
    void anEmptyResultStillHasALineToSaySo() {
        assertEquals(1, PlayerPickerLayout.at(640, 480, 0).rows().size());
    }

    @Test
    void moreNamesThanTheCapStillDrawsTheCap() {
        assertEquals(PlayerPickerLayout.MAX_ROWS, PlayerPickerLayout.at(640, 480, 24).rows().size());
    }

    @Test
    void everyRowStaysInsideThePanel() {
        PlayerPickerLayout layout = PlayerPickerLayout.at(480, 300, 6);

        for (Rect row : layout.rows()) {
            assertTrue(row.x() >= layout.panel().x() && row.right() <= layout.panel().right());
        }
    }
}