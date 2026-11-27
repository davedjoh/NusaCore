package com.dave.nusacore.client;

/** Stone surfaces, readable ink, and one moss accent shared by the menu and land HUD. */
final class MenuPalette {
    static final int PANEL = 0xFFD0D1C9;
    static final int HIGHLIGHT = 0xFFF1F2EA;
    static final int INSET = 0xFFBABDB2;
    static final int INK = 0xFF242820;
    static final int SECONDARY = 0xFF4B5245;
    static final int PORTRAIT = 0xFF343B30;
    static final int ACCENT = 0xFF4F6534;
    static final int ACCENT_TEXT = 0xFFF5F7EB;
    static final int BORDER = 0xFF5B6353;
    static final int DANGER = 0xFF793C32;
    /** A grid zone behind the slots, one step off the panel so the grids read as wells. */
    static final int ZONE = 0xFFC4C6BC;
    /** Slot bevel, vanilla's own three tones. */
    static final int SLOT = 0xFF8B8B8B;
    static final int SLOT_DARK = 0xFF373737;
    static final int SLOT_LIGHT = 0xFFFFFFFF;
    private MenuPalette() { }
}
