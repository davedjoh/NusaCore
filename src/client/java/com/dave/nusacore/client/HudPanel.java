package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.quest.QuestHudState;
import com.dave.nusacore.core.quest.QuestTracker;

import io.wispforest.owo.ui.component.Components;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.Containers;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.StackLayout;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.HorizontalAlignment;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.VerticalAlignment;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * The NusaCore sidebar, built from owo-ui components instead of raw fills.
 *
 * <p>owo is used for what it is good at: laying rows out without arithmetic, drawing item icons from the game's own
 * textures, and animating values through {@code AnimatableProperty}. The look now follows the /menu book rather than the
 * older stone HUD: a leather title bar over a parchment page, with the same moss accent for progress. A player should
 * read the sidebar and the book as one product.
 *
 * <p>This class owns no game state. {@link NusaSidebarRenderer} keeps the connection epoch, the snapshot, and the
 * visibility rule, and calls {@link #update} then {@link #render}. Keeping that split means a change to the sidebar's
 * data never has to touch layout code, and a layout change never has to touch the network path.
 */
final class HudPanel {
    private static final int WIDTH = 182;
    private static final int BASE_HEIGHT = 138;
    private static final int QUEST_SECTION = 18;
    private static final int QUEST_ROW = 20;
    private static final int SLIDE_TICKS = 180;
    private static final long FLASH_MILLIS = 700;

    /** One drawn quest row, kept so a progress change costs a string instead of a rebuild. */
    private static final class QuestRowView {
        final LabelComponent title;
        final LabelComponent count;
        final FlowLayout fill;

        QuestRowView(LabelComponent title, LabelComponent count, FlowLayout fill) {
            this.title = title;
            this.count = count;
            this.fill = fill;
        }
    }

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
    private final FlowLayout questList;
    private final List<QuestRowView> questRows = new ArrayList<>();
    private String questSignature = "";

    private long scripFlashUntil;
    private long lastScrip = Long.MIN_VALUE;
    private boolean appeared;

    private HudPanel(int height, boolean withQuests) {
        this.adapter = OwoUIAdapter.createWithoutScreen(0, 0, WIDTH, height, (horizontal, vertical) -> {
            FlowLayout root = Containers.verticalFlow(horizontal, vertical);
            root.surface(HudSurfaces.BOOK);
            root.padding(Insets.of(4, 5, 4, 5));
            root.gap(0);
            return root;
        });
        FlowLayout root = adapter.rootComponent;

        // Title bar. The leather cover matches the /menu book, so the HUD reads as the same object.
        FlowLayout header = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(17));
        header.surface(HudSurfaces.BOOK_COVER);
        header.padding(Insets.both(0, 5));
        header.verticalAlignment(VerticalAlignment.CENTER);
        header.child(label(ClaimMenuText.TITLE, BookPalette.COVER_TEXT, true));
        root.child(header);

        root.child(section(ClaimMenuText.SIDEBAR_PROFILE));

        FlowLayout playerRow = row();
        playerRow.child(label(ClaimMenuText.SIDEBAR_PLAYER, BookPalette.SECONDARY, false));
        playerValue = rightAligned(BookPalette.INK);
        playerRow.child(playerValue);
        root.child(playerRow);

        // The currency row carries the item icon, so it is the one row tall enough to show a 16px sprite.
        scripRow = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
        scripRow.padding(Insets.left(5));
        scripRow.gap(4);
        scripRow.verticalAlignment(VerticalAlignment.CENTER);
        scripIcon = Components.item(new ItemStack(Items.EMERALD));
        scripRow.child(scripIcon);
        scripLabel = label(ClaimMenuText.SIDEBAR_BALANCE, BookPalette.SECONDARY, false);
        scripRow.child(scripLabel);
        scripValue = rightAligned(BookPalette.INK);
        scripRow.child(scripValue);
        root.child(scripRow);

        root.child(section(ClaimMenuText.SIDEBAR_LAND));

        FlowLayout statusRow = row();
        statusRow.child(dot(BookPalette.ACCENT));
        statusValue = rightAligned(BookPalette.INK);
        statusRow.child(label(ClaimMenuText.SIDEBAR_STATUS, BookPalette.SECONDARY, false));
        statusRow.child(statusValue);
        root.child(statusRow);

        // The chunk line gets the whole width: with an "Info" label beside it the value had no room left and was cut.
        FlowLayout detailRow = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(11));
        detailRow.padding(Insets.left(5));
        detailValue = label("", BookPalette.SECONDARY, false);
        detailValue.horizontalSizing(Sizing.fill(100));
        detailRow.child(detailValue);
        root.child(detailRow);

        FlowLayout claimRow = row();
        claimRow.child(label(ClaimMenuText.SIDEBAR_CLAIMS, BookPalette.SECONDARY, false));
        claimValue = rightAligned(BookPalette.INK);
        claimRow.child(claimValue);
        root.child(claimRow);

        // Claim meter: an inset track with a moss fill over it, sized by percentage.
        StackLayout meter = Containers.stack(Sizing.fill(100), Sizing.fixed(5));
        meter.margins(Insets.of(3, 4, 5, 5));
        FlowLayout track = Containers.horizontalFlow(Sizing.fill(100), Sizing.fill(100));
        track.surface(HudSurfaces.solid(BookPalette.INSET));
        meterFill = Containers.horizontalFlow(Sizing.fill(0), Sizing.fill(100));
        meterFill.surface(HudSurfaces.solid(BookPalette.ACCENT));
        meter.child(track);
        meter.child(meterFill);
        root.child(meter);

        if (withQuests) {
            root.child(section(ClaimMenuText.SIDEBAR_QUESTS));
            questList = Containers.verticalFlow(Sizing.fill(100), Sizing.content());
            questList.padding(Insets.left(5));
            root.child(questList);
        } else {
            questList = null;
        }
    }

    /** Builds a panel for the given screen height and quest row count, or reuses the one that already fits. */
    static HudPanel create(boolean compact, int questRows) {
        int rows = Math.max(0, Math.min(3, questRows));
        int height = compact ? 126 : BASE_HEIGHT + (rows > 0 ? QUEST_SECTION + rows * QUEST_ROW : 0);
        HudPanel panel = new HudPanel(height, !compact && rows > 0);
        panel.adapter.inflateAndMount();
        return panel;
    }

    int height() {
        return adapter.height();
    }

    /** How many quest rows fit under the land block on this screen, up to the tracker's own cap. */
    static int fitQuestRows(int screenHeight, int margin, int desired) {
        int available = screenHeight - margin * 2 - BASE_HEIGHT - QUEST_SECTION;
        return Math.max(0, Math.min(3, Math.min(desired, available / QUEST_ROW)));
    }

    /** Moves the panel to the top-right corner, in GUI coordinates. */
    void place(int screenWidth, int margin) {
        adapter.moveAndResize(screenWidth - WIDTH - margin, margin, WIDTH, height());
    }

    /**
     * Applies one snapshot.
     *
     * <p>Text changes do not rebuild the tree; only the labels are set, so a value that changes every tick costs a
     * string, not a layout pass. The quest rows are rebuilt only when the set of quests changes, not on every count.
     */
    void update(String playerName, ClaimMenuView.Status status, String detail, boolean currentChunk,
            int ownedClaims, CurrencyHudState currency, long scrip, QuestHudState questState,
            List<QuestTracker.Tracked> quests) {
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
                ? BookPalette.ACCENT : BookPalette.INK));

        if (currentChunk) {
            statusValue.text(Component.literal(ClaimMenuText.status(status)));
            statusValue.color(Color.ofArgb(switch (status) {
                case OTHER -> BookPalette.DANGER;
                case UNKNOWN, WILDERNESS -> BookPalette.SECONDARY;
                case OWN, ADMIN -> BookPalette.INK;
            }));
            detailValue.text(Component.literal(detail == null ? "" : detail));
            claimValue.text(Component.literal(ClaimMenuText.claimSlot(ownedClaims, 1)));
            meterFill.horizontalSizing(Sizing.fill(ownedClaims > 0 ? 100 : 0));
        } else {
            statusValue.text(Component.literal(ClaimMenuText.HUD_WAITING));
            statusValue.color(Color.ofArgb(BookPalette.SECONDARY));
            detailValue.text(Component.literal(ClaimMenuText.SIDEBAR_WAITING));
            claimValue.text(Component.literal(""));
            meterFill.horizontalSizing(Sizing.fill(0));
        }

        updateQuests(questState, quests);

        if (!appeared) {
            appeared = true;
            // Slide in once per panel, so joining a world does not make the sidebar pop.
            adapter.rootComponent.margins().animate(SLIDE_TICKS,
                    io.wispforest.owo.ui.core.Easing.CUBIC, Insets.none());
        }
    }

    /**
     * Rebuilds the quest rows when the chosen set changes, and updates their counts otherwise.
     *
     * <p>The signature leaves progress out on purpose: a block break changes a count, not which quests the tracker
     * picked, and rebuilding three rows per block break would be wasted layout work.
     */
    private void updateQuests(QuestHudState state, List<QuestTracker.Tracked> quests) {
        if (questList == null) return;
        List<QuestTracker.Tracked> rows = state == QuestHudState.READY ? quests : List.of();
        String signature = state.name() + "|" + rows.stream()
                .map(quest -> quest.title() + '~' + quest.daily() + '~' + quest.guild() + '~' + quest.contract())
                .collect(java.util.stream.Collectors.joining("|"));
        if (!signature.equals(questSignature)) {
            questSignature = signature;
            rebuildQuests(state, rows);
        }
        for (int index = 0; index < questRows.size() && index < rows.size(); index++) {
            QuestRowView view = questRows.get(index);
            QuestTracker.Tracked quest = rows.get(index);
            String count = String.format(ClaimMenuText.SIDEBAR_QUEST_PROGRESS, quest.progress(), quest.target());
            view.count.text(Component.literal(count));
            view.fill.horizontalSizing(Sizing.fill(quest.percent()));
        }
    }

    private void rebuildQuests(QuestHudState state, List<QuestTracker.Tracked> quests) {
        questList.clearChildren();
        questRows.clear();
        if (quests.isEmpty()) {
            String message = switch (state) {
                case LOADING -> ClaimMenuText.SIDEBAR_QUESTS_LOADING;
                case UNAVAILABLE -> ClaimMenuText.SIDEBAR_QUESTS_UNAVAILABLE;
                case HIDDEN -> "";
                case READY -> ClaimMenuText.SIDEBAR_QUESTS_EMPTY;
            };
            if (!message.isEmpty()) {
                FlowLayout messageRow = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(14));
                messageRow.child(label(message, BookPalette.SECONDARY, false));
                questList.child(messageRow);
            }
            return;
        }
        for (QuestTracker.Tracked quest : quests) {
            FlowLayout row = Containers.verticalFlow(Sizing.fill(100), Sizing.fixed(QUEST_ROW - 2));
            row.gap(1);

            FlowLayout line = Containers.horizontalFlow(Sizing.fill(100), Sizing.fixed(10));
            line.gap(3);
            line.verticalAlignment(VerticalAlignment.CENTER);
            FlowLayout marker = Containers.horizontalFlow(Sizing.fixed(3), Sizing.fixed(7));
            marker.surface(HudSurfaces.solid(quest.daily() ? BookPalette.ACCENT
                    : quest.contract() ? BookPalette.BORDER : BookPalette.COVER));
            line.child(marker);
            String count = String.format(ClaimMenuText.SIDEBAR_QUEST_PROGRESS, quest.progress(), quest.target());
            int titleRoom = Math.max(20, WIDTH - 16 - Minecraft.getInstance().font.width(count));
            LabelComponent title = label(Minecraft.getInstance().font.plainSubstrByWidth(quest.title(), titleRoom),
                    BookPalette.INK, false);
            title.horizontalSizing(Sizing.expand());
            LabelComponent countLabel = label(count, BookPalette.SECONDARY, false);
            line.child(title);
            line.child(countLabel);
            row.child(line);

            StackLayout bar = Containers.stack(Sizing.fill(100), Sizing.fixed(3));
            bar.margins(Insets.of(1, 0, 0, 0));
            FlowLayout track = Containers.horizontalFlow(Sizing.fill(100), Sizing.fill(100));
            track.surface(HudSurfaces.solid(BookPalette.INSET));
            FlowLayout fill = Containers.horizontalFlow(Sizing.fill(quest.percent()), Sizing.fill(100));
            fill.surface(HudSurfaces.solid(BookPalette.ACCENT));
            bar.child(track);
            bar.child(fill);
            row.child(bar);

            questList.child(row);
            questRows.add(new QuestRowView(title, countLabel, fill));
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
        bar.surface(HudSurfaces.BOOK_BAR);
        bar.padding(Insets.left(5));
        bar.margins(Insets.of(3, 1, 0, 0));
        bar.verticalAlignment(VerticalAlignment.CENTER);
        bar.child(label(text, BookPalette.INK, false));
        return bar;
    }

    private static FlowLayout dot(int argb) {
        FlowLayout dot = Containers.horizontalFlow(Sizing.fixed(5), Sizing.fixed(5));
        dot.surface(HudSurfaces.solid(argb));
        return dot;
    }
}