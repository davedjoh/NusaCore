package com.dave.nusacore.client;

import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.core.ui.MenuLayout.Rect;
import com.dave.nusacore.core.ui.ShopAdminLayout;
import com.dave.nusacore.network.ShopAdminPayload;
import com.dave.nusacore.network.ShopAdminPayload.Entry;
import com.dave.nusacore.network.ShopAdminPayload.Result;
import com.dave.nusacore.network.ShopAdminPayload.State;
import com.dave.nusacore.network.ShopAdminRequest;
import com.dave.nusacore.network.ShopAdminRequest.Operation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.dave.nusacore.client.BookPalette.*;
import static com.dave.nusacore.core.message.ShopAdminText.*;
import static com.dave.nusacore.core.ui.ShopAdminLayout.CONTROL;

final class ShopAdminScreen extends Screen {
    private enum View { CATALOG, EDIT, PICK, ADD, REMOVE, SOURCE }
    private enum Focus { SEARCH, PRICE, PICK, CANCEL, SOURCE }
    private enum Tone { NORMAL, PRIMARY, DANGER }

    private record Product(Entry entry, String name, ItemStack icon) {
        String id() { return entry.itemId(); }
        long price() { return entry.price(); }

        static Product from(Entry entry) {
            var key = ResourceLocation.parse(entry.itemId());
            if (!BuiltInRegistries.ITEM.containsKey(key)) return new Product(entry, entry.itemId(), ItemStack.EMPTY);
            var icon = new ItemStack(BuiltInRegistries.ITEM.get(key));
            return new Product(entry, icon.getHoverName().getString(), icon);
        }
    }

    private record Pending(long id, Operation operation, Product product, long price) { }

    private record HeldSource(Product product, ItemStack icon, boolean empty) { }

    private final List<LedgerRow> rows = new ArrayList<>();
    private final NumberFormat prices = NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID"));
    private ShopAdminPayload snapshot;
    private List<Product> products;
    private ShopAdminLayout layout;
    private ClientPacketListener connection;
    private View view = View.CATALOG;
    private String selected;
    private String query = "";
    private String draft = "";
    private String notice = SAVE_HINT;
    private boolean warning;
    private int page;
    private int pages;
    private int pickPage;
    private int pickPages;
    private int matches;
    private int pendingTicks;
    private long nextRequest;
    private Pending pending;
    private CatalogField search;
    private CatalogField input;
    private ActionButton add;
    private ActionButton previous;
    private ActionButton next;
    private ActionButton save;
    private ActionButton cancel;
    private ActionButton back;
    private LedgerRow firstChoice;
    private boolean handlingClick;
    private Runnable afterClick;
    private final List<AbstractWidget> dimmed = new ArrayList<>();
    private Product held;
    private boolean heldOrigin;
    private boolean overlay;
    private SourceRow heldRow;
    private SourceRow listRow;
    private ActionButton sourceCancel;
    private AbstractWidget sourceInitial;

    ShopAdminScreen(ShopAdminPayload snapshot) {
        super(Component.literal(TITLE));
        this.snapshot = snapshot;
        setProducts();
        selectFirst();
    }

    long menuId() { return snapshot.menuId(); }

    boolean sameConnection(ClientPacketListener other) { return connection == other; }

    private void setProducts() { products = snapshot.entries().stream().map(Product::from).toList(); }

    private void selectFirst() {
        selected = activeItems().stream().findFirst().map(Product::id).orElse(null);
        restoreDraft();
    }

    void accept(ShopAdminPayload data) {
        if (data.revision() < snapshot.revision()) return;
        boolean response = data.requestId() != 0;
        if (response && (pending == null || data.requestId() != pending.id())) return;
        boolean changed = snapshot.revision() < data.revision();
        boolean wasReady = ready();
        snapshot = data;
        setProducts();
        if (!ready()) {
            pending = null;
            selected = null;
            view = View.CATALOG;
            draft = "";
        } else if (response) {
            Pending action = pending;
            pending = null;
            if (data.result() == Result.SAVED) {
                applySaved(action);
            } else {
                tell(result(data.result()), data.result() != Result.UNCHANGED);
                if (changed || data.result() == Result.STALE) reconcile();
            }
        } else if (changed) {
            reconcile();
            tell(UPDATED, true);
        } else if (!wasReady) {
            selectFirst();
        }
        if (layout != null) rebuild(normalFocus());
    }

    private void reconcile() {
        var product = current();
        if (product == null || product.price() == 0 || view == View.ADD || view == View.PICK || view == View.SOURCE) {
            view = View.CATALOG;
            selectFirst();
        } else if (view == View.REMOVE) {
            view = View.EDIT;
        }
        restoreDraft();
    }

    private void applySaved(Pending action) {
        String name = action.product().name();
        switch (action.operation()) {
            case ADD -> {
                selected = action.product().id();
                query = "";
                view = View.EDIT;
                List<Product> items = activeItems();
                for (int index = 0; index < items.size(); index++) {
                    if (items.get(index).id().equals(selected) && layout != null) page = index / layout.catalogRows();
                }
                tell(ITEM_ADDED.formatted(name, prices.format(action.price())), false);
            }
            case UPDATE -> tell(PRICE_SAVED.formatted(name, prices.format(action.price())), false);
            case REMOVE -> {
                selected = null;
                view = View.CATALOG;
                tell(ITEM_REMOVED.formatted(name), false);
            }
            case CLOSE -> throw new IllegalStateException("A closed editor cannot save");
        }
        restoreDraft();
    }

    @Override protected void init() {
        connection = minecraft.getConnection();
        layout = ShopAdminLayout.at(width, height);
        rebuild(normalFocus());
    }

    private void rebuild(Focus focus) {
        boolean keepHeld = view == View.SOURCE || (view == View.ADD && heldOrigin);
        if (!keepHeld) {
            held = null;
            heldOrigin = false;
        }
        setFocused(null);
        clearWidgets();
        rows.clear();
        dimmed.clear();
        input = search = null;
        save = cancel = back = add = previous = next = null;
        firstChoice = null;
        heldRow = null;
        listRow = null;
        sourceCancel = null;
        sourceInitial = null;
        if (!layout.fits()) return;

        if (view == View.SOURCE) {
            buildSource();
        } else {
            if (showsCatalog()) buildCatalog();
            if (showsDetail()) buildDetail();
        }
        AbstractWidget target = switch (focus) {
            case SEARCH -> search;
            case PRICE -> input;
            case PICK -> firstChoice;
            case CANCEL -> cancel;
            case SOURCE -> sourceInitial;
        };
        if (target == null || !target.active) {
            if (view == View.SOURCE) target = sourceCancel;
            else if (cancel != null && cancel.active) target = cancel;
            else if (back != null && back.active) target = back;
            else if (search != null && search.active) target = search;
        }
        if (target != null && target.active) setInitialFocus(target);
    }

    private Focus normalFocus() {
        return switch (view) {
            case CATALOG -> Focus.SEARCH;
            case EDIT, ADD -> Focus.PRICE;
            case PICK -> Focus.PICK;
            case REMOVE -> Focus.CANCEL;
            case SOURCE -> Focus.SOURCE;
        };
    }

    private boolean showsCatalog() { return view == View.SOURCE || layout.wide() || view == View.CATALOG; }
    private boolean showsDetail() { return view != View.SOURCE && (layout.wide() || view != View.CATALOG); }
    private boolean ready() { return snapshot.state() == State.READY; }
    private boolean unlocked() { return ready() && pending == null; }

    private List<Product> activeItems() { return products.stream().filter(product -> product.price() > 0).toList(); }
    private List<Product> addableItems() { return products.stream().filter(product -> product.price() == 0).toList(); }

    private Product current() {
        var found = products.stream().filter(product -> product.id().equals(selected)).findFirst().orElse(null);
        if (found != null) return found;
        return held != null && held.id().equals(selected) ? held : null;
    }

    private void buildCatalog() {
        boolean enabled = unlocked() && view != View.REMOVE;
        search = register(new CatalogField(layout.search(), SEARCH, SEARCH, query, "", 96));
        search.active = enabled;
        add = action(layout.add(), ADD, Tone.NORMAL, () -> {
            view = View.SOURCE;
            rebuild(Focus.SOURCE);
        });
        add.active = enabled;
        for (int index = 0; index < layout.catalogRows(); index++) {
            rows.add(register(new LedgerRow(layout.catalogRow(index), false)));
        }
        Rect catalog = layout.catalog();
        previous = action(new Rect(catalog.x(), layout.pagerY(), 70, CONTROL), PREVIOUS, Tone.NORMAL,
                () -> movePage(-1));
        next = action(new Rect(catalog.right() - 68, layout.pagerY(), 68, CONTROL), NEXT, Tone.NORMAL,
                () -> movePage(1));
        applyRows();
        search.setResponder(value -> {
            query = value;
            page = 0;
            applyRows();
        });
    }

    private HeldSource readHeld() {
        if (minecraft == null || minecraft.player == null) return new HeldSource(null, ItemStack.EMPTY, true);
        ItemStack stack = minecraft.player.getMainHandItem();
        if (stack.isEmpty()) return new HeldSource(null, ItemStack.EMPTY, true);
        ItemStack icon = stack.copy();
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key == null) return new HeldSource(null, icon, false);
        String id = key.toString();
        if (!ShopLine.validId(id) || !BuiltInRegistries.ITEM.containsKey(key)) return new HeldSource(null, icon, false);
        long price = products.stream().filter(product -> product.id().equals(id) && product.price() > 0)
                .mapToLong(Product::price).findFirst().orElse(0);
        return new HeldSource(new Product(new Entry(id, price, true), stack.getHoverName().getString(), icon),
                icon, false);
    }

    private void buildSource() {
        HeldSource source = readHeld();
        held = source.product();
        var addables = addableItems();
        boolean listActive = !addables.isEmpty() && unlocked();
        ItemStack listIcon = addables.isEmpty() ? ItemStack.EMPTY : addables.get(0).icon().copy();
        String listDetail = addables.isEmpty() ? LIST_EMPTY : LIST_COUNT.formatted(addables.size());
        overlay = true;
        try {
            buildCatalog();
        } finally {
            overlay = false;
        }
        String heldDetail;
        boolean heldActive;
        Runnable heldAction = null;
        if (source.empty()) {
            heldDetail = HELD_EMPTY;
            heldActive = false;
        } else if (source.product() == null) {
            heldDetail = HELD_UNSUPPORTED;
            heldActive = false;
        } else if (source.product().price() > 0) {
            heldDetail = HELD_PRICED.formatted(prices.format(source.product().price()));
            heldActive = unlocked();
            Product priced = source.product();
            heldAction = () -> editHeld(priced);
        } else {
            heldDetail = HELD_NEW;
            heldActive = unlocked();
            Product fresh = source.product();
            heldAction = () -> addHeld(fresh);
        }
        heldRow = addRenderableWidget(new SourceRow(layout.sourceRow(0), HELD, heldDetail, source.icon(),
                heldActive, heldAction));
        listRow = addRenderableWidget(new SourceRow(layout.sourceRow(1), LIST, listDetail, listIcon, listActive,
                () -> {
                    view = View.PICK;
                    pickPage = 0;
                    tell(ADD_HINT, false);
                    rebuild(Focus.PICK);
                }));
        sourceCancel = action(layout.sourceCancel(), CANCEL, Tone.NORMAL, this::sourceBack);
        sourceInitial = heldActive ? heldRow : listActive ? listRow : sourceCancel;
    }

    private void editHeld(Product heldProduct) {
        Product product = products.stream().filter(item -> item.id().equals(heldProduct.id())).findFirst()
                .orElse(heldProduct);
        select(product, false);
        tell(HELD_EDIT.formatted(product.name()), false);
    }

    private void addHeld(Product heldProduct) {
        held = heldProduct;
        heldOrigin = true;
        select(heldProduct, true);
    }

    private void sourceBack() {
        view = View.CATALOG;
        if (current() == null || current().price() == 0) selectFirst();
        restoreDraft();
        tell(SELECT_HINT, false);
        rebuild(Focus.SEARCH);
        if (add != null && add.active) setInitialFocus(add);
    }

    private boolean heldAdd() { return view == View.ADD && heldOrigin; }

    private <T extends AbstractWidget> T register(T widget) {
        if (overlay) {
            dimmed.add(widget);
            return widget;
        }
        return addRenderableWidget(widget);
    }

    private void movePage(int step) {
        page += step;
        applyRows();
        if (getFocused() == previous && !previous.active) setInitialFocus(next);
        if (getFocused() == next && !next.active) setInitialFocus(previous);
    }

    private void applyRows() {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        List<Product> items = activeItems().stream().filter(product -> product.id().contains(needle)
                || product.name().toLowerCase(Locale.ROOT).contains(needle)).toList();
        matches = items.size();
        int size = rows.size();
        pages = Math.max(1, (matches + size - 1) / size);
        page = Math.clamp(page, 0, pages - 1);
        boolean enabled = unlocked() && view != View.REMOVE;
        for (int index = 0; index < size; index++) {
            int item = page * size + index;
            rows.get(index).display(item < matches ? items.get(item) : null, enabled);
        }
        previous.active = enabled && page > 0;
        next.active = enabled && page + 1 < pages;
    }

    private void buildDetail() {
        if (!ready() || view == View.SOURCE) return;
        if (!layout.wide()) {
            back = action(layout.back(), BACK, Tone.NORMAL, this::goBack);
            back.active = pending == null && view != View.REMOVE;
        }
        switch (view) {
            case PICK -> buildPicker();
            case REMOVE -> buildConfirm();
            case CATALOG, EDIT, ADD -> buildPrice();
            case SOURCE -> { }
        }
    }

    private void buildPicker() {
        var items = addableItems();
        int size = layout.pickerRows();
        pickPages = Math.max(1, (items.size() + size - 1) / size);
        pickPage = Math.clamp(pickPage, 0, pickPages - 1);
        for (int index = 0; index < size && pickPage * size + index < items.size(); index++) {
            var widget = register(new LedgerRow(layout.pickerRow(index), true));
            widget.display(items.get(pickPage * size + index), unlocked());
            if (firstChoice == null) firstChoice = widget;
        }
        cancel = action(leftAction(44), CANCEL, Tone.NORMAL, this::goBack);
        if (pickPages > 1) {
            Rect r = rightAction(22);
            var prev = action(new Rect(r.x() - 58, r.y(), 22, CONTROL), PREVIOUS, "‹", Tone.NORMAL,
                    () -> pickerPage(-1));
            var nextPage = action(r, NEXT, "›", Tone.NORMAL, () -> pickerPage(1));
            prev.active = pickPage > 0;
            nextPage.active = pickPage + 1 < pickPages;
        }
    }

    private void pickerPage(int step) {
        pickPage += step;
        rebuild(Focus.PICK);
    }

    private void buildConfirm() {
        cancel = action(leftAction(48), CANCEL, Tone.NORMAL, this::cancelRemove);
        var button = action(rightAction(94), REMOVE_YES, Tone.DANGER, () -> submit(Operation.REMOVE, 0));
        cancel.active = button.active = unlocked();
    }

    private void buildPrice() {
        var product = current();
        if (product == null || (product.price() == 0 && view != View.ADD)) return;
        boolean adding = view == View.ADD;
        if (product.entry().editable()) {
            input = register(new CatalogField(priceField(), NEW_PRICE, "", draft, SCRIP, 12));
            input.active = unlocked();
            input.setEditable(unlocked());
            input.setResponder(value -> { draft = value; updateSave(); });
        }
        if (adding) {
            if (heldAdd()) {
                cancel = action(leftAction(88), CHANGE_ITEM, Tone.NORMAL, () -> {
                    view = View.SOURCE;
                    rebuild(Focus.SOURCE);
                });
            } else {
                cancel = action(leftAction(88), PICK_ANOTHER, Tone.NORMAL, () -> {
                    view = View.PICK;
                    selected = null;
                    rebuild(Focus.PICK);
                });
            }
        } else {
            cancel = action(leftAction(88), REMOVE, Tone.DANGER, () -> {
                view = View.REMOVE;
                tell(REMOVE_HINT, false);
                rebuild(Focus.CANCEL);
            });
        }
        cancel.active = unlocked();
        if (input != null) {
            save = action(rightAction(adding ? 91 : 80), adding ? ADD_ITEM : SAVE, Tone.PRIMARY,
                    () -> submit(adding ? Operation.ADD : Operation.UPDATE, priceValue()));
            updateSave();
        }
    }

    private void select(Product product, boolean adding) {
        selected = product.id();
        view = adding ? View.ADD : View.EDIT;
        restoreDraft();
        tell(SAVE_HINT, false);
        rebuild(Focus.PRICE);
        if (input != null && !adding) {
            input.moveCursorToEnd(false);
            input.setHighlightPos(0);
        }
    }

    private void restoreDraft() {
        var product = current();
        draft = product == null || product.price() == 0 ? "" : Long.toString(product.price());
    }

    private void cancelRemove() {
        view = View.EDIT;
        tell(SAVE_HINT, false);
        rebuild(Focus.CANCEL);
    }

    private void goBack() {
        if (view == View.ADD) {
            if (heldOrigin) {
                view = View.SOURCE;
                rebuild(Focus.SOURCE);
                return;
            }
            view = View.PICK;
            selected = null;
            rebuild(Focus.PICK);
            return;
        }
        boolean fromPicker = view == View.PICK;
        view = View.CATALOG;
        if (current() == null || current().price() == 0) selectFirst();
        restoreDraft();
        tell(SELECT_HINT, false);
        rebuild(Focus.SEARCH);
        if (fromPicker && add != null && add.active) setInitialFocus(add);
        else rows.stream().filter(row -> row.product != null && row.product.id().equals(selected)).findFirst()
                .ifPresent(this::setInitialFocus);
    }

    private void updateSave() {
        if (save == null) return;
        var product = current();
        long price = priceValue();
        save.active = unlocked() && product != null && price > 0 && price != product.price();
    }

    static long parsePrice(String raw) {
        if (raw.isEmpty() || !raw.chars().allMatch(c -> c >= '0' && c <= '9')) return 0;
        try {
            long number = Long.parseLong(raw);
            return number <= ShopCatalog.MAX_PRICE ? number : 0;
        } catch (NumberFormatException tooLarge) {
            return 0;
        }
    }

    private long priceValue() { return parsePrice(draft.strip()); }

    private void submit(Operation operation, long price) {
        if (!unlocked() || (operation == Operation.REMOVE ? view != View.REMOVE : save == null || !save.active)) return;
        var product = current();
        if (product == null) return;
        long request = ++nextRequest;
        if (!ShopAdminClient.send(new ShopAdminRequest(menuId(), snapshot.revision(), request, operation,
                product.id(), price))) {
            tell(state(State.UNAVAILABLE), true);
            return;
        }
        pending = new Pending(request, operation, product, price);
        pendingTicks = 0;
        rebuild(normalFocus());
    }

    private void tell(String message, boolean error) { notice = message; warning = error; }

    private String statusText() {
        if (layout != null && !layout.fits()) return WINDOW;
        if (!ready()) return state(snapshot.state());
        if (pending != null) return pendingTicks >= 200 ? TIMEOUT : SAVING;
        return view == View.SOURCE ? SOURCE_HINT : notice;
    }

    @Override public void tick() {
        if (pending != null && pendingTicks < 200) pendingTicks++;
    }

    @Override public boolean keyPressed(int key, int scanCode, int mods) {
        if (layout == null || !layout.fits()) return super.keyPressed(key, scanCode, mods);
        if (key == GLFW.GLFW_KEY_ESCAPE && pending == null) {
            if (view == View.SOURCE) { sourceBack(); return true; }
            if (view == View.REMOVE) { cancelRemove(); return true; }
            if (view == View.PICK || view == View.ADD || (view == View.EDIT && !layout.wide())) {
                goBack();
                return true;
            }
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)
                && input != null && input.isFocused() && save != null && save.active) {
            save.onPress();
            return true;
        }
        return super.keyPressed(key, scanCode, mods);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        handlingClick = true;
        try {
            return super.mouseClicked(x, y, button);
        } finally {
            handlingClick = false;
            // Vanilla focuses the clicked widget before a view change replaces it with a new field.
            var action = afterClick;
            afterClick = null;
            if (action != null) action.run();
        }
    }

    private void activate(Runnable action) {
        if (handlingClick) afterClick = action;
        else action.run();
    }

    @Override public void removed() {
        if (minecraft.getConnection() == connection) {
            ShopAdminClient.send(new ShopAdminRequest(menuId(), snapshot.revision(), ++nextRequest, Operation.CLOSE, "", 0));
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public Component getNarrationMessage() { return Component.literal(TITLE + ". " + statusText()); }

    @Override public void renderBackground(GuiGraphics graphics, int x, int y, float delta) {
        // Screen.render invokes this after the paper has been drawn; vanilla blur would cover the editor too.
    }

    @Override public void render(GuiGraphics g, int x, int y, float delta) {
        if (layout == null) return;
        g.fill(0, 0, width, height, 0x90000000);
        fill(g, layout.panel(), PANEL);
        outline(g, layout.panel(), COVER);
        fill(g, layout.header(), COVER);
        Rect header = layout.header();
        text(g, TITLE, header.x() + 7, header.y() + 9, Math.max(0, header.width() - 14), COVER_TEXT);
        if (layout.fits()) {
            rightText(g, SCOPE, header.right() - 7, header.y() + 9, header.width() - font.width(TITLE) - 26, COVER_TEXT);
            if (layout.wide()) fill(g, new Rect(layout.catalog().right() + 3, header.bottom(), 4,
                    layout.status().y() - header.bottom()), SPINE);
            if (view == View.SOURCE) {
                if (layout.wide()) {
                    drawCatalog(g);
                    for (AbstractWidget widget : dimmed) widget.render(g, -1000, -1000, delta);
                }
                fill(g, layout.body(), 0x8A0E0B08);
                drawPopup(g);
            } else {
                if (showsCatalog()) drawCatalog(g);
                if (showsDetail()) drawDetail(g);
            }
        }
        Rect status = layout.status();
        fill(g, status, INSET);
        String notice = statusText();
        Rect message = new Rect(status.x() + 6, status.y() + 3, Math.max(0, status.width() - 12),
                Math.max(0, status.height() - 5));
        boolean clipped = lines(g, notice, message, (view != View.SOURCE && warning)
                || (!ready() && snapshot.state() != State.LOADING) ? 0xFF793529 : INK);
        super.render(g, x, y, delta);
        if (clipped && status.contains(x, y)) {
            g.renderTooltip(font, font.split(Component.literal(notice), Math.max(1, Math.min(220, width - 24))), x, y);
        }
    }

    private void drawPopup(GuiGraphics g) {
        Rect popup = layout.popup();
        fill(g, popup, HIGHLIGHT);
        outline(g, popup, BORDER);
        text(g, SOURCE_TITLE, popup.x() + 6, popup.y() + 7, popup.width() - 12, INK);
    }

    private void drawCatalog(GuiGraphics g) {
        Rect r = layout.catalog();
        text(g, BUY_LIST, r.x() + 3, r.y() + 26, r.width() - 72, SECONDARY);
        rightText(g, UNIT, r.right() - 3, r.y() + 26, 68, SECONDARY);
        if (!ready() || matches == 0) {
            String empty = !ready() ? state(snapshot.state()) : query.isBlank() ? EMPTY : NO_MATCH;
            lines(g, empty, new Rect(r.x() + 3, r.y() + 42, r.width() - 6, 41), SECONDARY);
        } else {
            centered(g, (page + 1) + " / " + pages, r.x() + r.width() / 2, layout.pagerY() + 7, SECONDARY);
        }
    }

    private void drawDetail(GuiGraphics g) {
        Rect r = layout.detail();
        fill(g, r, HIGHLIGHT);
        outline(g, r, BORDER);
        int x = r.x() + 6;
        if (!ready() || (current() == null && view != View.PICK)) {
            text(g, SELECT, x, r.y() + 9, r.width() - 12, INK);
            lines(g, ready() ? SELECT_HINT : state(snapshot.state()), new Rect(x, r.y() + 26, r.width() - 12, 41),
                    SECONDARY);
            return;
        }
        if (view == View.PICK) {
            text(g, ADD_TITLE, x, r.y() + 8, r.width() - 12, INK);
            lines(g, addableItems().isEmpty() ? ADD_EMPTY : ADD_HINT,
                    new Rect(x, r.y() + 22, r.width() - 12, 20), SECONDARY);
            if (pickPages > 1) centered(g, (pickPage + 1) + " / " + pickPages, r.right() - 46,
                    layout.actionY() + 7, SECONDARY);
            return;
        }
        var product = current();
        if (view == View.REMOVE) {
            text(g, CONFIRM, x, r.y() + 8, r.width() - 12, DANGER);
            drawProduct(g, product, x, r.y() + 26, r.width() - 12, 1);
            lines(g, REMOVE_HINT, new Rect(x, r.y() + 54, r.width() - 12, layout.actionY() - r.y() - 58), INK);
            return;
        }
        boolean held = heldAdd();
        if (held) drawProduct(g, product, x, r.y() + 3, r.width() - 12, 2);
        else drawProduct(g, product, x, r.y() + 7, r.width() - 12, 1);
        rule(g, x, held ? r.y() + 38 : r.y() + 32, r.right() - 6);
        Rect field = priceField();
        int activeWidth = field.x() - x - 5;
        if (view != View.ADD) {
            if (input == null) activeWidth = r.width() - 12;
            lines(g, ACTIVE_PRICE, new Rect(x, r.y() + 37, activeWidth, 19), SECONDARY);
            fill(g, new Rect(x, field.y(), activeWidth, CONTROL), INSET);
            String amount = prices.format(product.price());
            String full = amount + " " + SCRIP;
            if (font.width(full) <= activeWidth - 8) {
                text(g, full, x + 4, field.y() + 7, activeWidth - 8, INK);
            } else {
                text(g, amount, x + 4, field.y() + 2, activeWidth - 8, INK);
                text(g, SCRIP, x + 4, field.y() + 12, activeWidth - 8, SECONDARY);
            }
        }
        if (input != null) {
            lines(g, NEW_PRICE, new Rect(field.x(), held ? r.y() + 40 : r.y() + 37, field.width(), 19), SECONDARY);
        }
        boolean invalid = input != null && !draft.isBlank() && priceValue() == 0;
        int messageY = field.bottom() + 4;
        String note = invalid ? PRICE_ERROR : input == null ? REMOVE_ONLY : held ? HELD_BULK : BULK;
        lines(g, note, new Rect(x, messageY, r.width() - 12, layout.actionY() - messageY - 3),
                invalid ? DANGER : SECONDARY);
        rule(g, x, layout.actionY() - 3, r.right() - 6);
    }

    private void drawProduct(GuiGraphics g, Product product, int x, int y, int w, int scale) {
        if (!product.icon().isEmpty()) {
            if (scale == 1) {
                g.renderItem(product.icon(), x, y + 2);
            } else {
                g.pose().pushPose();
                g.pose().translate(x, y, 0);
                g.pose().scale(scale, scale, 1f);
                g.renderItem(product.icon(), 0, 0);
                g.pose().popPose();
            }
        }
        int indent = 22 * scale;
        text(g, product.name(), x + indent, scale == 1 ? y : y + 5, w - indent, INK);
        text(g, product.id(), x + indent, scale == 1 ? y + 12 : y + 17, w - indent, SECONDARY);
    }

    private Rect priceField() {
        Rect r = layout.detail();
        int start = view == View.ADD ? r.x() + 6 : r.x() + r.width() * 46 / 100;
        return new Rect(start, r.y() + (heldAdd() ? 52 : 56), r.right() - 6 - start, CONTROL);
    }

    private Rect leftAction(int w) { return new Rect(layout.detail().x() + 6, layout.actionY(), w, CONTROL); }
    private Rect rightAction(int w) { return new Rect(layout.detail().right() - w - 6, layout.actionY(), w, CONTROL); }

    private ActionButton action(Rect r, String label, Tone tone, Runnable onClick) {
        return action(r, label, label, tone, onClick);
    }

    private ActionButton action(Rect r, String label, String visual, Tone tone, Runnable onClick) {
        return register(new ActionButton(r, label, visual, tone, onClick));
    }

    private final class CatalogField extends EditBox {
        private final Rect box;
        private final String hint;
        private final String suffix;

        CatalogField(Rect box, String label, String hint, String value, String suffix, int maxLength) {
            super(font, box.x() + 5, box.y() + 7, box.width() - 10 - suffixWidth(suffix), 10, Component.literal(label));
            this.box = box;
            this.hint = hint;
            this.suffix = suffix;
            setBordered(false);
            setTextColor(INK);
            setTextColorUneditable(SECONDARY);
            setMaxLength(maxLength);
            setValue(value);
        }

        @Override public boolean mouseClicked(double x, double y, int button) {
            if (!box.contains(x, y)) return false;
            return super.mouseClicked(Math.clamp(x, getX(), getX() + getWidth() - 1), getY() + 1, button);
        }

        @Override public void renderWidget(GuiGraphics g, int x, int y, float delta) {
            fill(g, box, active ? COVER_TEXT : INSET);
            outline(g, box, INK);
            if (isFocused()) outline(g, inset(box), INK);
            rightText(g, suffix, box.right() - 5, box.y() + 7, suffixWidth(suffix), SECONDARY);
            super.renderWidget(g, x, y, delta);
            if (getValue().isEmpty() && !hint.isEmpty()) {
                // Vanilla hides its hint when focused, including on the first frame with search already focused.
                int caretRoom = isFocused() ? font.width("_") + 2 : 0;
                text(g, hint, getX() + caretRoom, getY(), getWidth() - caretRoom, SECONDARY);
            }
        }
    }

    private int suffixWidth(String suffix) { return suffix.isEmpty() ? 0 : font.width(suffix) + 4; }

    private final class LedgerRow extends AbstractButton {
        private final Rect rect;
        private final boolean picker;
        private Product product;

        LedgerRow(Rect rect, boolean picker) {
            super(rect.x(), rect.y(), rect.width(), rect.height(), Component.empty());
            this.rect = rect;
            this.picker = picker;
        }

        void display(Product value, boolean enabled) {
            product = value;
            active = enabled && value != null;
            visible = value != null;
            if (value != null) {
                String amount = picker ? "" : ": " + prices.format(value.price()) + " " + UNIT;
                setMessage(Component.literal(value.name() + amount));
                setTooltip(Tooltip.create(Component.literal(value.id())));
            }
        }

        @Override public void onPress() {
            var clicked = product;
            if (active && clicked != null) activate(() -> select(clicked, picker));
        }

        @Override protected void renderWidget(GuiGraphics g, int x, int y, float delta) {
            if (product == null) return;
            boolean selectedRow = !picker && product.id().equals(selected);
            if (selectedRow || isHoveredOrFocused()) fill(g, rect, picker ? PANEL : HIGHLIGHT);
            if (selectedRow) g.fill(rect.x(), rect.y(), rect.x() + 2, rect.bottom(), INK);
            g.fill(rect.x(), rect.bottom() - 1, rect.right(), rect.bottom(), BORDER);
            fill(g, new Rect(rect.x() + 4, rect.y() + 2, 18, 18), INSET);
            if (!product.icon().isEmpty()) g.renderItem(product.icon(), rect.x() + 5, rect.y() + 3);
            String value = picker ? "" : prices.format(product.price());
            text(g, product.name(), rect.x() + 28, rect.y() + 7, rect.width() - 36 - font.width(value), INK);
            rightText(g, value, rect.right() - 4, rect.y() + 7, rect.width() - 30, INK);
            if (active && isFocused()) outline(g, rect, INK);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }

    private final class SourceRow extends AbstractButton {
        private final Rect rect;
        private final String title;
        private final String detail;
        private final ItemStack icon;
        private final Runnable onClick;

        SourceRow(Rect rect, String title, String detail, ItemStack icon, boolean enabled, Runnable onClick) {
            super(rect.x(), rect.y(), rect.width(), rect.height(), Component.literal(title + ". " + detail));
            this.rect = rect;
            this.title = title;
            this.detail = detail;
            this.icon = icon;
            this.onClick = onClick;
            this.active = enabled;
        }

        @Override public void onPress() {
            if (active && onClick != null) activate(onClick);
        }

        @Override protected void renderWidget(GuiGraphics g, int x, int y, float delta) {
            fill(g, rect, !active ? INSET : isHoveredOrFocused() ? HIGHLIGHT : PANEL);
            outline(g, rect, INK);
            if (active && isFocused()) outline(g, inset(rect), INK);
            fill(g, new Rect(rect.x() + 4, rect.y() + 10, 18, 18), INSET);
            if (!icon.isEmpty()) g.renderItem(icon, rect.x() + 5, rect.y() + 11);
            text(g, title, rect.x() + 28, rect.y() + 4, rect.width() - 34, active ? INK : SECONDARY);
            lines(g, detail, new Rect(rect.x() + 28, rect.y() + 15, rect.width() - 34, 20), SECONDARY);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }

    private final class ActionButton extends AbstractButton {
        private final Rect rect;
        private final String visual;
        private final Tone tone;
        private final Runnable onClick;

        ActionButton(Rect rect, String label, String visual, Tone tone, Runnable onClick) {
            super(rect.x(), rect.y(), rect.width(), rect.height(), Component.literal(label));
            this.rect = rect;
            this.visual = visual;
            this.tone = tone;
            this.onClick = onClick;
        }

        @Override public void onPress() { if (active) activate(onClick); }

        @Override protected void renderWidget(GuiGraphics g, int x, int y, float delta) {
            boolean main = active && tone == Tone.PRIMARY;
            int surface = main ? isHovered() ? 0xFF384727 : ACCENT
                    : active && (isHovered() || tone == Tone.DANGER) ? HIGHLIGHT : INSET;
            int ink = !active ? SECONDARY : main ? ACCENT_TEXT : tone == Tone.DANGER ? BookPalette.DANGER : INK;
            fill(g, rect, surface);
            outline(g, rect, INK);
            if (active && isFocused()) outline(g, inset(rect), main ? ACCENT_TEXT : INK);
            centered(g, trim(visual, rect.width() - 6), rect.x() + rect.width() / 2, rect.y() + 7, ink);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }

    private boolean lines(GuiGraphics g, String text, Rect area, int ink) {
        if (area.width() < 1) return !text.isEmpty();
        int y = area.y();
        for (var line : font.split(Component.literal(text), area.width())) {
            if (y + font.lineHeight > area.bottom()) return true;
            g.drawString(font, line, area.x(), y, ink, false);
            y += font.lineHeight + 1;
        }
        return false;
    }

    private String trim(String text, int max) {
        if (max < 1 || text.isEmpty()) return "";
        if (font.width(text) <= max) return text;
        int left = max - font.width("…");
        return left < 1 ? "" : font.plainSubstrByWidth(text, left) + "…";
    }

    private void text(GuiGraphics g, String text, int x, int y, int max, int color) {
        g.drawString(font, trim(text, max), x, y, color, false);
    }

    private void rightText(GuiGraphics g, String text, int right, int y, int max, int color) {
        String value = trim(text, max);
        g.drawString(font, value, right - font.width(value), y, color, false);
    }

    private void centered(GuiGraphics g, String text, int middle, int y, int color) {
        g.drawString(font, text, middle - font.width(text) / 2, y, color, false);
    }

    private static Rect inset(Rect r) { return new Rect(r.x() + 2, r.y() + 2, r.width() - 4, r.height() - 4); }

    private static void rule(GuiGraphics g, int x, int y, int right) {
        for (int left = x; left < right; left += 5) g.fill(left, y, Math.min(left + 3, right), y + 1, BORDER);
    }

    private static void fill(GuiGraphics g, Rect r, int ink) { g.fill(r.x(), r.y(), r.right(), r.bottom(), ink); }

    private static void outline(GuiGraphics g, Rect r, int ink) {
        g.renderOutline(r.x(), r.y(), r.width(), r.height(), ink);
    }
}
