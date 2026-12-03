package com.dave.nusacore.core.ui;

/**
 * Where the /menu frame's parts sit, at any window size.
 *
 * <p>The menu is a bound journal: a leather cover, parchment pages, a spine, and bookmarks down the right edge. A
 * narrow left page carries the player's portrait; the wide right page carries the content. The pages are not equal
 * because the content is not a sentence — it is a list of claims, a guild roster, a quest log — and halving the width
 * to look symmetrical would squeeze every one of those tables.
 *
 * <p>The book keeps the rail-era vocabulary because the shop and the panel pages were written against it. Each name
 * resolves to the part of the book that plays that role now:
 * <ul>
 *   <li>{@link #rail()} — the left page's inner column. The shop puts its keeper card and its rules there.</li>
 *   <li>{@link #card()} and {@link #portrait()} — the player card that fills that column.</li>
 *   <li>{@link #navigation()} and {@link #tab(int, int)} — the bookmarks down the right edge.</li>
 *   <li>{@link #strip()} — the fixed message strip along the bottom of the right page.</li>
 * </ul>
 * A window too narrow for two pages shows the content page alone, with no portrait and no left column; the shop
 * already falls back to its compact form when the rail is empty.
 *
 * <p>Vanilla GUI units throughout, never physical pixels and never a scaled font.
 */
public record MenuLayout(Rect panel, Rect close, Rect rail, Rect card, Rect navigation, Rect content, Rect strip,
        Rect footer, Rect leftPage, Rect rightPage, Rect spine) {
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

    /** Width of the bookmark column that sticks out past the right edge of the cover. */
    public static final int BOOKMARK_W = 46;
    /** Widest the book gets, cover excluded. Beyond this the pages only get emptier, not more readable. */
    public static final int MAX_WIDTH = 700;
    private static final int TAB_GAP = 2;
    /** Bookmarks the edge is sized for when a caller does not say how many pages the rail has. */
    public static final int MAX_TABS = 8;
    /** Narrowest the content page may become before the left page is dropped instead. */
    private static final int MIN_TWO_PAGE_WIDTH = 420;

    public static MenuLayout at(int width, int height) {
        int w = Math.max(1, Math.min(MAX_WIDTH, width - 8 - BOOKMARK_W));
        int h = Math.max(1, Math.min(320, height - 8));
        int x = (width - w - BOOKMARK_W) / 2;
        int y = (height - h) / 2;

        boolean wide = w >= 560 && h >= 300;
        int cover = wide ? 12 : 9;
        int pageGap = wide ? 8 : 6;
        int pad = wide ? 12 : 8;
        int headerGap = wide ? 22 : 20;

        int pageTop = y + cover;
        int pageHeight = Math.max(1, h - cover * 2);

        // A portrait page is worth a third of the book at most: the content page must still hold a table.
        int leftWidth = Math.max(100, Math.min(190, Math.round(w * 0.28f)));
        boolean twoPages = w >= MIN_TWO_PAGE_WIDTH;

        Rect left;
        Rect right;
        Rect spine;
        if (twoPages) {
            left = new Rect(x + cover, pageTop, leftWidth, pageHeight);
            right = new Rect(left.right() + pageGap, pageTop, w - cover * 2 - pageGap - leftWidth, pageHeight);
            spine = new Rect(left.right(), pageTop, pageGap, pageHeight);
        } else {
            left = new Rect(0, 0, 0, 0);
            right = new Rect(x + cover, pageTop, Math.max(1, w - cover * 2), pageHeight);
            spine = new Rect(0, 0, 0, 0);
        }

        // The left page is the player's page: a heading line, then the portrait filling what is left. The shop borrows
        // the same column for its keeper card, so rail and card describe the same box.
        boolean cardVisible = twoPages;
        Rect card = cardVisible
                ? new Rect(left.x() + pad, pageTop + pad + headerGap, Math.max(1, left.width() - pad * 2),
                        Math.max(1, pageHeight - pad * 2 - headerGap))
                : new Rect(0, 0, 0, 0);
        Rect rail = card;

        // Bookmarks live on the right edge of the cover, one per page, sized to the number of pages the rail has.
        Rect navigation = new Rect(x + w, pageTop, BOOKMARK_W, pageHeight);

        int stripHeight = wide ? 22 : 18;
        // The strip is a fixed shelf; the content gives up the height, never the other way round.
        int stripBottom = pageTop + pageHeight - pad;
        Rect strip = new Rect(right.x() + pad, Math.max(pageTop + pad + headerGap, stripBottom - stripHeight),
                Math.max(1, right.width() - pad * 2), stripHeight);
        Rect content = new Rect(right.x() + pad, pageTop + pad + headerGap,
                Math.max(1, right.width() - pad * 2),
                Math.max(1, strip.y() - 3 - (pageTop + pad + headerGap)));
        // The footer sits in the leather margin under the pages, so it never eats page height.
        Rect footer = new Rect(x + cover, y + h - cover + 1, Math.max(1, w - cover * 2), Math.max(1, cover - 2));
        Rect close = new Rect(right.right() - pad - 18, pageTop + pad - 2, 18, 18);

        return new MenuLayout(new Rect(x, y, w + BOOKMARK_W, h), close, rail, card, navigation, content, strip,
                footer, left, right, spine);
    }

    /** The leather cover, without the bookmarks that stick out past it. */
    public Rect body() { return new Rect(panel.x(), panel.y(), navigation.x() - panel.x(), panel.height()); }

    public boolean showsTwoPages() { return leftPage.width() > 0; }

    /** True when the left page is wide enough to carry the player card. */
    public boolean showsCard() { return card.width() > 0 && card.height() >= 30; }

    /** The player card, under the name the portrait renderer was written against. */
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

    /** Bookmark slot {@code index} of {@code count}, filling the cover edge. */
    public Rect tab(int index, int count) {
        int pages = Math.max(1, Math.min(MAX_TABS, count));
        if (index < 0 || index >= pages) throw new IllegalArgumentException("Tab index " + index + " of " + pages);
        int height = tabHeight(pages);
        return new Rect(navigation.x(), navigation.y() + index * (height + TAB_GAP), navigation.width(), height);
    }

    /**
     * Bookmark slot {@code index} when the caller does not say how many pages there are. Sizes the edge for
     * {@link #MAX_TABS}, so a caller with fewer pages should pass its own count.
     */
    public Rect tab(int index) { return tab(index, MAX_TABS); }

    /** How tall a bookmark is with {@code count} pages on the edge; never below the height of one line of text. */
    public int tabHeight(int count) {
        int pages = Math.max(1, Math.min(MAX_TABS, count));
        int available = navigation.height() - (pages - 1) * TAB_GAP;
        return Math.max(11, available / pages);
    }

    /** The index of the bookmark under the pointer, or -1. */
    public int tabAt(double px, double py, int count) {
        int pages = Math.max(1, Math.min(MAX_TABS, count));
        for (int index = 0; index < pages; index++) {
            if (tab(index, pages).contains(px, py)) return index;
        }
        return -1;
    }

    /** Rows of a list that fit in the content area at {@code rowHeight}, leaving room for a pager. */
    public int listRows(int rowHeight, int reserved) {
        return Math.max(1, (content.height() - reserved) / Math.max(1, rowHeight));
    }
}
