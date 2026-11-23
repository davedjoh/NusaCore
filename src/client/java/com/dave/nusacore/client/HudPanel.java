package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.message.ClaimMenuText;

import io.wispforest.owo.ui.component.Components;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.Containers;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.HorizontalAlignment;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.VerticalAlignment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The NusaCore sidebar, built from owo-ui components instead of raw fills.
 *
 * <p>owo is used for what it is good at: laying rows out without arithmetic, drawing item icons from the game's own
 * textures, and animating values through {@code AnimatableProperty}. The look is still ours — every panel is drawn by
 * {@link HudSurfaces}, not by owo's grey default, so the stone and moss palette does not move.
 *
 * <p>This class owns no game state. {@link NusaSidebarRenderer} keeps the connection epoch, the snapshot, and the
 * visibility rule, and calls {@link #update} then {@link #render}. Keeping that split means a change to the sidebar's
 * data never has to touch layout code, and a layout change never has to touch the network path.
 */
final class HudPanel {
    private static final int WIDTH = 182;
    private static final int FULL_HEIGHT = 138;
    private static final int COMPACT_HEIGHT = 126;
    private static final int SLIDE_TICKS = 180;
    private static final long FLASH_MILLIS = 700;

    private final OwoUIAdapter<FlowLayout> adapter;
    private final LabelComponent playerValue;
    private final LabelComponent scripLabel;
    private final LabelComponent scripValue;
    private final FlowLayout scripRow;
    private final io.wispforest.owo.ui.component.ItemComponent scripIcon;
    private final FlowLayout meterFill;
    private final LabelComponent statusValue;
    private final LabelComponent detailValue;
    private final LabelComponent claimValue;

    private long scripFlashUntil;
    private long lastScrip = Long.MIN_VALUE;
    private boolean appeared;

    private HudPanel(int height) {
        this.adapter = OwoUIAdapter.createWithoutScreen(0, 0, WIDTH, height, (horizontal, vertical) -> {
            FlowLayout root = Containers.verticalFlow(horizontal, vertical);
            root.surface(HudSurfaces.STONE);
            root.padding(Insets.of(4, 5, 4, 5));
            root.gap(0);
            return root;
        });
        FlowLayout root = adapter.rootComponent;

        // Title bar. owo's default panel is replaced by our own moss bar.
        FlowLayout header = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(17));
        header.surface(HudSurfaces.ACCENT_BAR);
        header.padding(Insets.both(0, 5));
        header.verticalAlignment(VerticalAlignment.CENTER);
        header.child(label(ClaimMenuText.TITLE, MenuPalette.ACCENT_TEXT, true));
        root.child(header);

        root.child(section(ClaimMenuText.SIDEBAR_PROFILE));

        FlowLayout playerRow = row();
        playerRow.child(label(ClaimMenuText.SIDEBAR_PLAYER, MenuPalette.SECONDARY, false));
        playerValue = rightAligned(MenuPalette.INK);
        playerRow.child(playerValue);
        root.child(playerRow);

        // The currency row carries the item icon, so it is the one row tall enough to show a 16px sprite.
        scripRow = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
        scripRow.padding(Insets.left(5));
        scripRow.gap(4);
        scripRow.verticalAlignment(VerticalAlignment.CENTER);
        scripIcon = Components.item(new ItemStack(Items.EMERALD));
        scripRow.child(scripIcon);
        scripLabel = label(ClaimMenuText.SIDEBAR_BALANCE, MenuPalette.SECONDARY, false);
        scripRow.child(scripLabel);
        scripValue = rightAligned(MenuPalette.INK);
        scripRow.child(scripValue);
        root.child(scripRow);

        root.child(section(ClaimMenuText.SIDEBAR_LAND));

        FlowLayout statusRow = row();
        statusRow.child(dot(MenuPalette.ACCENT));
        statusValue = rightAligned(MenuPalette.INK);
        statusRow.child(label(ClaimMenuText.SIDEBAR_STATUS, MenuPalette.SECONDARY, false));
        statusRow.child(statusValue);
        root.child(statusRow);

        // The chunk line gets the whole width: with an "Info" label beside it the value had no room left and was cut.
        FlowLayout detailRow = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(11));
        detailRow.padding(Insets.left(5));
        detailValue = label("", MenuPalette.SECONDARY, false);
        detailValue.horizontalSizing(Sizing.fill(100));
        detailRow.child(detailValue);
        root.child(detailRow);

        FlowLayout claimRow = row();
        claimRow.child(label(ClaimMenuText.SIDEBAR_CLAIMS, MenuPalette.SECONDARY, false));
        claimValue = rightAligned(MenuPalette.INK);
        claimRow.child(claimValue);
        root.child(claimRow);

        // Claim meter: an inset track with a moss fill over it, sized by percentage.
        io.wispforest.owo.ui.container.StackLayout meter =
                Containers.stack(Sizing.fill(100), Sizing.fixed(5));
        meter.margins(Insets.of(3, 4, 5, 5));
        FlowLayout track = Containers.horizontalFlow(Sizing.fill(100), Sizing.fill(100));
        track.surface(HudSurfaces.solid(MenuPalette.INSET));
        meterFill = Containers.horizontalFlow(Sizing.fill(0), Sizing.fill(100));
        meterFill.surface(HudSurfaces.solid(MenuPalette.ACCENT));
        meter.child(track);
        meter.child(meterFill);
        root.child(meter);
    }

    /** Builds a panel for the given screen height, or reuses the one that already fits. */
    static HudPanel create(boolean compact) {
        HudPanel panel = new HudPanel(compact ? COMPACT_HEIGHT : FULL_HEIGHT);
        panel.adapter.inflateAndMount();
        return panel;
    }

    int height() {
        return adapter.height();
    }

    /** Moves the panel to the top-right corner, in GUI coordinates. */
    void place(int screenWidth, int margin) {
        adapter.moveAndResize(screenWidth - WIDTH - margin, margin, WIDTH, height());
    }

    /**
     * Applies one snapshot.
     *
     * <p>Text changes do not rebuild the tree; only the labels are set, so a value that changes every tick costs a
     * string, not a layout pass.
     */
    void update(String playerName, ClaimMenuView.Status status, String detail, boolean currentChunk,
            int ownedClaims, CurrencyHudState currency, long scrip) {
        playerValue.text(Component.literal(playerName));

        boolean showCurrency = currency != CurrencyHudState.HIDDEN;
        scripRow.verticalSizing(showCurrency ? Sizing.fixed(16) : Sizing.fixed(0));
        scripIcon.verticalSizing(showCurrency ? Sizing.content() : Sizing.fixed(0));

        String balance = switch (currency) {
            case READY -> Long.toString(scrip);
            case LOADING -> ClaimMenuText.SIDEBAR_CURRENCY_LOADING;
            case UNAVAILABLE -> ClaimMenuText.SIDEBAR_CURRENCY_UNAVAILABLE;
            case HIDDEN -> "";
        };
        scripValue.text(Component.literal(balance));
        if (currency == CurrencyHudState.READY && scrip != lastScrip) {
            // Flash the new balance so a change is noticed without watching the number.
            if (lastScrip != Long.MIN_VALUE) {
                scripFlashUntil = System.currentTimeMillis() + FLASH_MILLIS;
            }
            lastScrip = scrip;
        }
        scripValue.color(Color.ofArgb(System.currentTimeMillis() < scripFlashUntil
                ? MenuPalette.ACCENT : MenuPalette.INK));

        if (currentChunk) {
            statusValue.text(Component.literal(ClaimMenuText.status(status)));
            statusValue.color(Color.ofArgb(switch (status) {
                case OTHER -> MenuPalette.DANGER;
                case UNKNOWN, WILDERNESS -> MenuPalette.SECONDARY;
                case OWN, ADMIN -> MenuPalette.INK;
            }));
            detailValue.text(Component.literal(detail == null ? "" : detail));
            claimValue.text(Component.literal(ClaimMenuText.claimSlot(ownedClaims, 1)));
            meterFill.horizontalSizing(Sizing.fill(ownedClaims > 0 ? 100 : 0));
        } else {
            statusValue.text(Component.literal(ClaimMenuText.HUD_WAITING));
            statusValue.color(Color.ofArgb(MenuPalette.SECONDARY));
            detailValue.text(Component.literal(ClaimMenuText.SIDEBAR_WAITING));
            claimValue.text(Component.literal(""));
            meterFill.horizontalSizing(Sizing.fill(0));
        }

        if (!appeared) {
            appeared = true;
            // Slide in once per panel, so joining a world does not make the sidebar pop.
            adapter.rootComponent.margins().animate(SLIDE_TICKS,
                    io.wispforest.owo.ui.core.Easing.CUBIC, Insets.none());
        }
    }

    void render(GuiGraphics graphics, float partialTick) {
        adapter.render(graphics, 0, 0, partialTick);
    }

    // --- small builders, kept here so the structure above reads as the panel does ---

    private static LabelComponent label(String text, int argb, boolean shadow) {
        LabelComponent label = Components.label(Component.literal(text));
        label.color(Color.ofArgb(argb));
        label.shadow(shadow);
        return label;
    }

    private static LabelComponent rightAligned(int argb) {
        LabelComponent label = Components.label(Component.empty());
        label.color(Color.ofArgb(argb));
        label.horizontalTextAlignment(HorizontalAlignment.RIGHT);
        // expand, not fill: fill(100) would take the whole row width and push past the panel edge, which is what
        // cut the values off on the right. expand takes only what is left after the other children.
        label.horizontalSizing(Sizing.expand());
        return label;
    }

    private static FlowLayout row() {
        FlowLayout row = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(11));
        row.padding(Insets.left(5));
        row.gap(3);
        row.verticalAlignment(VerticalAlignment.CENTER);
        return row;
    }

    private static FlowLayout section(String text) {
        FlowLayout bar = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(14));
        bar.surface(HudSurfaces.INSET_BAR);
        bar.padding(Insets.left(5));
        bar.margins(Insets.of(3, 1, 0, 0));
        bar.verticalAlignment(VerticalAlignment.CENTER);
        bar.child(label(text, MenuPalette.INK, false));
        return bar;
    }

    private static FlowLayout dot(int argb) {
        FlowLayout dot = Containers.horizontalFlow(Sizing.fixed(5), Sizing.fixed(5));
        dot.surface(HudSurfaces.solid(argb));
        return dot;
    }
}
