package com.dave.nusacore.core.ui;

/** Vanilla GUI units, never physical pixels or a scaled-down font. */
public record MenuLayout(Rect panel, Rect close, Rect navigation, Rect portrait, Rect content, Rect footer) {
    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }
        public boolean contains(Rect other) {
            return other.x >= x && other.y >= y && other.right() <= right() && other.bottom() <= bottom();
        }
    }

    public static MenuLayout at(int width, int height) {
        int w = Math.max(1, Math.min(560, width - 8));
        int h = Math.max(1, Math.min(320, height - 8));
        int x = (width - w) / 2;
        int y = (height - h) / 2;
        boolean wide = w >= 540 && h >= 300;
        boolean portraitVisible = w >= 420;
        int pad = wide ? 18 : 12;
        int top = wide ? 88 : 72;
        int portraitWidth = portraitVisible ? (wide ? 122 : 92) : 0;
        int gap = portraitVisible ? (wide ? 22 : 16) : 0;
        int contentX = x + pad + portraitWidth + gap;
        int rightPad = wide ? 22 : pad;
        return new MenuLayout(new Rect(x, y, w, h),
                new Rect(x + w - pad - 54, y + 12, 54, 22),
                new Rect(x + pad, y + (wide ? 50 : 40), w - pad * 2, 24),
                new Rect(x + pad, y + top + (wide ? 2 : 0), portraitWidth, Math.max(1, h - top - (wide ? 28 : 26))),
                new Rect(contentX, y + top, Math.max(1, x + w - rightPad - contentX), Math.max(1, h - top - 24)),
                new Rect(x + pad, y + h - 14, w - pad * 2, 10));
    }

    public boolean showsPortrait() { return portrait.width > 0; }

    public Rect tab(int index) {
        if (index < 0 || index > 3) throw new IllegalArgumentException("Tab index");
        int gap = 4;
        int width = (navigation.width - 3 * gap) / 4;
        return new Rect(navigation.x + index * (width + gap), navigation.y, width, navigation.height);
    }

    public int trustedPageSize() { return Math.max(1, Math.min(4, (content.height - 86) / 44)); }

    public int scrollLimit(int contentHeight) { return Math.max(0, contentHeight - content.height); }

    public int reveal(int scroll, int top, int bottom, int contentHeight) {
        int next = scroll;
        if (top < scroll) next = top;
        if (bottom > next + content.height) next = bottom - content.height;
        return Math.max(0, Math.min(scrollLimit(contentHeight), next));
    }
}
