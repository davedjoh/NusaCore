package com.dave.nusacore.client;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.message.ShopMenuText;
import com.dave.nusacore.core.shop.BulkPricing;
import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.core.ui.MenuLayout;
import com.dave.nusacore.core.ui.ShopLayout;
import com.dave.nusacore.network.ShopActionResultPayload;
import com.dave.nusacore.network.ShopPayload;
import com.dave.nusacore.network.ShopPreviewPayload;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dave.nusacore.client.MenuPalette.*;

/**
 * The shop as a chest: a staging box, the player's bag, and one action strip. Nothing scrolls.
 *
 * <p>The screen exists because a list of forty priced rows made a player scroll to find what they were carrying. A
 * chest removes the list: the player stages what they want to sell, and the box shows what that pays. The amount is
 * therefore a choice, not "everything the server can find", which is also why one click can no longer empty a stack by
 * accident.
 *
 * <p>Every number comes from the server. The unit price and the standing penalty arrive in the snapshot; the total
 * under the box arrives in a preview priced by the same function the sale uses. The screen never multiplies anything,
 * so the number the player reads is the number the sale pays.
 *
 * <p>Staging is client-side and keyed by item type, one slot per type. It survives a snapshot refresh and is pruned to
 * what the player still carries, so a sale that moved items cannot leave a phantom count behind.
 */
final class ShopScreen extends Screen {
    private static final int STAGING_SLOTS = ShopLayout.COLUMNS * ShopLayout.STAGING_ROWS;
    private static final int BAG_SLOTS = ShopLayout.COLUMNS * ShopLayout.BAG_ROWS;
    private static final int BUTTON_HEIGHT = 20;
    private static final int SELL_WIDTH = 78;
    private static final int CLEAR_WIDTH = 68;

    private final long menuId;
    private ShopPayload snapshot;
    private ShopLayout layout;
    private Map<String, ShopPayload.Entry> prices = Map.of();
    /** What the shop pays for an item it did not name, or 0 when it buys only the named ones. */
    private long defaultPrice;

    /** What the player staged, in the order they staged it. One entry per item type. */
    private final Map<String, Integer> staged = new LinkedHashMap<>();
    /** The last preview the server sent, and the staged set it was computed for. */
    private List<ShopPreviewPayload.Quote> quotes = List.of();
    private List<ShopLine> previewed = List.of();
    /** The set the last preview request carried; the reply is trusted only against this, not against the live box. */
    private List<ShopLine> requested = List.of();
    private long previewTotal;
    private long previewCounter;
    private long lastPreviewRequestId;

    private String feedback = "";
    private int feedbackTone = INK;
    private boolean closed;

    ShopScreen(ShopPayload snapshot) {
        super(Component.literal(ShopMenuText.TITLE));
        this.snapshot = snapshot;
        this.menuId = snapshot.menuId();
        this.prices = index(snapshot);
    }

    long menuId() {
        return menuId;
    }

    @Override protected void init() {
        layout = ShopLayout.at(width, height);
        requestPreview();
    }

    void update(ShopPayload value) {
        snapshot = value;
        prices = index(value);
        defaultPrice = value.defaultPrice();
        prune();
        requestPreview();
    }

    void acceptPreview(ShopPreviewPayload payload) {
        if (payload.requestId() != lastPreviewRequestId) return;
        if (!payload.fresh()) {
            // The server no longer recognises this menu; the next snapshot decides what the box may show.
            quotes = List.of();
            previewed = List.of();
            previewTotal = 0;
            return;
        }
        quotes = payload.quotes();
        previewTotal = payload.total();
        // The reply describes what was asked, not what the box holds now; if the player changed the box meanwhile,
        // previewed stays behind and the strip keeps saying it is counting.
        previewed = requested;
    }

    void acceptResult(ShopActionResultPayload result) {
        feedback = ShopMenuText.result(result.messageKey(), result.arguments().toArray())
                .orElse(result.messageKey());
        feedbackTone = result.success() ? INK : (result.definite() ? DANGER : SECONDARY);
        if (result.success()) {
            staged.clear();
            quotes = List.of();
            previewed = List.of();
            previewTotal = 0;
        }
        requestPreview();
    }

    /** Called on disconnect: the server is gone, so no close packet is sent. */
    void detach() {
        closed = true;
    }

    @Override public void removed() {
        if (!closed) ShopClient.close(menuId);
        closed = true;
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override public Component getNarrationMessage() {
        String state;
        if (snapshot.readiness() == ShopPayload.READY) {
            state = staged.size() + " " + ShopMenuText.STAGING + ", "
                    + (isComputing() ? ShopMenuText.COMPUTING : previewTotal + " Scrip");
        } else {
            state = ShopMenuText.result(snapshot.readiness() == ShopPayload.NOT_CONFIGURED
                    ? Messages.SHOP_MENU_NOT_CONFIGURED : Messages.SHOP_MENU_NOT_READY)
                    .orElse(ShopMenuText.RULE_UNKNOWN);
        }
        return Component.literal(ShopMenuText.TITLE + ". " + state + ". " + feedback);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Staging
    // ---------------------------------------------------------------------------------------------------------

    private static Map<String, ShopPayload.Entry> index(ShopPayload value) {
        Map<String, ShopPayload.Entry> map = new HashMap<>();
        for (ShopPayload.Entry entry : value.entries()) map.put(entry.itemId(), entry);
        return Map.copyOf(map);
    }

    /** True when the shop pays for this item: either it is named, or a default price covers everything. */
    private boolean buys(String itemId) {
        return prices.containsKey(itemId) || defaultPrice > 0;
    }

    private void prune() {        staged.entrySet().removeIf(entry -> {
            int carried = carried(entry.getKey());
            if (carried < 1) return true;
            entry.setValue(Math.min(entry.getValue(), carried));
            return false;
        });
    }

    private List<ShopLine> stagedLines() {
        List<ShopLine> lines = new ArrayList<>(staged.size());
        for (Map.Entry<String, Integer> entry : staged.entrySet()) {
            int count = Math.min(entry.getValue(), BulkPricing.MAX_UNITS);
            if (count < 1) continue;
            lines.add(new ShopLine(entry.getKey(), count));
        }
        return List.copyOf(lines);
    }

    private boolean isComputing() {
        return !staged.isEmpty() && !previewed.equals(stagedLines());
    }

    private void requestPreview() {
        List<ShopLine> lines = stagedLines();
        if (lines.isEmpty()) {
            quotes = List.of();
            previewed = List.of();
            requested = List.of();
            previewTotal = 0;
            return;
        }
        if (snapshot == null || snapshot.readiness() != ShopPayload.READY) return;
        lastPreviewRequestId = ++previewCounter;
        // Until the answer lands the box says it is counting, rather than showing a total for an older set.
        requested = lines;
        previewed = List.of();
        ShopClient.preview(menuId, snapshot.revision(), lastPreviewRequestId, lines);
    }

    private void stage(int bagIndex) {
        ItemStack stack = bagStack(bagIndex);
        if (stack.isEmpty()) return;
        String id = idOf(stack);
        if (!buys(id)) {
            feedback = ShopMenuText.TOOLTIP_NOT_BUY;
            feedbackTone = DANGER;
            return;
        }
        int carried = carried(id);
        int current = staged.getOrDefault(id, 0);
        if (current < 1 && staged.size() >= STAGING_SLOTS) {
            feedback = String.format(ShopMenuText.FULL, STAGING_SLOTS);
            feedbackTone = DANGER;
            return;
        }
        int add = hasShiftDown() ? carried : stack.getCount();
        int next = Math.min(carried, current + add);
        if (next <= current) return;
        staged.put(id, next);
        feedback = "";
        requestPreview();
    }

    private void unstage(int stagingIndex) {
        int index = 0;
        for (String id : List.copyOf(staged.keySet())) {
            if (index++ != stagingIndex) continue;
            staged.remove(id);
            feedback = "";
            requestPreview();
            return;
        }
    }

    private void sellStaged() {
        if (staged.isEmpty() || snapshot.readiness() != ShopPayload.READY) return;
        ShopClient.sell(menuId, snapshot.revision(), stagedLines());
    }

    // ---------------------------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------------------------

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        g.fill(0, 0, width, height, 0x90000000);
        MenuLayout.Rect panel = layout.frame().panel();
        g.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), PANEL);
        border(g, panel, BORDER);
        g.fill(panel.x() + 1, panel.y() + 1, panel.right() - 1, panel.y() + 2, HIGHLIGHT);
        g.fill(panel.x() + 1, panel.y() + 1, panel.x() + 2, panel.bottom() - 1, HIGHLIGHT);

        drawHeader(g, mouseX, mouseY);
        drawRail(g);
        if (snapshot.readiness() == ShopPayload.READY) {
            drawZone(g, layout.staging());
            drawZone(g, layout.bag());
            drawGrid(g, layout.stagingGrid(), ShopLayout.STAGING_ROWS, true);
            drawGrid(g, layout.bagGrid(), ShopLayout.BAG_ROWS, false);
            drawZoneLabels(g);
        } else {
            drawNotReady(g);
        }
        drawStrip(g);
        drawFooter(g);
        drawTooltip(g, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics g, int mouseX, int mouseY) {
        MenuLayout.Rect panel = layout.frame().panel();
        g.pose().pushPose();
        g.pose().translate(panel.x() + 14, panel.y() + 9, 0);
        g.pose().scale(1.35f, 1.35f, 1f);
        g.drawString(font, ShopMenuText.TITLE, 0, 0, INK, false);
        g.pose().popPose();

        MenuLayout.Rect close = closeRect();
        String balance = String.format(ShopMenuText.BALANCE, snapshot.balance());
        int chipWidth = font.width(balance) + 16;
        int chipX = close.x() - 6 - chipWidth;
        int chipY = close.y() + 1;
        // The subtitle gives way to the balance chip rather than running underneath it.
        int subtitleRoom = chipX - 8 - (panel.x() + 14);
        String subtitle = ShopMenuText.SUBTITLE;
        if (font.width(subtitle) > subtitleRoom) {
            subtitle = font.plainSubstrByWidth(subtitle, Math.max(0, subtitleRoom - font.width("..."))) + "...";
        }
        if (subtitleRoom > 20) g.drawString(font, subtitle, panel.x() + 14, panel.y() + 26, SECONDARY, false);
        g.fill(chipX, chipY, chipX + chipWidth, chipY + 18, INSET);
        border(g, new MenuLayout.Rect(chipX, chipY, chipWidth, 18), BORDER);
        g.fill(chipX + 4, chipY + 6, chipX + 10, chipY + 12, ACCENT);
        g.drawString(font, balance, chipX + 13, chipY + 5, INK, false);

        g.fill(close.x(), close.y(), close.right(), close.bottom(), close.contains(mouseX, mouseY) ? HIGHLIGHT : PANEL);
        border(g, close, BORDER);
        String cross = "X";
        g.drawString(font, cross, close.x() + (close.width() - font.width(cross)) / 2,
                close.y() + (close.height() - font.lineHeight) / 2 + 1, INK, false);
    }

    private void drawRail(GuiGraphics g) {
        MenuLayout.Rect rail = layout.frame().rail();
        if (rail.width() < 40) return;
        g.fill(rail.x(), rail.y(), rail.right(), rail.bottom(), ZONE);
        border(g, rail, BORDER);

        int cardHeight = 48;
        g.fill(rail.x() + 1, rail.y() + 1, rail.right() - 1, rail.y() + 1 + cardHeight, INSET);
        drawKeeperFace(g, rail.x() + rail.width() / 2, rail.y() + 5);
        g.drawString(font, ShopMenuText.TITLE, rail.x() + (rail.width() - font.width(ShopMenuText.TITLE)) / 2,
                rail.y() + 26, INK, false);
        String kinds = snapshot.buysEverything()
                ? ShopMenuText.KINDS_ALL
                : String.format(ShopMenuText.KINDS, snapshot.totalPriced());
        g.drawString(font, kinds, rail.x() + (rail.width() - font.width(kinds)) / 2, rail.y() + 37, SECONDARY, false);

        int y = rail.y() + cardHeight + 8;
        g.drawString(font, ShopMenuText.HOW_TITLE, rail.x() + 4, y, SECONDARY, false);
        y += 11;
        for (String line : List.of(ShopMenuText.HOW_CLICK, ShopMenuText.HOW_SHIFT, ShopMenuText.HOW_BACK)) {
            for (var wrapped : font.split(Component.literal(line), rail.width() - 8)) {
                g.drawString(font, wrapped, rail.x() + 4, y, INK, false);
                y += font.lineHeight + 1;
            }
            y += 3;
        }

        // The bulk rule sits at the bottom, where it is read once rather than competing with the box.
        String rule = snapshot.hasPricing()
                ? ShopMenuText.rule(snapshot.dropPercent(), snapshot.threshold(), snapshot.recoveryPercent())
                : ShopMenuText.RULE_UNKNOWN;
        var lines = font.split(Component.literal(rule), rail.width() - 8);
        int ruleHeight = lines.size() * (font.lineHeight + 1);
        int ruleTop = rail.bottom() - 5 - ruleHeight;
        g.fill(rail.x() + 1, ruleTop - 5, rail.right() - 1, ruleTop - 4, BORDER);
        int lineY = ruleTop;
        for (var wrapped : lines) {
            g.drawString(font, wrapped, rail.x() + 4, lineY, SECONDARY, false);
            lineY += font.lineHeight + 1;
        }
    }

    private void drawKeeperFace(GuiGraphics g, int centreX, int top) {
        int x = centreX - 8;
        g.fill(x, top, x + 16, top + 16, 0xFFC9A07A);
        g.fill(x, top, x + 16, top + 5, 0xFF8A6A4A);
        g.fill(x + 3, top + 8, x + 5, top + 10, 0xFF2C2A26);
        g.fill(x + 11, top + 8, x + 13, top + 10, 0xFF2C2A26);
        g.fill(x + 7, top + 9, x + 9, top + 16, 0xFFA87F5C);
        border(g, new MenuLayout.Rect(x - 1, top - 1, 18, 18), BORDER);
    }

    private void drawZone(GuiGraphics g, MenuLayout.Rect zone) {
        g.fill(zone.x(), zone.y(), zone.right(), zone.bottom(), ZONE);
        border(g, zone, BORDER);
    }

    private void drawZoneLabels(GuiGraphics g) {
        MenuLayout.Rect staging = layout.staging();
        MenuLayout.Rect bag = layout.bag();
        g.drawString(font, ShopMenuText.STAGING, staging.x() + 4, staging.y() + 2, INK, false);
        String stagedLabel = String.format(ShopMenuText.STAGING_COUNT, staged.size(), STAGING_SLOTS);
        g.drawString(font, stagedLabel, staging.right() - 4 - font.width(stagedLabel), staging.y() + 2, SECONDARY, false);
        g.drawString(font, ShopMenuText.BAG, bag.x() + 4, bag.y() + 2, INK, false);
        String bagLabel = String.format(ShopMenuText.BAG_COUNT, BAG_SLOTS);
        g.drawString(font, bagLabel, bag.right() - 4 - font.width(bagLabel), bag.y() + 2, SECONDARY, false);
    }

    private void drawGrid(GuiGraphics g, MenuLayout.Rect grid, int rows, boolean staging) {
        for (int index = 0; index < ShopLayout.COLUMNS * rows; index++) {
            MenuLayout.Rect r = layout.slotRect(grid, index);
            ItemStack stack = staging ? stagedStack(index) : bagStack(index);
            drawSlot(g, r);
            if (stack.isEmpty()) {
                if (staging && index == 0 && staged.isEmpty()) {
                    g.drawString(font, ShopMenuText.EMPTY_STAGING, r.right() + 8, r.y() + 4, SECONDARY, false);
                }
                continue;
            }
            boolean buyable = buys(idOf(stack));
            drawItem(g, r, stack, buyable);
            drawCount(g, r, staging ? stagedCount(index) : stack.getCount());
            if (staging) drawPaid(g, r, idOf(stack));
        }
    }

    private void drawSlot(GuiGraphics g, MenuLayout.Rect r) {
        g.fill(r.x(), r.y(), r.right(), r.bottom(), SLOT);
        g.fill(r.x(), r.y(), r.right(), r.y() + 1, SLOT_DARK);
        g.fill(r.x(), r.y(), r.x() + 1, r.bottom(), SLOT_DARK);
        g.fill(r.x(), r.bottom() - 1, r.right(), r.bottom(), SLOT_LIGHT);
        g.fill(r.right() - 1, r.y(), r.right(), r.bottom(), SLOT_LIGHT);
    }

    private void drawItem(GuiGraphics g, MenuLayout.Rect r, ItemStack stack, boolean buyable) {
        float scale = Math.min(1f, (r.width() - 2) / 16f);
        float drawn = 16f * scale;
        float inset = (r.width() - drawn) / 2f;
        g.pose().pushPose();
        g.pose().translate(r.x() + inset, r.y() + inset, 0);
        g.pose().scale(scale, scale, 1f);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
        if (!buyable) {
            // A wash rather than alpha on the item: an unreadable icon is worse than a dimmed one.
            g.fill(r.x() + 1, r.y() + 1, r.right() - 1, r.bottom() - 1, 0x99D0D1C9);
        }
    }

    private void drawCount(GuiGraphics g, MenuLayout.Rect r, int count) {
        if (count <= 1) return;
        String text = String.valueOf(count);
        g.drawString(font, text, r.right() - 1 - font.width(text), r.bottom() - 9, 0xFFFFFFFF, true);
    }

    private void drawPaid(GuiGraphics g, MenuLayout.Rect r, String itemId) {
        if (isComputing()) return;
        long paid = paidFor(itemId);
        if (paid <= 0) return;
        // A tag inside the slot's top-left corner: the price belongs to the item, and a badge above the slot would sit
        // on the grid's label.
        String text = String.valueOf(paid);
        int width = Math.min(r.width(), font.width(text) + 4);
        g.fill(r.x() + 1, r.y() + 1, r.x() + 1 + width, r.y() + 8, ACCENT);
        g.drawString(font, text, r.x() + 2, r.y() + 1, ACCENT_TEXT, false);
    }

    private void drawNotReady(GuiGraphics g) {
        MenuLayout.Rect content = layout.frame().content();
        String text = ShopMenuText.result(snapshot.readiness() == ShopPayload.NOT_CONFIGURED
                ? Messages.SHOP_MENU_NOT_CONFIGURED : Messages.SHOP_MENU_NOT_READY)
                .orElse(ShopMenuText.RULE_UNKNOWN);
        int y = content.y() + content.height() / 2 - 6;
        for (var wrapped : font.split(Component.literal(text), content.width() - 8)) {
            g.drawString(font, wrapped, content.x() + 4, y, SECONDARY, false);
            y += font.lineHeight + 2;
        }
    }

    private void drawStrip(GuiGraphics g) {
        MenuLayout.Rect strip = layout.strip();
        g.fill(strip.x(), strip.y(), strip.right(), strip.bottom(), INSET);
        border(g, strip, BORDER);

        MenuLayout.Rect sell = sellButton();
        MenuLayout.Rect clear = clearButton();
        boolean ready = snapshot.readiness() == ShopPayload.READY;
        boolean hasStaged = ready && !staged.isEmpty();
        drawButton(g, clear, ShopMenuText.CLEAR, false, hasStaged);
        drawButton(g, sell, ShopMenuText.SELL, true, hasStaged);

        String total = isComputing() ? ShopMenuText.COMPUTING : String.format(ShopMenuText.TOTAL, previewTotal);
        int totalRight = clear.x() - 10;
        g.drawString(font, ShopMenuText.TOTAL_LABEL, totalRight - font.width(ShopMenuText.TOTAL_LABEL),
                strip.y() + 7, SECONDARY, false);
        float scale = 1.25f;
        g.pose().pushPose();
        g.pose().translate(totalRight - font.width(total) * scale, strip.y() + 18, 0);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, total, 0, 0, isComputing() ? SECONDARY : INK, false);
        g.pose().popPose();

        int textRight = totalRight - Math.max(70, (int) (font.width(total) * scale) + 8);
        int lineY = strip.y() + 6;
        String headline = feedback.isEmpty() ? String.format(ShopMenuText.SUMMARY, staged.size()) : feedback;
        int tone = feedback.isEmpty() ? INK : feedbackTone;
        for (var wrapped : font.split(Component.literal(headline), Math.max(40, textRight - strip.x() - 6))) {
            g.drawString(font, wrapped, strip.x() + 6, lineY, tone, false);
            lineY += font.lineHeight + 1;
            if (lineY > strip.y() + strip.height() - 11) break;
        }
        String note = penaltyNote();
        if (!note.isEmpty() && lineY <= strip.y() + strip.height() - 11) {
            g.drawString(font, note, strip.x() + 6, lineY, DANGER, false);
        }
    }

    private String penaltyNote() {
        if (staged.isEmpty() || isComputing() || !snapshot.hasPricing()) return "";
        for (ShopPreviewPayload.Quote quote : quotes) {
            if (quote.effectivePercent() >= 100) continue;
            ItemStack stack = stackOf(quote.itemId());
            String name = stack.isEmpty() ? quote.itemId() : stack.getHoverName().getString();
            return String.format(ShopMenuText.PENALTY_NOTE, name, quote.count(), 100 - quote.effectivePercent(),
                    snapshot.threshold());
        }
        return "";
    }

    private void drawButton(GuiGraphics g, MenuLayout.Rect r, String label, boolean primary, boolean active) {
        int surface = !active ? INSET : primary ? ACCENT : HIGHLIGHT;
        int ink = !active ? SECONDARY : primary ? ACCENT_TEXT : INK;
        g.fill(r.x(), r.y(), r.right(), r.bottom(), surface);
        border(g, r, active ? BORDER : ZONE);
        if (active && !primary) g.fill(r.x() + 1, r.y() + 1, r.right() - 1, r.y() + 2, SLOT_LIGHT);
        String text = font.width(label) > r.width() - 8
                ? font.plainSubstrByWidth(label, r.width() - 12) + "..." : label;
        g.drawString(font, text, r.x() + (r.width() - font.width(text)) / 2,
                r.y() + (r.height() - font.lineHeight) / 2 + 1, ink, false);
    }

    private void drawFooter(GuiGraphics g) {
        MenuLayout.Rect footer = layout.frame().footer();
        String hint = layout.frame().panel().width() >= 420 ? ShopMenuText.FOOTER : ShopMenuText.FOOTER_COMPACT;
        g.drawString(font, hint, footer.x(), footer.y(), SECONDARY, false);
        String state = snapshot.readiness() == ShopPayload.READY ? ShopMenuText.SYNCED : ShopMenuText.WAITING;
        g.drawString(font, state, footer.right() - font.width(state), footer.y(), SECONDARY, false);
    }

    private void drawTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (snapshot.readiness() != ShopPayload.READY) return;
        int staging = layout.slotAt(layout.stagingGrid(), mouseX, mouseY, ShopLayout.STAGING_ROWS);
        if (staging >= 0) {
            ItemStack stack = stagedStack(staging);
            if (!stack.isEmpty()) g.renderComponentTooltip(font, tooltipFor(stack, true), mouseX, mouseY);
            return;
        }
        int bag = layout.slotAt(layout.bagGrid(), mouseX, mouseY, ShopLayout.BAG_ROWS);
        if (bag < 0) return;
        ItemStack stack = bagStack(bag);
        if (!stack.isEmpty()) g.renderComponentTooltip(font, tooltipFor(stack, false), mouseX, mouseY);
    }

    private List<Component> tooltipFor(ItemStack stack, boolean inStaging) {
        String id = idOf(stack);
        ShopPayload.Entry entry = prices.get(id);
        List<Component> lines = new ArrayList<>();
        lines.add(stack.getHoverName());
        if (entry == null && defaultPrice <= 0) {
            lines.add(Component.literal(ShopMenuText.TOOLTIP_NOT_BUY));
            return lines;
        }
        long unit = entry == null ? defaultPrice : entry.effectivePrice();
        lines.add(Component.literal(String.format(ShopMenuText.TOOLTIP_BUY, unit)));
        int stagedCount = staged.getOrDefault(id, 0);
        if (inStaging && stagedCount > 0) {
            if (!isComputing()) {
                long paid = paidFor(id);
                lines.add(Component.literal(paid > 0
                        ? String.format(ShopMenuText.TOOLTIP_STAGED, stagedCount, paid)
                        : ShopMenuText.TOOLTIP_WORTHLESS));
            }
            lines.add(Component.literal(ShopMenuText.TOOLTIP_BACK));
        } else if (!inStaging) {
            lines.add(Component.literal(hasShiftDown() ? ShopMenuText.TOOLTIP_SHIFT : ShopMenuText.TOOLTIP_CLICK));
        }
        return lines;
    }

    private long paidFor(String itemId) {
        for (ShopPreviewPayload.Quote quote : quotes) {
            if (quote.itemId().equals(itemId)) return quote.paid();
        }
        return 0L;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Input
    // ---------------------------------------------------------------------------------------------------------

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (closeRect().contains(mouseX, mouseY)) {
            onClose();
            return true;
        }
        if (clearButton().contains(mouseX, mouseY)) {
            if (!staged.isEmpty()) {
                staged.clear();
                feedback = "";
                requestPreview();
            }
            return true;
        }
        if (sellButton().contains(mouseX, mouseY)) {
            sellStaged();
            return true;
        }
        if (snapshot.readiness() == ShopPayload.READY) {
            int bag = layout.slotAt(layout.bagGrid(), mouseX, mouseY, ShopLayout.BAG_ROWS);
            if (bag >= 0) {
                stage(bag);
                return true;
            }
            int staging = layout.slotAt(layout.stagingGrid(), mouseX, mouseY, ShopLayout.STAGING_ROWS);
            if (staging >= 0) {
                unstage(staging);
                return true;
            }
        }
        // A click inside the panel never reaches the world behind it.
        return layout.frame().panel().contains(mouseX, mouseY);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        // There is nothing to scroll: the box and the bag are always whole. Swallowing the wheel also keeps the hotbar
        // from changing behind an open screen.
        return layout != null && layout.frame().panel().contains(mouseX, mouseY);
    }

    @Override public boolean keyPressed(int key, int scancode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scancode, modifiers);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Geometry and inventory helpers
    // ---------------------------------------------------------------------------------------------------------

    private MenuLayout.Rect closeRect() {
        MenuLayout.Rect panel = layout.frame().panel();
        return new MenuLayout.Rect(panel.right() - 26, panel.y() + 10, 18, 18);
    }

    private MenuLayout.Rect sellButton() {
        MenuLayout.Rect strip = layout.strip();
        return new MenuLayout.Rect(strip.right() - 6 - SELL_WIDTH, strip.y() + (strip.height() - BUTTON_HEIGHT) / 2,
                SELL_WIDTH, BUTTON_HEIGHT);
    }

    private MenuLayout.Rect clearButton() {
        MenuLayout.Rect strip = layout.strip();
        int sellX = strip.right() - 6 - SELL_WIDTH;
        return new MenuLayout.Rect(sellX - 4 - CLEAR_WIDTH, strip.y() + (strip.height() - BUTTON_HEIGHT) / 2,
                CLEAR_WIDTH, BUTTON_HEIGHT);
    }

    private ItemStack bagStack(int index) {
        if (minecraft == null || minecraft.player == null) return ItemStack.EMPTY;
        var items = minecraft.player.getInventory().items;
        return index >= 0 && index < items.size() ? items.get(index) : ItemStack.EMPTY;
    }

    private ItemStack stagedStack(int index) {
        int cursor = 0;
        for (Map.Entry<String, Integer> entry : staged.entrySet()) {
            if (cursor++ != index) continue;
            ItemStack stack = stackOf(entry.getKey());
            if (stack.isEmpty()) return ItemStack.EMPTY;
            stack.setCount(Math.min(entry.getValue(), 99));
            return stack;
        }
        return ItemStack.EMPTY;
    }

    /** The real staged amount, which may be more than one stack's worth. */
    private int stagedCount(int index) {
        int cursor = 0;
        for (Map.Entry<String, Integer> entry : staged.entrySet()) {
            if (cursor++ == index) return entry.getValue();
        }
        return 0;
    }

    private static String idOf(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private ItemStack stackOf(String itemId) {
        ResourceLocation key = ResourceLocation.tryParse(itemId);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) return ItemStack.EMPTY;
        return new ItemStack(BuiltInRegistries.ITEM.get(key));
    }

    private int carried(String itemId) {
        int total = 0;
        for (int index = 0; index < BAG_SLOTS; index++) {
            ItemStack stack = bagStack(index);
            if (!stack.isEmpty() && itemId.equals(idOf(stack))) total += stack.getCount();
        }
        return total;
    }

    private static void border(GuiGraphics g, MenuLayout.Rect r, int colour) {
        g.fill(r.x(), r.y(), r.right(), r.y() + 1, colour);
        g.fill(r.x(), r.bottom() - 1, r.right(), r.bottom(), colour);
        g.fill(r.x(), r.y(), r.x() + 1, r.bottom(), colour);
        g.fill(r.right() - 1, r.y(), r.right(), r.bottom(), colour);
    }
}
