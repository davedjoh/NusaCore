package com.dave.nusacore.client;

import io.wispforest.owo.ui.core.OwoUIDrawContext;
import io.wispforest.owo.ui.core.ParentComponent;
import io.wispforest.owo.ui.core.Surface;

/**
 * The NusaCore panel surfaces, drawn by hand so owo keeps our stone palette instead of its own.
 *
 * <p>owo's built-in {@code Surface.PANEL} is a grey vanilla nine-patch. {@link Surface} is a functional interface, so
 * these replace it outright: the same 1px border, inset highlight and moss bar the rest of the mod uses, with no
 * texture files and no nine-patch to maintain.
 */
final class HudSurfaces {
    /** Outer border, inner panel, then a bright edge on the top and left. */
    static final Surface STONE = (context, component) -> {
        int x = component.x();
        int y = component.y();
        int right = x + component.width();
        int bottom = y + component.height();
        context.fill(x, y, right, bottom, MenuPalette.BORDER);
        context.fill(x + 1, y + 1, right - 1, bottom - 1, MenuPalette.PANEL);
        context.fill(x + 2, y + 2, right - 2, y + 3, MenuPalette.HIGHLIGHT);
        context.fill(x + 2, y + 2, x + 3, bottom - 2, MenuPalette.HIGHLIGHT);
    };

    /** A recessed bar, used behind section headings. */
    static final Surface INSET_BAR = (context, component) -> {
        int x = component.x();
        int y = component.y();
        int right = x + component.width();
        int bottom = y + component.height();
        context.fill(x, y, right, bottom, MenuPalette.INSET);
        context.fill(x, y, right, y + 1, MenuPalette.HIGHLIGHT);
    };

    /** The moss title bar. */
    static final Surface ACCENT_BAR = (context, component) -> {
        int x = component.x();
        int y = component.y();
        int right = x + component.width();
        int bottom = y + component.height();
        context.fill(x, y, right, bottom, MenuPalette.ACCENT);
        context.fill(x, bottom - 1, right, bottom, MenuPalette.HIGHLIGHT);
    };

    /** A solid fill in one palette colour, for meters and dots. */
    static Surface solid(int argb) {
        return (OwoUIDrawContext context, ParentComponent component) ->
                context.fill(component.x(), component.y(),
                        component.x() + component.width(), component.y() + component.height(), argb);
    }

    /** The book's parchment page, with the same 1px border and top-left highlight as the stone panel. */
    static final Surface BOOK = (context, component) -> {
        int x = component.x();
        int y = component.y();
        int right = x + component.width();
        int bottom = y + component.height();
        context.fill(x, y, right, bottom, BookPalette.BORDER);
        context.fill(x + 1, y + 1, right - 1, bottom - 1, BookPalette.PANEL);
        context.fill(x + 2, y + 2, right - 2, y + 3, BookPalette.HIGHLIGHT);
        context.fill(x + 2, y + 2, x + 3, bottom - 2, BookPalette.HIGHLIGHT);
    };

    /** A recessed parchment bar, used behind section headings. */
    static final Surface BOOK_BAR = (context, component) -> {
        int x = component.x();
        int y = component.y();
        int right = x + component.width();
        int bottom = y + component.height();
        context.fill(x, y, right, bottom, BookPalette.INSET);
        context.fill(x, y, right, y + 1, BookPalette.HIGHLIGHT);
    };

    /** The leather title bar. */
    static final Surface BOOK_COVER = (context, component) -> {
        int x = component.x();
        int y = component.y();
        int right = x + component.width();
        int bottom = y + component.height();
        context.fill(x, y, right, bottom, BookPalette.COVER);
        context.fill(x, bottom - 1, right, bottom, BookPalette.COVER_MUTED);
    };

    private HudSurfaces() {
    }
}
