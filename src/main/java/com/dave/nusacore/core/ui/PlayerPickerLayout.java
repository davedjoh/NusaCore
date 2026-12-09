package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuLayout.Rect;

import java.util.ArrayList;
import java.util.List;

/**
 * The player picker's geometry: a search line, up to six names, and one way out.
 *
 * <p>It is a small page rather than a dropdown under the text field because a dropdown inherits whatever the page
 * scrolled to, and the names a player needs are often the ones the page is not showing. The panel is sized from the
 * screen, never the other way round: at 320×240 it keeps three rows instead of pushing the cancel button off the edge.
 */
public record PlayerPickerLayout(Rect panel, Rect title, Rect search, List<Rect> rows, Rect cancel) {
    /** A player picks from a short list; typing is what narrows it, not scrolling. */
    public static final int MAX_ROWS = 6;

    private static final int PAD = 6;
    private static final int ROW = 18;
    private static final int TITLE = 14;
    private static final int FIELD = 18;
    private static final int FOOTER = 18;
    private static final int GAP = 4;

    public static PlayerPickerLayout at(int width, int height, int rowCount) {
        int rows = Math.max(1, Math.min(MAX_ROWS, rowCount));
        int chromeHeight = PAD + TITLE + GAP + FIELD + GAP + PAD + FOOTER + PAD;
        while (rows > 1 && chromeHeight + rows * ROW > height - 12) rows--;

        int w = Math.max(120, Math.min(300, width - 12));
        int h = Math.min(height - 12, chromeHeight + rows * ROW);
        int x = (width - w) / 2;
        int y = Math.max(6, (height - h) / 2);

        Rect panel = new Rect(x, y, w, h);
        Rect title = new Rect(x + PAD, y + PAD, w - 2 * PAD, TITLE);
        Rect search = new Rect(x + PAD, title.bottom() + GAP, w - 2 * PAD, FIELD);
        List<Rect> rowRects = new ArrayList<>(rows);
        int rowTop = search.bottom() + GAP;
        for (int index = 0; index < rows; index++) {
            rowRects.add(new Rect(x + PAD, rowTop + index * ROW, w - 2 * PAD, ROW - 1));
        }
        Rect cancel = new Rect(x + (w - 80) / 2, y + h - PAD - FOOTER, 80, FOOTER);
        return new PlayerPickerLayout(panel, title, search, List.copyOf(rowRects), cancel);
    }
}