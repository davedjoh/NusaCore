package com.dave.nusacore.client;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.message.ShopMenuText;
import com.dave.nusacore.core.shop.BulkPricing;
import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.core.ui.MenuLayout.Rect;
import com.dave.nusacore.core.ui.ShopLayout;
import com.dave.nusacore.network.ShopActionResultPayload;
import com.dave.nusacore.network.ShopPayload;
import com.dave.nusacore.network.ShopPreviewPayload;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.dave.nusacore.client.BookPalette.*;

/** The keeper's counter. Staging is a view of the bag, not an inventory mutation. */
final class ShopScreen extends Screen {
    private static final int STAGING_SLOTS = ShopLayout.COLUMNS * ShopLayout.STAGING_ROWS;
    private static final int BAG_SLOTS = ShopLayout.COLUMNS * ShopLayout.BAG_ROWS;
    private static final Locale NUMBERS = Locale.forLanguageTag("id-ID");

    private record Stock(String id, ItemStack stack, int count) { }

    private final long menuId;
    private ShopPayload snapshot;
    private ShopLayout layout;
    private Map<String, ShopPayload.Entry> prices;
    private final Map<String, Integer> staged = new LinkedHashMap<>();
    private final List<SlotButton> trayButtons = new ArrayList<>(STAGING_SLOTS);
    private final List<SlotButton> bagButtons = new ArrayList<>(BAG_SLOTS);
    private CounterButton sellButton;
    private CounterButton clearButton;
    private String inspectedId;
    private SlotButton activeInspection;

    private List<ShopLine> requested = List.of();
    private ShopPreviewPayload quote;
    private long previewCounter;
    private long previewRequest;
    private int previewTicks;
    private boolean quoteUnavailable;

    private long saleRequest;
    private long waitForRevision;
    private int saleTicks;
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
        trayButtons.clear();
        bagButtons.clear();
        if (layout.close().width() > 0) {
            CounterButton close = addRenderableWidget(new CounterButton(layout.close(), ShopMenuText.CLOSE, "×",
                    false, true, this::onClose));
            close.setTooltip(Tooltip.create(Component.literal(ShopMenuText.CLOSE)));
        }
        if (!layout.fits()) return;
        for (int i = 0; i < STAGING_SLOTS; i++) {
            trayButtons.add(addRenderableWidget(new SlotButton(layout.slotRect(layout.stagingGrid(), i), true)));
        }
        for (int i = 0; i < BAG_SLOTS; i++) {
            bagButtons.add(addRenderableWidget(new SlotButton(layout.slotRect(layout.bagGrid(), i), false)));
        }
        sellButton = addRenderableWidget(new CounterButton(layout.sell(), ShopMenuText.SELL, ShopMenuText.SELL,
                true, false, this::sellStaged));
        clearButton = addRenderableWidget(new CounterButton(layout.clear(), ShopMenuText.CLEAR, ShopMenuText.CLEAR,
                false, false, this::clear));
        syncControls();
    }

    void update(ShopPayload value) {
        if (value.revision() <= snapshot.revision()) return;
        var before = snapshot;
        var formerPrices = prices;
        snapshot = value;
        prices = index(value);
        if (saleRequest != 0 || waitForRevision >= value.revision()) {
            syncControls();
            return;
        }
        waitForRevision = 0;
        prune();
        if (!sameQuoteAs(before, formerPrices)) requestPreview();
        syncControls();
    }

    private boolean sameQuoteAs(ShopPayload before, Map<String, ShopPayload.Entry> formerPrices) {
        if (!ready() || (quote == null && previewRequest == 0) || !requested.equals(stagedLines())
                || before.threshold() != snapshot.threshold() || before.dropPercent() != snapshot.dropPercent()) {
            return false;
        }
        // An unchanged named price stays usable across balance-only refreshes. A default-priced item has no penalty
        // in the snapshot, so it always needs a new quote.
        return requested.stream().allMatch(line -> prices.containsKey(line.itemId())
                && prices.get(line.itemId()).equals(formerPrices.get(line.itemId())));
    }

    void acceptPreview(ShopPreviewPayload payload) {
        if (previewRequest == 0 || payload.requestId() != previewRequest || busy()) return;
        previewRequest = 0;
        quoteUnavailable = !payload.fresh() || !matchesRequest(payload);
        quote = quoteUnavailable ? null : payload;
        syncControls();
    }

    private boolean matchesRequest(ShopPreviewPayload payload) {
        if (requested.size() != payload.quotes().size()) return false;
        for (int i = 0; i < requested.size(); i++) {
            var line = requested.get(i);
            var quoted = payload.quotes().get(i);
            if (!line.itemId().equals(quoted.itemId()) || line.count() != quoted.count()) return false;
        }
        return true;
    }

    void acceptResult(ShopActionResultPayload result) {
        if (result.requestId() != saleRequest) return;
        saleRequest = 0;
        // The result can arrive before the server's inventory and balance updates.
        waitForRevision = snapshot.revision();
        feedback = ShopMenuText.result(result.messageKey(), result.arguments().toArray())
                .orElse(ShopMenuText.RESULT_UNKNOWN);
        feedbackTone = result.success() ? INK : DANGER;
        if (result.success() || !result.definite() || Messages.SHOP_SOLD_BATCH_PARTIAL.equals(result.messageKey())) {
            // A partial result has no per-type breakdown. Don't stage fresh stock under an already sold type.
            staged.clear();
            inspectedId = null;
        }
        quote = null;
        previewRequest = 0;
        syncControls();
    }

    @Override public void tick() {
        if (saleRequest != 0) saleTicks++;
        if (previewRequest != 0 && ++previewTicks >= 60) {
            previewRequest = 0;
            quoteUnavailable = true;
        }
        syncControls();
    }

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
        return Component.literal(ShopMenuText.TITLE + ". " + totalText() + ". " + statusText());
    }

    private static Map<String, ShopPayload.Entry> index(ShopPayload value) {
        Map<String, ShopPayload.Entry> entries = new HashMap<>();
        for (var entry : value.entries()) entries.put(entry.itemId(), entry);
        return Map.copyOf(entries);
    }

    private boolean ready() {
        return snapshot.readiness() == ShopPayload.READY;
    }

    private boolean busy() {
        return saleRequest != 0 || waitForRevision != 0;
    }

    private boolean buys(String id) {
        return prices.containsKey(id) || snapshot.defaultPrice() > 0;
    }

    private boolean canSell() {
        return ready() && !busy() && quote != null && quote.total() > 0;
    }

    private void prune() {
        staged.entrySet().removeIf(entry -> {
            int count = carried(entry.getKey());
            if (count == 0 || !buys(entry.getKey())) return true;
            entry.setValue(Math.min(entry.getValue(), count));
            return false;
        });
    }

    private List<ShopLine> stagedLines() {
        return staged.entrySet().stream().map(entry -> new ShopLine(entry.getKey(), entry.getValue())).toList();
    }

    private void requestPreview() {
        quote = null;
        quoteUnavailable = false;
        previewRequest = 0;
        requested = stagedLines();
        if (!ready() || busy() || requested.isEmpty()) return;
        previewTicks = 0;
        previewRequest = ++previewCounter;
        if (!ShopClient.preview(menuId, snapshot.revision(), previewRequest, requested)) {
            previewRequest = 0;
            quoteUnavailable = true;
        }
    }

    private void move(Stock stock, boolean fromTray) {
        if (!ready() || busy() || stock == null) return;
        String id = stock.id();
        if (!fromTray && !buys(id)) {
            inspectedId = id;
            feedback = ShopMenuText.result(Messages.SHOP_ITEM_NOT_BUYABLE, stock.stack().getHoverName().getString())
                    .orElseThrow();
            feedbackTone = DANGER;
            return;
        }
        if (fromTray) {
            staged.remove(id);
        } else {
            int current = staged.getOrDefault(id, 0);
            if (current == 0 && staged.size() >= STAGING_SLOTS) {
                feedback = String.format(ShopMenuText.FULL, STAGING_SLOTS);
                feedbackTone = DANGER;
                return;
            }
            int carrying = carried(id);
            int next = Math.min(BulkPricing.MAX_UNITS,
                    Math.min(carrying, hasShiftDown() ? carrying : current + stock.count()));
            if (next <= current) return;
            staged.put(id, next);
        }
        inspectedId = id;
        feedback = "";
        requestPreview();
        syncControls();
        if (getFocused() instanceof SlotButton focus && !focus.active) {
            var destination = fromTray ? bagButtons : trayButtons;
            destination.stream().filter(button -> button.stock != null && button.stock.id().equals(id))
                    .findFirst().ifPresent(this::setFocused);
        }
    }

    private void clear() {
        if (!ready() || busy() || staged.isEmpty()) return;
        staged.clear();
        inspectedId = null;
        feedback = ShopMenuText.CLEARED;
        feedbackTone = INK;
        requestPreview();
        syncControls();
    }

    private void sellStaged() {
        if (!canSell()) return;
        if (requested.stream().anyMatch(line -> carried(line.itemId()) < line.count())) {
            prune();
            requestPreview();
            syncControls();
            return;
        }
        saleRequest = ShopClient.sell(menuId, snapshot.revision(), requested);
        saleTicks = 0;
        if (saleRequest == 0) {
            feedback = ShopMenuText.SELL_WAIT;
            feedbackTone = DANGER;
        } else {
            feedback = "";
        }
        syncControls();
    }

    private void syncControls() {
        if (layout == null || !layout.fits()) return;
        boolean interactive = ready() && !busy();
        sellButton.active = canSell();
        clearButton.active = interactive && !staged.isEmpty();

        int slot = 0;
        for (var entry : staged.entrySet()) {
            var button = trayButtons.get(slot++);
            var existing = button.stock;
            ItemStack stack = existing != null && existing.id().equals(entry.getKey())
                    ? existing.stack() : stackOf(entry.getKey());
            button.display(stack.isEmpty() ? null : new Stock(entry.getKey(), stack, entry.getValue()), interactive);
        }
        for (; slot < trayButtons.size(); slot++) trayButtons.get(slot).display(null, false);

        // Show the unreserved tail of each stack, in the same slot order used by the server when it takes a sale.
        Map<String, Integer> reserved = new HashMap<>(staged);
        for (int i = 0; i < bagButtons.size(); i++) {
            ItemStack stack = bagStack(i);
            Stock stock = null;
            if (!stack.isEmpty()) {
                String id = idOf(stack);
                int waiting = reserved.getOrDefault(id, 0);
                int moved = Math.min(waiting, stack.getCount());
                if (moved > 0) reserved.put(id, waiting - moved);
                int remaining = stack.getCount() - moved;
                if (remaining > 0) stock = new Stock(id, stack, remaining);
            }
            bagButtons.get(i).display(stock, interactive);
        }
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        // Screen.render calls this after the counter is drawn. Its vanilla blur would blur the receipt too.
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        g.fill(0, 0, width, height, 0x90000000);
        fill(g, layout.panel(), PANEL);
        fill(g, layout.header(), COVER);
        border(g, layout.panel(), COVER);
        drawHeader(g);
        if (layout.fits()) {
            drawGrid(g, layout.staging(), ShopMenuText.STAGING, String.format(ShopMenuText.STAGING_COUNT, staged.size()));
            drawGrid(g, layout.bag(), ShopMenuText.BAG, ready() ? ShopMenuText.REFUSED_LEGEND : "");
            drawLines(g, layout.hint(), ShopMenuText.BAG_HINT, SECONDARY);
            activeInspection = ready() ? inspected(mouseX, mouseY) : null;
            drawReceipt(g, activeInspection);
        }
        String status = statusText();
        fill(g, layout.strip(), INSET);
        Rect strip = layout.strip();
        g.fill(strip.x(), strip.y(), strip.right(), strip.y() + 1, BORDER);
        Rect message = new Rect(strip.x() + 5, strip.y() + 3, Math.max(0, strip.width() - 10),
                Math.max(0, strip.height() - 5));
        boolean clipped = drawLines(g, message, status, feedback.isEmpty() ? INK : feedbackTone);
        super.render(g, mouseX, mouseY, delta);
        if (clipped && strip.contains(mouseX, mouseY)) {
            g.renderTooltip(font, font.split(Component.literal(status), Math.max(1, Math.min(250, width - 24))),
                    mouseX, mouseY);
        }
    }

    private void drawHeader(GuiGraphics g) {
        Rect r = layout.header();
        if (r.height() < font.lineHeight + 4) return;
        int right = layout.close().width() == 0 ? r.right() - 6 : layout.close().x() - 6;
        drawScaled(g, ShopMenuText.TITLE, r.x() + 9, r.y() + (r.height() - 13) / 2,
                Math.max(0, right - r.x() - 9), 1.35f, COVER_TEXT);
        if (!ready()) return;
        String label = String.format(ShopMenuText.BALANCE, number(snapshot.balance()));
        int max = right - r.x() - 83;
        if (max <= 14) return;
        label = ellipsis(label, max - 10);
        int w = font.width(label) + 10;
        Rect badge = new Rect(right - w, r.y() + (r.height() - 16) / 2, w, 16);
        fill(g, badge, INSET);
        g.drawString(font, label, badge.x() + 5, badge.y() + 4, INK, false);
    }

    private void drawGrid(GuiGraphics g, Rect r, String label, String trailing) {
        fill(g, r, ZONE);
        border(g, r, BORDER);
        g.drawString(font, label, r.x() + 4, r.y() + 4, INK, false);
        int trailingRoom = r.width() - font.width(label) - 12;
        if (font.width(trailing) <= trailingRoom) {
            g.drawString(font, trailing, r.right() - 4 - font.width(trailing), r.y() + 4, SECONDARY, false);
        }
    }

    private void drawReceipt(GuiGraphics g, SlotButton inspected) {
        Rect r = layout.receipt();
        Rect details = layout.details();
        Rect total = layout.total();
        fill(g, r, HIGHLIGHT);
        border(g, r, BORDER);
        g.drawString(font, ShopMenuText.QUOTE, details.x(), r.y() + 7, INK, false);
        rule(g, details.x(), r.y() + 18, details.right());
        rule(g, total.x(), total.y() - 3, total.right());

        if (!ready() || inspected == null) {
            drawLines(g, details, ready() ? ShopMenuText.EMPTY_STAGING : readinessText(), SECONDARY);
        } else {
            Stock stock = inspected.stock;
            int icon = Math.min(19, details.height());
            drawItem(g, stock.stack(), new Rect(details.x(), details.y(), icon, icon));
            int x = details.x() + icon + 4;
            String title = String.format(ShopMenuText.ITEM_AMOUNT, stock.stack().getHoverName().getString(),
                    number(stock.count()));
            g.drawString(font, ellipsis(title, details.right() - x), x, details.y(), INK, false);
            String subtitle = itemValue(stock, inspected.inTray);
            g.drawString(font, ellipsis(subtitle, details.right() - x), x, details.y() + 11, SECONDARY, false);
        }
        if (quote != null) {
            String note = quote.quotes().stream().anyMatch(line -> line.paid() == 0) ? ShopMenuText.ZERO_VALUE
                    : quote.quotes().stream().anyMatch(line -> line.effectivePercent() < 100)
                    ? ShopMenuText.BULK_NOTE : "";
            if (!note.isEmpty()) drawLines(g, new Rect(details.x(), details.y() + 25, details.width(),
                    Math.max(0, details.height() - 25)), note, DANGER);
        }
        g.drawString(font, ShopMenuText.TOTAL_LABEL, total.x(), total.y(), SECONDARY, false);
        drawScaled(g, totalText(), total.x(), total.y() + 12, total.width(), quote == null ? 1f : 1.55f,
                quote == null ? SECONDARY : INK);
    }

    private SlotButton inspected(int x, int y) {
        int tray = layout.slotAt(layout.stagingGrid(), x, y, ShopLayout.STAGING_ROWS);
        if (tray >= 0 && trayButtons.get(tray).stock != null) return trayButtons.get(tray);
        int bag = layout.slotAt(layout.bagGrid(), x, y, ShopLayout.BAG_ROWS);
        if (bag >= 0 && bagButtons.get(bag).stock != null) return bagButtons.get(bag);
        if (getFocused() instanceof SlotButton focused && focused.stock != null && focused.isFocused()) return focused;
        for (var button : trayButtons) {
            if (button.stock != null && button.stock.id().equals(inspectedId)) return button;
        }
        return trayButtons.getFirst().stock == null ? null : trayButtons.getFirst();
    }

    private String itemValue(Stock stock, boolean inTray) {
        if (!buys(stock.id())) return ShopMenuText.ITEM_REFUSED;
        if (inTray) {
            if (quote == null) return quoteUnavailable ? ShopMenuText.NO_QUOTE : ShopMenuText.COMPUTING;
            for (var line : quote.quotes()) {
                if (stock.id().equals(line.itemId())) return String.format(ShopMenuText.ITEM_STAGED, number(line.paid()));
            }
            return ShopMenuText.NO_QUOTE;
        }
        var known = prices.get(stock.id());
        long unit = known == null ? snapshot.defaultPrice() : known.effectivePrice();
        return String.format(ShopMenuText.ITEM_UNIT, number(unit));
    }

    private String totalText() {
        if (!ready() || quoteUnavailable) return ShopMenuText.NO_QUOTE;
        if (staged.isEmpty()) return String.format(ShopMenuText.TOTAL, "0");
        return quote == null ? ShopMenuText.COMPUTING : String.format(ShopMenuText.TOTAL, number(quote.total()));
    }

    private String readinessText() {
        String key = switch (snapshot.readiness()) {
            case ShopPayload.NOT_CONFIGURED -> Messages.SHOP_MENU_NOT_CONFIGURED;
            case ShopPayload.UNAVAILABLE -> Messages.SHOP_STORAGE_UNAVAILABLE;
            default -> Messages.SHOP_STORAGE_LOADING;
        };
        return ShopMenuText.result(key).orElseThrow();
    }

    private String statusText() {
        if (layout != null && !layout.fits()) return ShopMenuText.WINDOW_TOO_SMALL;
        if (saleRequest != 0) return saleTicks >= 200 ? ShopMenuText.SELL_WAIT : ShopMenuText.SELLING;
        if (!feedback.isEmpty()) return feedback;
        if (!ready()) return readinessText();
        if (waitForRevision != 0) return ShopMenuText.SYNCING;
        if (quoteUnavailable) return ShopMenuText.QUOTE_UNAVAILABLE;
        return staged.isEmpty() ? ShopMenuText.EMPTY_STAGING : ShopMenuText.STAGED;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(x, y, button) || (layout != null && layout.panel().contains(x, y));
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return layout != null && layout.panel().contains(x, y);
    }

    private ItemStack bagStack(int index) {
        if (minecraft == null || minecraft.player == null) return ItemStack.EMPTY;
        var items = minecraft.player.getInventory().items;
        return index < items.size() ? items.get(index) : ItemStack.EMPTY;
    }

    private int carried(String id) {
        int count = 0;
        for (int i = 0; i < BAG_SLOTS; i++) {
            ItemStack stack = bagStack(i);
            if (!stack.isEmpty() && id.equals(idOf(stack))) count += stack.getCount();
        }
        return count;
    }

    private static String idOf(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static ItemStack stackOf(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key)
                ? new ItemStack(BuiltInRegistries.ITEM.get(key)) : ItemStack.EMPTY;
    }

    private final class SlotButton extends AbstractButton {
        private final Rect rect;
        private final boolean inTray;
        private Stock stock;

        SlotButton(Rect rect, boolean inTray) {
            super(rect.x(), rect.y(), rect.width(), rect.height(), Component.empty());
            this.rect = rect;
            this.inTray = inTray;
        }

        void display(Stock next, boolean interactive) {
            if (next != null && (stock == null || next.count() != stock.count() || next.stack() != stock.stack())) {
                String name = String.format(ShopMenuText.ITEM_AMOUNT, next.stack().getHoverName().getString(), next.count());
                String action = inTray ? ShopMenuText.ITEM_RETURN : buys(next.id()) ? ShopMenuText.ITEM_STAGE
                        : ShopMenuText.ITEM_REFUSED;
                setMessage(Component.literal(name + ". " + action));
            }
            stock = next;
            active = interactive && next != null;
        }

        @Override public void onPress() {
            if (active) move(stock, inTray);
        }

        @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            int dark = inTray ? BORDER : SLOT_DARK;
            int light = inTray ? HIGHLIGHT : SLOT_LIGHT;
            fill(g, rect, inTray ? SPINE : SLOT);
            g.fill(rect.x(), rect.y(), rect.right(), rect.y() + 1, dark);
            g.fill(rect.x(), rect.y(), rect.x() + 1, rect.bottom(), dark);
            g.fill(rect.x(), rect.bottom() - 1, rect.right(), rect.bottom(), light);
            g.fill(rect.right() - 1, rect.y(), rect.right(), rect.bottom(), light);
            if (stock == null) return;
            drawItem(g, stock.stack(), rect);
            g.pose().pushPose();
            g.pose().translate(0, 0, 210);
            if (ready() && !buys(stock.id())) {
                fill(g, new Rect(rect.x() + 1, rect.y() + 1, rect.width() - 2, rect.height() - 2), 0x8878736A);
                fill(g, new Rect(rect.x() + 1, rect.y() + 1, 8, 8), DANGER);
                g.drawString(font, "×", rect.x() + 2, rect.y() + 1, ACCENT_TEXT, false);
            }
            if (stock.count() > 1) {
                String count = Integer.toString(stock.count());
                if (font.width(count) > rect.width() - 4) count = "…";
                Rect badge = new Rect(rect.right() - font.width(count) - 3, rect.bottom() - 9,
                        font.width(count) + 2, 8);
                fill(g, badge, SLOT_DARK);
                g.drawString(font, count, badge.x() + 1, badge.y(), 0xFFFFFFFF, false);
            }
            if (active && (isHoveredOrFocused() || this == activeInspection)) {
                border(g, rect, isFocused() ? SLOT_LIGHT : ACCENT);
            }
            if (active && isFocused()) border(g, new Rect(rect.x() + 1, rect.y() + 1, rect.width() - 2,
                    rect.height() - 2), INK);
            g.pose().popPose();
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private final class CounterButton extends AbstractButton {
        private final Rect rect;
        private final String label;
        private final boolean primary;
        private final boolean inHeader;
        private final Runnable action;

        CounterButton(Rect rect, String narration, String label, boolean primary, boolean inHeader, Runnable action) {
            super(rect.x(), rect.y(), rect.width(), rect.height(), Component.literal(narration));
            this.rect = rect;
            this.label = label;
            this.primary = primary;
            this.inHeader = inHeader;
            this.action = action;
        }

        @Override public void onPress() {
            if (active) action.run();
        }

        @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            int surface = !active ? INSET : primary ? (isHovered() ? 0xFF374A27 : ACCENT)
                    : isHoveredOrFocused() || inHeader ? PANEL : INSET;
            int ink = active && primary ? ACCENT_TEXT : active ? INK : SECONDARY;
            fill(g, rect, surface);
            border(g, rect, isFocused() && primary && active ? ACCENT_TEXT : active ? INK : BORDER);
            if (active && isFocused()) {
                border(g, new Rect(rect.x() + 2, rect.y() + 2, rect.width() - 4, rect.height() - 4), ink);
            }
            String text = ellipsis(label, rect.width() - 8);
            g.drawString(font, text, rect.x() + (rect.width() - font.width(text)) / 2,
                    rect.y() + (rect.height() - font.lineHeight) / 2 + 1, ink, false);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private static void drawItem(GuiGraphics g, ItemStack stack, Rect r) {
        int size = Math.max(1, Math.min(20, Math.min(r.width(), r.height()) - 2));
        g.pose().pushPose();
        g.pose().translate(r.x() + (r.width() - size) / 2, r.y() + (r.height() - size) / 2, 0);
        g.pose().scale(size / 16f, size / 16f, 1f);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private static String number(long value) {
        return String.format(NUMBERS, "%,d", value);
    }

    private String ellipsis(String text, int room) {
        if (room <= 0) return "";
        if (font.width(text) <= room) return text;
        return room < font.width("…") ? "" : font.plainSubstrByWidth(text, room - font.width("…")) + "…";
    }

    private void drawScaled(GuiGraphics g, String text, int x, int y, int width, float preferred, int ink) {
        if (width <= 0 || text.isEmpty()) return;
        float scale = Math.min(preferred, width / (float) font.width(text));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, text, 0, 0, ink, false);
        g.pose().popPose();
    }

    private boolean drawLines(GuiGraphics g, Rect r, String text, int ink) {
        if (text.isEmpty()) return false;
        if (r.width() <= 0 || r.height() < font.lineHeight) return true;
        int y = r.y();
        for (var line : font.split(Component.literal(text), r.width())) {
            if (y + font.lineHeight > r.bottom()) return true;
            g.drawString(font, line, r.x(), y, ink, false);
            y += font.lineHeight + 1;
        }
        return false;
    }

    private static void fill(GuiGraphics g, Rect r, int color) {
        g.fill(r.x(), r.y(), r.right(), r.bottom(), color);
    }

    private static void rule(GuiGraphics g, int x, int y, int right) {
        for (int left = x; left < right; left += 7) g.fill(left, y, Math.min(left + 4, right), y + 1, BORDER);
    }

    private static void border(GuiGraphics g, Rect r, int color) {
        if (r.width() < 1 || r.height() < 1) return;
        g.fill(r.x(), r.y(), r.right(), r.y() + 1, color);
        g.fill(r.x(), r.bottom() - 1, r.right(), r.bottom(), color);
        g.fill(r.x(), r.y(), r.x() + 1, r.bottom(), color);
        g.fill(r.right() - 1, r.y(), r.right(), r.bottom(), color);
    }
}
