package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuLayout.Rect;

/** The seller's counter, independent of the book layout. All sizes are in vanilla GUI units. */
public record ShopLayout(Rect panel, Rect header, Rect close, Rect staging, Rect stagingGrid, Rect bag, Rect bagGrid,
        Rect hint, Rect receipt, Rect details, Rect total, Rect sell, Rect clear, Rect strip, int slot, int gap) {
    public static final int COLUMNS = 9;
    public static final int STAGING_ROWS = 2;
    public static final int BAG_ROWS = 4;
    private static final int LABEL = 13;
    private static final int GRID_PAD = 3;
    private static final int BUTTON_HEIGHT = 22;
    private static final int NOTE_PAD = 7;

    public static ShopLayout at(int width, int height) {
        int w = Math.max(0, Math.min(532, width - 8));
        int availableHeight = Math.max(0, height - 8);
        boolean compact = w < 444 || availableHeight < 277;
        int pad = compact ? 6 : 10;
        int gap = compact ? 1 : 2;
        int columnGap = compact ? 6 : 10;
        int rowGap = compact ? 5 : 8;
        int headerHeight = compact ? 24 : 28;
        int stripHeight = 26;
        int hintHeight = 21;
        int fixed = headerHeight + stripHeight + 2 * pad + 2 * (LABEL + 2 * GRID_PAD) + rowGap + 3 + hintHeight;
        int x = (width - w) / 2;

        // Preserve a readable receipt and both grid labels before using any space for larger slots.
        int gridBudget = w - 2 * pad - columnGap - 118;
        int byWidth = (gridBudget - 2 * GRID_PAD - (COLUMNS - 1) * gap) / COLUMNS;
        int byHeight = (availableHeight - fixed - (STAGING_ROWS + BAG_ROWS - 2) * gap) / (STAGING_ROWS + BAG_ROWS);
        int slot = Math.min(compact ? 19 : 22, Math.min(byWidth, byHeight));
        if (slot < 12) return narrow(width, height, w, availableHeight, headerHeight);

        int gridWidth = span(slot, gap, COLUMNS);
        int columnWidth = gridWidth + 2 * GRID_PAD;
        int stagingHeight = LABEL + 2 * GRID_PAD + span(slot, gap, STAGING_ROWS);
        int bagHeight = LABEL + 2 * GRID_PAD + span(slot, gap, BAG_ROWS);
        int bodyHeight = stagingHeight + rowGap + bagHeight + 3 + hintHeight;
        int h = headerHeight + 2 * pad + bodyHeight + stripHeight;
        int y = (height - h) / 2;
        Rect panel = new Rect(x, y, w, h);
        Rect header = new Rect(x, y, w, headerHeight);
        Rect staging = new Rect(x + pad, header.bottom() + pad, columnWidth, stagingHeight);
        Rect bag = new Rect(staging.x(), staging.bottom() + rowGap, columnWidth, bagHeight);
        Rect hint = new Rect(bag.x(), bag.bottom() + 3, columnWidth, hintHeight);
        int noteX = staging.right() + columnGap;
        Rect receipt = new Rect(noteX, staging.y(), panel.right() - pad - noteX, bodyHeight);
        int innerX = receipt.x() + NOTE_PAD;
        int innerWidth = receipt.width() - 2 * NOTE_PAD;
        int buttonY = receipt.bottom() - NOTE_PAD - BUTTON_HEIGHT;
        Rect sell;
        Rect clear;
        if (innerWidth >= 146) {
            int sellWidth = (innerWidth - 4) * 5 / 9;
            sell = new Rect(innerX, buttonY, sellWidth, BUTTON_HEIGHT);
            clear = new Rect(sell.right() + 4, buttonY, innerWidth - sellWidth - 4, BUTTON_HEIGHT);
        } else {
            sell = new Rect(innerX, buttonY - BUTTON_HEIGHT - 3, innerWidth, BUTTON_HEIGHT);
            clear = new Rect(innerX, buttonY, innerWidth, BUTTON_HEIGHT);
        }
        Rect total = new Rect(innerX, sell.y() - 33, innerWidth, 29);
        int detailY = receipt.y() + 22;
        Rect details = new Rect(innerX, detailY, innerWidth, Math.max(0, total.y() - 4 - detailY));
        Rect strip = new Rect(panel.x() + 2, panel.bottom() - stripHeight, panel.width() - 4, stripHeight - 2);
        return new ShopLayout(panel, header, close(header), staging, grid(staging, slot, gap, STAGING_ROWS),
                bag, grid(bag, slot, gap, BAG_ROWS), hint, receipt, details, total, sell, clear, strip, slot, gap);
    }

    private static ShopLayout narrow(int width, int height, int w, int availableHeight, int headerHeight) {
        int h = Math.min(66, availableHeight);
        Rect panel = new Rect((width - w) / 2, (height - h) / 2, w, h);
        Rect header = new Rect(panel.x(), panel.y(), w, Math.min(headerHeight, h));
        Rect info = new Rect(panel.x(), header.bottom(), w, panel.bottom() - header.bottom());
        Rect empty = new Rect(panel.x(), header.bottom(), 0, 0);
        return new ShopLayout(panel, header, close(header), empty, empty, empty, empty, empty, empty, empty,
                empty, empty, empty, info, 0, 0);
    }

    private static Rect close(Rect header) {
        if (header.width() < 32 || header.height() < 22) return new Rect(header.x(), header.y(), 0, 0);
        return new Rect(header.right() - 25, header.y() + (header.height() - 18) / 2, 18, 18);
    }

    private static Rect grid(Rect zone, int slot, int gap, int rows) {
        return new Rect(zone.x() + GRID_PAD, zone.y() + LABEL + GRID_PAD,
                span(slot, gap, COLUMNS), span(slot, gap, rows));
    }

    private static int span(int slot, int gap, int cells) {
        return slot * cells + gap * (cells - 1);
    }

    public boolean fits() {
        return slot > 0;
    }

    public Rect slotRect(Rect grid, int index) {
        return new Rect(grid.x() + index % COLUMNS * (slot + gap), grid.y() + index / COLUMNS * (slot + gap),
                slot, slot);
    }

    public int slotAt(Rect grid, double x, double y, int rows) {
        if (!fits() || !grid.contains(x, y)) return -1;
        int column = ((int) (x - grid.x())) / (slot + gap);
        int row = ((int) (y - grid.y())) / (slot + gap);
        int index = row * COLUMNS + column;
        return row < rows && slotRect(grid, index).contains(x, y) ? index : -1;
    }
}
