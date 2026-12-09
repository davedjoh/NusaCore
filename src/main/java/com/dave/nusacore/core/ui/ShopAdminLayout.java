package com.dave.nusacore.core.ui;

import com.dave.nusacore.core.ui.MenuLayout.Rect;

/** The price book shows one page at large GUI scales rather than squeezing both pages. */
public record ShopAdminLayout(Rect panel, Rect header, Rect catalog, Rect detail, Rect status, boolean wide,
        boolean fits) {
    public static final int CONTROL = 22;
    private static final int ROW_STEP = CONTROL + 1;
    private static final int PAD = 6;

    public static ShopAdminLayout at(int width, int height) {
        boolean wide = width >= 456 && height >= 250;
        boolean fits = width >= 300 && height >= 230;
        int w = Math.max(1, Math.min(wide ? 500 : 350, width - 8));
        int h = Math.max(1, Math.min(fits ? (wide ? 242 : 222) : 70, height - 8));
        int x = (width - w) / 2;
        int y = (height - h) / 2;
        int headerHeight = Math.min(26, h);
        int statusHeight = fits ? 24 : h - headerHeight;
        Rect panel = new Rect(x, y, w, h);
        Rect header = new Rect(x, y, w, headerHeight);
        Rect status = new Rect(x, panel.bottom() - statusHeight, w, statusHeight);
        Rect body = new Rect(x + PAD, header.bottom() + PAD, Math.max(0, w - 2 * PAD),
                Math.max(0, h - headerHeight - statusHeight - 2 * PAD));
        if (!wide) {
            Rect detail = new Rect(body.x(), body.y() + CONTROL + 4, body.width(),
                    Math.max(0, body.height() - CONTROL - 4));
            return new ShopAdminLayout(panel, header, body, detail, status, false, fits);
        }
        int left = (body.width() - 10) * 52 / 100;
        return new ShopAdminLayout(panel, header, new Rect(body.x(), body.y(), left, body.height()),
                new Rect(body.x() + left + 10, body.y(), body.width() - left - 10, body.height()), status, true, fits);
    }

    public int catalogRows() { return wide ? 5 : 4; }
    public int pickerRows() { return wide ? 3 : 2; }

    /** The two pages a wide book spreads, or the single compact page. */
    public Rect body() {
        return wide
                ? new Rect(catalog.x(), catalog.y(), detail.right() - catalog.x(), catalog.height())
                : catalog;
    }

    /** The source popup card, centered over the book body. */
    public Rect popup() {
        Rect body = body();
        int w = wide ? 236 : Math.max(1, body.width() - 16);
        int h = Math.min(134, Math.max(1, body.height()));
        return new Rect(body.x() + (body.width() - w) / 2, body.y() + (body.height() - h) / 2, w, h);
    }

    /** One of the two source rows inside the popup: 0 for the held item, 1 for the approved list. */
    public Rect sourceRow(int index) {
        Rect popup = popup();
        return new Rect(popup.x() + PAD, popup.y() + 22 + index * 40, Math.max(0, popup.width() - 2 * PAD), 38);
    }

    public Rect sourceCancel() {
        Rect popup = popup();
        return new Rect(popup.right() - PAD - 64, popup.bottom() - PAD - CONTROL, 64, CONTROL);
    }

    public Rect search() { return new Rect(catalog.x(), catalog.y(), catalog.width() - 80, CONTROL); }
    public Rect add() { return new Rect(search().right() + 4, catalog.y(), 76, CONTROL); }

    public Rect catalogRow(int row) {
        return new Rect(catalog.x(), catalog.y() + 37 + row * ROW_STEP, catalog.width(), CONTROL);
    }

    public Rect pickerRow(int row) {
        return new Rect(detail.x() + PAD, detail.y() + 43 + row * ROW_STEP, detail.width() - 2 * PAD, CONTROL);
    }

    public Rect back() { return new Rect(catalog.x(), catalog.y(), 120, CONTROL); }
    public int pagerY() { return catalog.bottom() - CONTROL; }
    public int actionY() { return detail.bottom() - PAD - CONTROL; }
}
