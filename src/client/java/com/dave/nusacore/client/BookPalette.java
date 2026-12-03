package com.dave.nusacore.client;

/**
 * Leather cover, parchment pages and ink for the menu book. The in-world HUD keeps {@link MenuPalette}, because it
 * sits on stone rather than on a page.
 *
 * <p>The menu surfaces are warm and the HUD surfaces are grey on purpose: a player should never mistake the book for
 * a HUD panel. {@code ZONE}, {@code SLOT} and the slot bevel are shared names so the shop grid and the bag read the
 * same in both places.
 */
final class BookPalette {
    static final int COVER = 0xFF6B4A2B;
    static final int COVER_TEXT = 0xFFF5F7EB;
    static final int COVER_MUTED = 0xFFD9C49C;
    static final int SPINE = 0xFFC9B48C;
    static final int PANEL = 0xFFE9D8B4;
    static final int HIGHLIGHT = 0xFFF4E9CF;
    static final int INSET = 0xFFD9C49C;
    static final int TAB_IDLE = 0xFFB8966A;
    static final int TAB_IDLE_INK = 0xFF2E1C0C;
    static final int TAB_SOON = 0xFFD2BC94;
    static final int INK = 0xFF4A2E14;
    static final int SECONDARY = 0xFF6B4A2B;
    static final int PORTRAIT = 0xFF6B4A2B;
    static final int ACCENT = 0xFF4F6534;
    static final int ACCENT_TEXT = 0xFFF5F7EB;
    static final int BORDER = 0xFF8B6A3E;
    static final int DANGER = 0xFF8B3A2B;

    /** A grid zone on a page, one step darker than the parchment so the grids read as wells. */
    static final int ZONE = 0xFFDCC9A2;
    /** Slot bevel, vanilla's own three tones, which read correctly on parchment too. */
    static final int SLOT = 0xFF8B8B8B;
    static final int SLOT_DARK = 0xFF373737;
    static final int SLOT_LIGHT = 0xFFFFFFFF;

    private BookPalette() { }
}
