package com.dave.nusacore.core.ui;

/**
 * Where the /menu frame's parts sit, at any window size: a left rail of navigation, a content area, a fixed message
 * strip, and a footer.
 *
 * <p>The rail replaced four horizontal tabs because the menu is the mod's foundation and has more pages than four: the
 * land under the player, the access list, their claim, their guild, their quests, their tax, and their profile. A rail
 * also gives each page a place to show a count — members, quests, unpaid invoices — which is the difference between
 * a menu a player opens on purpose and one they never think to open.
 *
 * <p>The strip exists for one reason: a result must never be appended to the content and scrolled into view, because
 * that moves the page a player was reading. It is always present, always the same height, and always in the same place.
 *
 * <p>Vanilla GUI units throughout, never physical pixels and never a scaled font.
 */
public record MenuLayout(Rect panel, Rect close, Rect rail, Rect card, Rect navigation, Rect content, Rect strip,
        Rect footer) {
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

    /** Navigation rows one rail holds before it has to drop to a shorter row. */
    public static final int TAB_HEIGHT = 22;
    private static final int TAB_GAP = 2;
    /** Pages the rail is sized for; more pages than this still render, they just get tighter. */
    public static final int MAX_TABS = 8;

    public static MenuLayout at(int width, int height) {
        int w = Math.max(1, Math.min(560, width - 8));
        int h = Math.max(1, Math.min(320, height - 8));
        int x = (width - w) / 2;
        int y = (height - h) / 2;
        boolean wide = w >= 540 && h >= 300;
        int pad = wide ? 14 : 10;
        int header = wide ? 40 : 34;
        int footerHeight = wide ? 20 : 18;
        int stripHeight = wide ? 26 : 22;
        int railWidth = wide ? 132 : 108;
        int gap = wide ? 10 : 8;
        int cardHeight = wide ? 44 : 36;

        int bodyTop = y + header;
        int bodyBottom = Math.max(bodyTop + 1, y + h - footerHeight - 3);
        Rect rail = new Rect(x + pad, bodyTop, railWidth, Math.max(1, bodyBottom - bodyTop));
        Rect card = new Rect(rail.x(), rail.y(), railWidth, Math.min(cardHeight, rail.height()));
        int navTop = card.bottom() + 4;
        Rect navigation = new Rect(rail.x(), navTop, railWidth, Math.max(1, rail.bottom() - navTop));
        int contentX = rail.right() + gap;
        Rect content = new Rect(contentX, bodyTop, Math.max(1, x + w - pad - contentX),
                Math.max(1, bodyBottom - bodyTop - stripHeight - 3));
        Rect strip = new Rect(x + pad, content.bottom() + 3, Math.max(1, w - pad * 2), stripHeight);
        Rect footer = new Rect(x + pad, y + h - footerHeight + 2, Math.max(1, w - pad * 2), 10);
        return new MenuLayout(new Rect(x, y, w, h), new Rect(x + w - pad - 18, y + 10, 18, 18), rail, card,
                navigation, content, strip, footer);
    }

    /** True when the rail is wide enough to carry the player card above the navigation. */
    public boolean showsCard() { return rail.width() >= 100 && card.height() >= 30; }

    /**
     * The card area, kept under its old name because the portrait renderer and the shop's rail were written against it.
     */
    public Rect portrait() { return card; }

    /** The old name for {@link #showsCard()}. */
    public boolean showsPortrait() { return showsCard(); }

    /** Rows of the trusted list that fit, matching the paginated access page. */
    public int trustedPageSize() {
        return Math.max(1, Math.min(4, (content.height() - 86) / 44));
    }

    /** How far the content can scroll, which is a safety valve now that pages are built to fit. */
    public int scrollLimit(int contentHeight) {
        return Math.max(0, contentHeight - content.height());
    }

    /** The smallest scroll that keeps {@code top..bottom} visible inside the content area. */
    public int reveal(int scroll, int top, int bottom, int contentHeight) {
        int next = scroll;
        if (top < scroll) next = top;
        if (bottom > next + content.height()) next = bottom - content.height();
        return Math.max(0, Math.min(scrollLimit(contentHeight), next));
    }

    /** One navigation row. Rows are as tall as {@link #TAB_HEIGHT} until the rail runs out of room. */
    public Rect tab(int index) {
        if (index < 0 || index >= MAX_TABS) throw new IllegalArgumentException("Tab index " + index);
        int height = tabHeight();
        return new Rect(navigation.x(), navigation.y() + index * (height + TAB_GAP), navigation.width(), height);
    }

    /** How tall a navigation row is at this window; never below the height of one line of text. */
    public int tabHeight() {
        int available = navigation.height() - (MAX_TABS - 1) * TAB_GAP;
        return Math.max(11, Math.min(TAB_HEIGHT, available / MAX_TABS));
    }

    /** The index of the navigation row under the pointer, or -1. */
    public int tabAt(double px, double py, int tabs) {
        for (int index = 0; index < Math.min(tabs, MAX_TABS); index++) {
            if (tab(index).contains(px, py)) return index;
        }
        return -1;
    }

    /** Rows of a list that fit in the content area at {@code rowHeight}, leaving room for a pager. */
    public int listRows(int rowHeight, int reserved) {
        return Math.max(1, (content.height() - reserved) / Math.max(1, rowHeight));
    }
}
