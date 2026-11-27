package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuLayout.Rect;

/**
 * Where the shop's parts sit, at any window size, with nothing that scrolls.
 *
 * <p>The screen is a chest: a staging box, the player's bag, and one action strip. Those three have to be visible at
 * once — a list that scrolls is exactly what this layout exists to avoid — so the slot size gives way before the
 * layout does. Slots start at vanilla's 18 units and step down to 12; if stacking the two grids still does not fit,
 * they sit side by side.
 *
 * <p>Kept apart from the screen so the fit can be asserted without a client: {@code ShopLayoutTest} walks several
 * viewports and fails if any region leaves the content area or overlaps the strip.
 */
public record ShopLayout(MenuLayout frame, Rect staging, Rect stagingGrid, Rect bag, Rect bagGrid, Rect strip,
        int slot, int gap, boolean sideBySide) {

    public static final int COLUMNS = 9;
    public static final int STAGING_ROWS = 2;
    public static final int BAG_ROWS = 4;
    /** Height of the small label above each grid. */
    public static final int LABEL = 11;
    /** Padding between a grid and the inset zone that frames it. */
    public static final int ZONE_PAD = 3;
    private static final int GAP = 2;
    /** Largest first: the screen takes the biggest slot that still fits. */
    private static final int[] SLOTS = {18, 16, 14, 12};

    public static ShopLayout at(int width, int height) {
        MenuLayout frame = MenuLayout.at(width, height);
        Rect content = frame.content();
        int stripHeight = content.height() >= 190 ? 46 : 38;
        Rect strip = new Rect(content.x(), content.bottom() - stripHeight, content.width(), stripHeight);
        int areaHeight = Math.max(1, strip.y() - content.y() - 3);
        int areaWidth = Math.max(1, content.width());

        // Stacking first: two grids one above the other read as "what I am selling" over "what I have".
        for (int slot : SLOTS) {
            ShopLayout stacked = stacked(frame, content, strip, areaWidth, areaHeight, slot);
            if (stacked != null) return stacked;
        }
        for (int slot : SLOTS) {
            ShopLayout beside = beside(frame, content, strip, areaWidth, areaHeight, slot);
            if (beside != null) return beside;
        }
        // Nothing fits: place the smallest arrangement inside the content anyway, so a window too small for the design
        // still opens and every region stays inside the panel.
        return forced(frame, content, strip, areaWidth, areaHeight);
    }

    /** The last-resort arrangement: shrink the slot until both grids fit, and never leave the content area. */
    private static ShopLayout forced(MenuLayout frame, Rect content, Rect strip, int areaWidth, int areaHeight) {
        int slot = SLOTS[SLOTS.length - 1];
        for (; slot >= 6; slot -= 2) {
            int need = LABEL + gridHeight(slot, STAGING_ROWS) + ZONE_PAD * 2 + GAP
                    + LABEL + gridHeight(slot, BAG_ROWS) + ZONE_PAD * 2;
            if (need <= areaHeight && gridWidth(slot) + ZONE_PAD * 2 <= areaWidth) break;
        }
        if (slot < 6) slot = 6;
        int zoneWidth = Math.min(areaWidth, gridWidth(slot) + ZONE_PAD * 2);
        int stagingHeight = LABEL + gridHeight(slot, STAGING_ROWS) + ZONE_PAD * 2;
        int bagHeight = LABEL + gridHeight(slot, BAG_ROWS) + ZONE_PAD * 2;
        int x = content.x();
        Rect staging = new Rect(x, content.y(), zoneWidth, stagingHeight);
        Rect bag = new Rect(x, staging.bottom() + GAP, zoneWidth, bagHeight);
        return new ShopLayout(frame, staging, gridOf(staging, slot, STAGING_ROWS), bag,
                gridOf(bag, slot, BAG_ROWS), strip, slot, GAP, false);
    }

    private static ShopLayout stacked(MenuLayout frame, Rect content, Rect strip, int areaWidth, int areaHeight,
            int slot) {
        int gridWidth = gridWidth(slot);
        int zoneWidth = gridWidth + ZONE_PAD * 2;
        int stagingHeight = LABEL + gridHeight(slot, STAGING_ROWS) + ZONE_PAD * 2;
        int bagHeight = LABEL + gridHeight(slot, BAG_ROWS) + ZONE_PAD * 2;
        if (zoneWidth > areaWidth) return null;
        if (stagingHeight + GAP + bagHeight > areaHeight) return null;
        int x = content.x() + (areaWidth - zoneWidth) / 2;
        Rect staging = new Rect(x, content.y(), zoneWidth, stagingHeight);
        Rect bag = new Rect(x, staging.bottom() + GAP, zoneWidth, bagHeight);
        return new ShopLayout(frame, staging, gridOf(staging, slot, STAGING_ROWS), bag,
                gridOf(bag, slot, BAG_ROWS), strip, slot, GAP, false);
    }

    private static ShopLayout beside(MenuLayout frame, Rect content, Rect strip, int areaWidth, int areaHeight,
            int slot) {
        int gridWidth = gridWidth(slot);
        int zoneWidth = gridWidth + ZONE_PAD * 2;
        int stagingHeight = LABEL + gridHeight(slot, STAGING_ROWS) + ZONE_PAD * 2;
        int bagHeight = LABEL + gridHeight(slot, BAG_ROWS) + ZONE_PAD * 2;
        if (zoneWidth * 2 + GAP > areaWidth) return null;
        if (Math.max(stagingHeight, bagHeight) > areaHeight) return null;
        int x = content.x() + (areaWidth - (zoneWidth * 2 + GAP)) / 2;
        Rect staging = new Rect(x, content.y(), zoneWidth, stagingHeight);
        Rect bag = new Rect(x + zoneWidth + GAP, content.y(), zoneWidth, bagHeight);
        return new ShopLayout(frame, staging, gridOf(staging, slot, STAGING_ROWS), bag,
                gridOf(bag, slot, BAG_ROWS), strip, slot, GAP, true);
    }

    private static Rect gridOf(Rect zone, int slot, int rows) {
        return new Rect(zone.x() + ZONE_PAD, zone.y() + LABEL, gridWidth(slot), gridHeight(slot, rows));
    }

    private static int gridWidth(int slot) {
        return COLUMNS * slot + (COLUMNS - 1) * GAP;
    }

    private static int gridHeight(int slot, int rows) {
        return rows * slot + (rows - 1) * GAP;
    }

    /** The rectangle of one slot inside a grid, in screen coordinates. */
    public Rect slotRect(Rect grid, int index) {
        int column = index % COLUMNS;
        int row = index / COLUMNS;
        return new Rect(grid.x() + column * (slot + gap), grid.y() + row * (slot + gap), slot, slot);
    }

    /** The slot index under the pointer, or -1. */
    public int slotAt(Rect grid, double mouseX, double mouseY, int rows) {
        for (int index = 0; index < COLUMNS * rows; index++) {
            if (slotRect(grid, index).contains(mouseX, mouseY)) return index;
        }
        return -1;
    }
}
