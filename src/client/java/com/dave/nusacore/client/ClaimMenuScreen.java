package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.MenuAction;
import com.dave.nusacore.core.claim.TrustedPermission;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.PanelText;
import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.panel.PickerEntry;
import com.dave.nusacore.core.ui.MenuInteractionState;
import com.dave.nusacore.core.ui.MenuInteractionState.Form;
import com.dave.nusacore.core.ui.MenuInteractionState.Location;
import com.dave.nusacore.core.ui.MenuLayout;
import com.dave.nusacore.core.ui.MenuLayout.Rect;
import com.dave.nusacore.core.ui.PlayerPickerLayout;
import com.dave.nusacore.network.ClaimMenuPayload;
import com.dave.nusacore.network.ClaimMenuProtocol;
import com.dave.nusacore.network.MenuActionRequest;
import com.dave.nusacore.network.MenuActionResultPayload;
import com.dave.nusacore.network.PanelActionResultPayload;
import com.dave.nusacore.network.PanelPayload;

import io.wispforest.owo.ui.component.Components;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.container.Containers;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.Size;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.VerticalAlignment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;
import org.slf4j.LoggerFactory;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static com.dave.nusacore.client.BookPalette.*;

/**
 * Native widgets on a book; the server owns every mutation and displayed land value.
 *
 * <p>The content area is an owo-ui component tree, so a row's position is decided by the flow it sits in instead of by
 * arithmetic on a running {@code y}. The frame — scrim, panel, navigation tabs, portrait, footer — is still drawn
 * against {@link MenuLayout}, because those rects are the tested contract for where the screen's parts go.
 *
 * <p>Focus deliberately stays with the {@link Screen}: the interactive content is wrapped vanilla widgets, so Tab order,
 * narration, and {@link EditBox} typing keep the behaviour they had before the port. owo owns layout and scrolling
 * only, and the two never disagree because the wrapper reports each widget's position back to it.
 */
final class ClaimMenuScreen extends Screen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));
    private static final int BUTTON_HEIGHT = 22;
    /** A tall space used to measure the content's natural height; it is never the size the screen renders at. */
    private static final int MEASURE_HEIGHT = 10_000;
    private enum Tone { NORMAL, PRIMARY, DANGER, SELECTED }
    private static final ResourceLocation ICON_LAND = icon("tanah");
    private static final ResourceLocation ICON_TRUST = icon("dipercaya");
    private static final ResourceLocation ICON_GUILD = icon("guild");
    private static final ResourceLocation ICON_QUEST = icon("quest");
    private record ContentWidget(AbstractWidget widget, BooleanSupplier enabled) { }

    private ClaimMenuPayload snapshot;
    private final MenuInteractionState state;
    private final long openedAt = System.nanoTime();
    private MenuLayout layout;
    private PanelPage page = PanelPage.CLAIMS;
    private int trustedPage;
    private int scroll;
    private int contentHeight;
    private OwoUIAdapter<FlowLayout> content;
    private FlowLayout contentRoot;
    private final List<AbstractWidget> chrome = new ArrayList<>();
    private final List<ContentWidget> contentWidgets = new ArrayList<>();
    private final PanelPages panelPages = new PanelPages();
    private final PanelPages.Actions panelActions = new PanelPages.Actions() {
        @Override public void panel(PanelAction action, String target) {
            PanelClient.send(action, target);
            panelPages.closeForm();
            refresh(false);
        }

        @Override public void page(PanelPage next) {
            select(next);
        }
    };
    private String feedback = "";
    private boolean feedbackFailure;
    private boolean modelFailed;
    private int drawnOffset;

    /** The player picker: open only while a name field is being filled, never a page of its own. */
    private boolean pickerOpen;
    private boolean pickerForTrust;
    private String pickerQuery = "";
    private EditBox pickerField;

    ClaimMenuScreen(ClaimMenuPayload snapshot) {
        super(Component.literal(ClaimMenuText.TITLE));
        this.snapshot = snapshot;
        state = new MenuInteractionState(snapshot.menuId(), snapshot.revision(), location(snapshot));
    }

    long menuId() { return snapshot.menuId(); }

    void update(ClaimMenuPayload value) {
        observeLocation();
        boolean awaitingResultView = state.pending() || state.awaitingSnapshot();
        if (!state.acceptSnapshot(value.menuId(), value.revision(), location(value))) return;
        if (!page.isPanel() && !awaitingResultView && !snapshot.view().equals(value.view())) feedback = "";
        snapshot = value;
        if (state.form() != Form.NONE && !allowed(formAction())) {
            state.clearForm();
        } else if (state.form() == Form.UNTRUST && selectedEntry() == null) {
            state.clearForm();
            feedback = ClaimMenuText.TARGET_GONE;
            feedbackFailure = true;
        }
        refresh(false);
    }

    void acceptResult(MenuActionResultPayload result) {
        if (!result.isCurrentProtocol() || !state.acceptResult(result.menuId(), result.requestId(), result.success())) return;
        feedback = resultText(result);
        feedbackFailure = !result.success();
        if (result.success() && page == PanelPage.ACCESS && !snapshot.view().canReadTrusted()) page = PanelPage.LAND;
        refresh(false);
        triggerImmediateNarration(false);
    }

    /** A page snapshot arrived: keep it and redraw the page it belongs to. */
    void acceptPanel(PanelPayload payload) {
        if (payload.pageKind() != page || !PanelClient.accept(payload)) return;
        refresh(false);
        triggerImmediateNarration(false);
    }

    /** A panel action answered: the sentence goes to the strip, never into the page's content. */
    void acceptPanelResult(PanelActionResultPayload result) {
        if (result.page() != page.ordinal()) return;
        feedback = PanelText.result(result.messageKey(), result.arguments().toArray())
                .orElse(result.messageKey());
        feedbackFailure = !result.success();
        if (result.success()) {
            if (result.page() == PanelPage.CONTRACTS.ordinal()) panelPages.contractSuccess();
            else panelPages.reset();
        }
        refresh(false);
        triggerImmediateNarration(false);
    }

    @Override protected void init() {
        layout = MenuLayout.at(width, height);
        // Drawn controls carry their own action, so the page needs the screen's sink before the first frame.
        panelPages.actions(panelActions);
        buildContentAdapter();
        observeLocation();
        refresh(false);
    }

    @Override public void tick() {
        if (observeLocation()) refresh(true);
        if (state.checkTimeout(now())) {
            feedback = ClaimMenuText.TIMEOUT;
            feedbackFailure = true;
            refresh(false);
            triggerImmediateNarration(false);
        }
        syncWidgets();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() {
        ClaimMenuClient.close(menuId());
        PanelClient.close();
        disposeContent();
    }

    @Override public Component getNarrationMessage() {
        // The menu narrates the page a player is on, not the land under them: the claim detail lives in the Klaim page.
        return Component.literal(ClaimMenuText.TITLE + ". " + label(page) + ". " + statusMessage() + " " + feedback);
    }

    @Override protected Component getUsageNarration() {
        return Component.translatable("menu.nusacore.narration.navigation");
    }

    private void buildContentAdapter() {
        disposeContent();
        content = OwoUIAdapter.createWithoutScreen(layout.content().x(), layout.content().y(),
                layout.content().width(), layout.content().height(), (horizontal, vertical) -> {
                    FlowLayout root = Containers.verticalFlow(horizontal, vertical);
                    root.gap(3);
                    return root;
                });
        contentRoot = content.rootComponent;
        content.inflateAndMount();
    }

    private void disposeContent() {
        if (content != null) {
            content.dispose();
            content = null;
            contentRoot = null;
        }
    }

    private void refresh(boolean resetScroll) {
        if (layout == null || contentRoot == null) return;
        String focusId = focusId(getFocused());
        clearFocus();
        clearWidgets();
        chrome.clear();
        contentWidgets.clear();
        contentRoot.clearChildren();
        if (resetScroll) scroll = 0;
        addChrome("close", layout.close(), ClaimMenuText.CLOSE, Tone.NORMAL, this::onClose);
        // One bookmark per page. The rail is the short list, not every enum value, so the slot is positional.
        int pages = PanelPage.RAIL.size();
        int railRow = 0;
        for (PanelPage value : PanelPage.RAIL) {
            VanillaButton bookmark = addChrome("page-" + value.name().toLowerCase(java.util.Locale.ROOT),
                    layout.tab(railRow, pages), label(value), page == value ? Tone.SELECTED : Tone.NORMAL,
                    () -> select(value));
            bookmark.asBookmark(iconFor(value));
            railRow++;
        }

        if (page.isPanel()) {
            // Drawn straight onto the frame by PanelPages; the owo tree stays empty for these pages.
            PanelClient.open(menuId(), page);
            if (panelPages.formOpen()) buildPanelForm();
        } else if (state.form() != Form.NONE) {
            buildForm();
        } else if (page == PanelPage.LAND) {
            buildLand();
        } else {
            buildAccess();
        }

        String status = statusMessage();
        if (!status.isEmpty() && !page.isPanel()) {
            spacer(10);
            contentRoot.child(paragraph(status, SECONDARY));
        }

        measureContent();
        scroll = Math.min(scroll, layout.scrollLimit(contentHeight));
        syncWidgets();
        AbstractWidget focus = allWidgets().stream().filter(w -> focusId.equals(focusId(w)) && w.active).findFirst().orElse(null);
        if (focus != null && !panelPages.formOpen()) {
            setFocused(focus);
            reveal(focus);
        }
        // Built last so it is not part of the focus restore above: an open picker owns the keyboard.
        if (pickerOpen) buildPickerField();
    }

    private PlayerPickerLayout pickerLayout() {
        return PlayerPickerLayout.at(width, height, pickerMatches().size());
    }

    /** The names the picker offers, narrowed by what has been typed. The server chose the list and its order. */
    private List<PickerEntry> pickerMatches() {
        PanelPayload payload = PanelClient.snapshot(page);
        if (payload == null) return List.of();
        String query = pickerQuery.trim().toLowerCase(Locale.ROOT);
        List<PickerEntry> matches = new ArrayList<>();
        for (PickerEntry person : payload.people()) {
            if (query.isEmpty()
                    || person.name().toLowerCase(Locale.ROOT).contains(query)
                    || person.nusaId().toLowerCase(Locale.ROOT).contains(query)) {
                matches.add(person);
            }
        }
        return matches;
    }

    private void buildPickerField() {
        PlayerPickerLayout picker = pickerLayout();
        Rect search = picker.search();
        pickerField = new EditBox(font, search.x() + 3, search.y() + 3, Math.max(10, search.width() - 6),
                search.height() - 6, Component.literal(PanelText.PICKER_SEARCH));
        pickerField.setMaxLength(16);
        pickerField.setHint(Component.literal(PanelText.PICKER_SEARCH));
        pickerField.setValue(pickerQuery);
        pickerField.setResponder(value -> pickerQuery = value);
        addWidget(pickerField);
        setFocused(pickerField);
    }

    private void openPlayerPicker(boolean forTrust) {
        pickerOpen = true;
        pickerForTrust = forTrust;
        pickerQuery = "";
        refresh(false);
    }

    private void closePlayerPicker() {
        pickerOpen = false;
        pickerQuery = "";
        refresh(false);
    }

    /** Fills the name field the picker was opened from. It sends nothing: the form's own button still does that. */
    private void applyPick(PickerEntry person) {
        if (pickerForTrust ? state.form() != Form.TRUST
                : !panelPages.formOpen() || !panelPages.formPicksPlayer()) {
            closePlayerPicker();
            return;
        }
        if (pickerForTrust) {
            state.target(person.name());
        } else {
            panelPages.formValue(person.name());
        }
        pickerOpen = false;
        pickerQuery = "";
        refresh(false);
    }

    private void drawPlayerPicker(GuiGraphics g, int mouseX, int mouseY) {
        PlayerPickerLayout picker = pickerLayout();
        Rect book = layout.panel();
        g.fill(book.x(), book.y(), book.right(), book.bottom(), 0xB0000000);
        Rect panel = picker.panel();
        g.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), PANEL);
        border(g, panel.x(), panel.y(), panel.width(), panel.height(), BORDER);
        g.drawString(font, PanelText.PICKER_TITLE, picker.title().x(), picker.title().y() + 3, INK, false);

        Rect search = picker.search();
        g.fill(search.x(), search.y(), search.right(), search.bottom(), HIGHLIGHT);
        border(g, search.x(), search.y(), search.width(), search.height(), BORDER);
        if (pickerField != null) pickerField.render(g, mouseX, mouseY, 0f);

        List<PickerEntry> matches = pickerMatches();
        if (matches.isEmpty()) {
            Rect row = picker.rows().get(0);
            g.drawString(font, PanelText.PICKER_EMPTY, row.x() + 2, row.y() + 5, SECONDARY, false);
        } else {
            int shown = Math.min(picker.rows().size(), matches.size());
            for (int index = 0; index < shown; index++) {
                Rect row = picker.rows().get(index);
                PickerEntry person = matches.get(index);
                boolean hover = row.contains(mouseX, mouseY);
                g.fill(row.x(), row.y(), row.right(), row.bottom(), hover ? HIGHLIGHT : INSET);
                border(g, row.x(), row.y(), row.width(), row.height(), BORDER);
                PlayerFaceRenderer.draw(g, DefaultPlayerSkin.get(person.playerId()), row.x() + 3, row.y() + 4, 8);
                g.drawString(font, trim(person.name(), Math.max(20, row.width() - 54)), row.x() + 14, row.y() + 4,
                        INK, false);
                String state = person.online() ? PanelText.PICKER_ONLINE : PanelText.PICKER_OFFLINE;
                g.drawString(font, state, row.right() - 14 - font.width(state), row.y() + 4,
                        person.online() ? ACCENT : SECONDARY, false);
                g.drawString(font, "+", row.right() - 9, row.y() + 4, ACCENT, false);
            }
        }

        Rect cancel = picker.cancel();
        g.fill(cancel.x(), cancel.y(), cancel.right(), cancel.bottom(), INSET);
        border(g, cancel.x(), cancel.y(), cancel.width(), cancel.height(), BORDER);
        g.drawString(font, PanelText.PICKER_CANCEL,
                cancel.x() + (cancel.width() - font.width(PanelText.PICKER_CANCEL)) / 2, cancel.y() + 5, INK, false);
    }

    private boolean pickerClick(double mouseX, double mouseY, int button) {
        if (button != 0) return true;
        PlayerPickerLayout picker = pickerLayout();
        if (picker.search().contains(mouseX, mouseY)) {
            if (pickerField != null) {
                setFocused(pickerField);
                setDragging(true);
            }
            return true;
        }
        List<PickerEntry> matches = pickerMatches();
        for (int index = 0; index < Math.min(picker.rows().size(), matches.size()); index++) {
            if (picker.rows().get(index).contains(mouseX, mouseY)) {
                applyPick(matches.get(index));
                return true;
            }
        }
        if (picker.cancel().contains(mouseX, mouseY)) {
            closePlayerPicker();
            return true;
        }
        return true;
    }

    /** The one button the panel text form has: its field takes Enter, this takes a pick. */
    private Rect panelFormPickButton() {
        Rect content = layout.content();
        int width = Math.min(240, content.width() - 16);
        int x = content.x() + (content.width() - width) / 2;
        int y = content.y() + content.height() / 2 - 10;
        return new Rect(x, y + 24, width, 18);
    }

    /** The rail label for a page, from the panel's own copy so the menu never invents text. */
    private static String label(PanelPage value) {
        return switch (value) {
            case LAND -> PanelText.PAGE_LAND;
            case ACCESS -> PanelText.PAGE_ACCESS;
            case CLAIMS -> PanelText.PAGE_CLAIMS;
            case GUILD -> PanelText.PAGE_GUILD;
            case QUEST -> PanelText.PAGE_QUEST;
            case CONTRACTS -> PanelText.PAGE_CONTRACTS;
            case TAX -> PanelText.PAGE_TAX;
            case PROFILE -> PanelText.PAGE_PROFILE;
        };
    }

    /**
     * The inline text form a panel page asks for: a name, a guild name, or a description.
     *
     * <p>It is a vanilla {@link EditBox} so typing, selection and the IME behave exactly as they do everywhere else,
     * and it is mounted into the chrome list because this screen draws its own widgets rather than letting
     * {@code super.render} do it.
     */
    private void buildPanelForm() {
        Rect content = layout.content();
        int width = Math.min(240, content.width() - 16);
        int height = 20;
        int x = content.x() + (content.width() - width) / 2;
        int y = content.y() + content.height() / 2 - height / 2;
        EditBox field = new EditBox(font, x, y, width, height, Component.literal(panelPages.formLabel()));
        String fieldName = panelPages.formField();
        PanelAction action = panelPages.formAction();
        if (!fieldName.isEmpty()) {
            field.setMaxLength(fieldName.equals("title") ? 48 : fieldName.equals("subject") ? 96 : 9);
            if (fieldName.equals("target") || fieldName.equals("escrow")) {
                field.setFilter(value -> value.matches("[0-9]{0,9}"));
            } else if (fieldName.equals("subject") || fieldName.equals("title")) {
                // A pipe is the publish composite's separator; the form must not be able to invent a sixth field.
                field.setFilter(value -> !value.contains("|"));
            }
        } else {
            field.setMaxLength(action == PanelAction.GUILD_DESCRIBE ? 128 : 24);
            if (action == PanelAction.CLAIM_TRUST) field.setFilter(value -> !value.contains("|"));
        }
        field.setValue(panelPages.formValue());
        field.setResponder(panelPages::formValue);
        chrome.add(addWidget(field));
        setFocused(field);
    }

    private void confirmPanelForm() {
        String value = panelPages.formValue().trim();
        if (!panelPages.formField().isEmpty()) {
            panelPages.commitField(value);
            refresh(false);
            return;
        }
        PanelAction action = panelPages.formAction();
        String prefix = panelPages.formTarget();
        panelPages.closeForm();
        if (action == null || value.isEmpty()) {
            refresh(true);
            return;
        }
        PanelClient.send(action, prefix + value);
        refresh(true);
    }

    /**
     * Lays the tree out once at its natural height so the scroll limit and {@code reveal} have real numbers.
     *
     * <p>The adapter lays the tree out again on every frame with the real viewport; that pass produces the same
     * positions because the width is the same and a vertical flow's height is its content.
     */
    private void measureContent() {
        Size space = Size.of(layout.content().width(), MEASURE_HEIGHT);
        contentRoot.inflate(space);
        contentRoot.layout(space);
        contentHeight = contentRoot.height() + 6;
    }

    private void buildLand() {
        ClaimMenuView v = view();
        contentRoot.child(new ScaledTextComponent(Component.literal(ClaimMenuText.status(v.status())), 1.5f, INK));
        spacer(5);
        contentRoot.child(paragraph(ClaimMenuText.coordinates(v) + "  /  " + currentDimension(), SECONDARY));
        if (v.status() == ClaimMenuView.Status.UNKNOWN) return;

        spacer(6);
        FlowLayout facts = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
        facts.gap(16);
        facts.child(keyValue(ClaimMenuText.OWNER, owner(v)));
        if (v.status() != ClaimMenuView.Status.WILDERNESS) {
            facts.child(keyValue(ClaimMenuText.EXPIRY, ClaimMenuText.EXPIRY_UNSET));
        }
        contentRoot.child(facts);

        if (v.status() != ClaimMenuView.Status.WILDERNESS) {
            contentRoot.child(paragraph(ClaimMenuText.CREATED + ": " + date(v.createdAtEpochSecond()) + " (UTC)", SECONDARY));
        }
        if (v.status() == ClaimMenuView.Status.OTHER && !v.viewerScopes().isEmpty()) {
            contentRoot.child(paragraph(ClaimMenuText.HUD_ACCESS_A + scopes(v.viewerScopes()), INK));
        }

        spacer(8);
        if (allowed(MenuAction.CLAIM)) {
            contentRoot.child(wrapButton("claim", Math.min(bodyWidth(), 154), ClaimMenuText.CLAIM, Tone.PRIMARY,
                    () -> send(MenuAction.CLAIM, "", 0), () -> canSend(MenuAction.CLAIM)));
            contentRoot.child(commandHint(ClaimMenuText.HINT_CLAIM_CMD));
        } else if (allowed(MenuAction.TRUST) || allowed(MenuAction.UNTRUST)) {
            int first = Math.min(154, (bodyWidth() - 8) / 2);
            FlowLayout row = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
            row.gap(8);
            row.child(wrapButton("manage", first, ClaimMenuText.MANAGE_ACCESS, Tone.PRIMARY,
                    () -> select(PanelPage.ACCESS), () -> !state.pending()));
            if (allowed(MenuAction.UNCLAIM)) {
                row.child(wrapButton("unclaim", bodyWidth() - first - 8, ClaimMenuText.UNCLAIM, Tone.DANGER,
                        () -> openForm(Form.UNCLAIM, ""), () -> canSend(MenuAction.UNCLAIM)));
            }
            contentRoot.child(row);
            contentRoot.child(commandHint(ClaimMenuText.TRUST_COMMAND_HINT
                    + (allowed(MenuAction.UNCLAIM) ? "  |  " + ClaimMenuText.HINT_UNCLAIM_CMD : "")));
        } else if (allowed(MenuAction.UNCLAIM) || allowed(MenuAction.REMOVE_ADMIN)) {
            boolean admin = allowed(MenuAction.REMOVE_ADMIN);
            MenuAction action = admin ? MenuAction.REMOVE_ADMIN : MenuAction.UNCLAIM;
            contentRoot.child(wrapButton("remove", Math.min(bodyWidth(), 180),
                    admin ? ClaimMenuText.REMOVE_ADMIN : ClaimMenuText.UNCLAIM, Tone.DANGER,
                    () -> openForm(admin ? Form.REMOVE_ADMIN : Form.UNCLAIM, ""), () -> canSend(action)));
            contentRoot.child(commandHint(admin ? ClaimMenuText.HINT_ADMIN_REMOVE_CMD : ClaimMenuText.HINT_UNCLAIM_CMD));
        } else if (v.status() != ClaimMenuView.Status.UNKNOWN) {
            contentRoot.child(paragraph(v.status() == ClaimMenuView.Status.ADMIN
                    ? ClaimMenuText.HINT_ADMIN : ClaimMenuText.ACTION_DENIED, SECONDARY));
        }
        if (v.status() != ClaimMenuView.Status.UNKNOWN) {
            contentRoot.child(paragraph(ClaimMenuText.CLAIM_SLOT + ": " + ClaimMenuText.claimSlot(v.ownedClaimCount(), 1)
                    + " " + ClaimMenuText.FREE_CHUNKS, SECONDARY));
        }
    }

    private void buildAccess() {
        ClaimMenuView v = view();
        contentRoot.child(new ScaledTextComponent(Component.literal(ClaimMenuText.TRUSTED), 1.5f, INK));
        spacer(5);
        if (v.status() == ClaimMenuView.Status.UNKNOWN) {
            contentRoot.child(paragraph(ClaimMenuText.TRUSTED_WAITING, SECONDARY));
            return;
        }
        if (!v.canReadTrusted()) {
            contentRoot.child(paragraph(ClaimMenuText.TRUSTED_OWNER_ONLY, SECONDARY));
            return;
        }
        if (allowed(MenuAction.TRUST)) {
            contentRoot.child(wrapButton("add", Math.min(bodyWidth(), 150), ClaimMenuText.ADD_PLAYER, Tone.PRIMARY,
                    () -> openForm(Form.TRUST, ""), () -> canSend(MenuAction.TRUST)));
            contentRoot.child(commandHint(ClaimMenuText.TRUST_COMMAND_HINT));
        }
        if (allowed(MenuAction.UNTRUST) && !v.trusted().isEmpty()) {
            contentRoot.child(commandHint(ClaimMenuText.HINT_UNTRUST_CMD));
        }
        if (v.trusted().isEmpty()) {
            contentRoot.child(paragraph(ClaimMenuText.NO_TRUSTED, SECONDARY));
            return;
        }
        int pageSize = layout.trustedPageSize();
        int pages = (v.trusted().size() + pageSize - 1) / pageSize;
        trustedPage = Math.min(trustedPage, pages - 1);
        int start = trustedPage * pageSize;
        spacer(4);
        for (int i = start; i < Math.min(start + pageSize, v.trusted().size()); i++) {
            ClaimMenuView.TrustedEntry entry = v.trusted().get(i);
            FlowLayout row = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
            row.gap(8);
            FlowLayout identity = Containers.verticalFlow(Sizing.expand(), Sizing.content());
            identity.gap(1);
            identity.child(paragraph(entry.name(), INK));
            identity.child(paragraph(entry.online() ? ClaimMenuText.ONLINE : ClaimMenuText.OFFLINE, SECONDARY));
            identity.child(badges(entry.scopes()));
            row.child(identity);
            if (allowed(MenuAction.UNTRUST)) {
                VanillaButton revoke = new VanillaButton("revoke-" + entry.playerId(), 0, 0, 88, BUTTON_HEIGHT,
                        ClaimMenuText.REVOKE, Tone.NORMAL,
                        () -> openForm(Form.UNTRUST, entry.playerId().toString()));
                revoke.narration = Component.literal(ClaimMenuText.REVOKE + ": " + entry.name() + ". " + scopes(entry.scopes()));
                revoke.setTooltip(Tooltip.create(Component.literal(entry.name() + "\n" + entry.playerId())));
                addContent(revoke, () -> canSend(MenuAction.UNTRUST));
                row.child(Components.wrapVanillaWidget(revoke));
            }
            contentRoot.child(row);
            spacer(6);
        }
        if (pages > 1) {
            int buttonWidth = Math.min(100, (bodyWidth() - 56) / 2);
            FlowLayout nav = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
            nav.gap(8);
            nav.verticalAlignment(VerticalAlignment.CENTER);
            nav.child(wrapButton("previous", buttonWidth, ClaimMenuText.PREVIOUS, Tone.NORMAL,
                    () -> changeTrustedPage(-1), () -> trustedPage > 0 && !state.pending()));
            nav.child(wrapButton("next", buttonWidth, ClaimMenuText.NEXT, Tone.NORMAL,
                    () -> changeTrustedPage(1), () -> trustedPage + 1 < pages && !state.pending()));
            LabelComponent counter = Components.label(Component.literal((trustedPage + 1) + " / " + pages));
            counter.color(Color.ofArgb(SECONDARY));
            counter.horizontalSizing(Sizing.expand());
            counter.verticalTextAlignment(VerticalAlignment.CENTER);
            nav.child(counter);
            contentRoot.child(nav);
        }
    }

    private void buildForm() {
        Form form = state.form();
        if (form == Form.UNCLAIM || form == Form.REMOVE_ADMIN) {
            contentRoot.child(new ScaledTextComponent(Component.literal(form == Form.REMOVE_ADMIN
                    ? ClaimMenuText.CONFIRM_ADMIN : ClaimMenuText.CONFIRM_UNCLAIM), 1.5f, INK));
            spacer(6);
            contentRoot.child(paragraph(ClaimMenuText.coordinates(view()) + " / " + currentDimension(), SECONDARY));
            spacer(4);
            contentRoot.child(paragraph(ClaimMenuText.CONFIRM_DETAIL, INK));
            spacer(10);
            int half = (bodyWidth() - 8) / 2;
            FlowLayout row = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
            row.gap(8);
            row.child(wrapButton("cancel", half, ClaimMenuText.CANCEL, Tone.NORMAL,
                    this::cancelForm, () -> !state.pending()));
            MenuAction action = formAction();
            row.child(wrapButton("confirm", bodyWidth() - half - 8,
                    form == Form.REMOVE_ADMIN ? ClaimMenuText.REMOVE_ADMIN : ClaimMenuText.UNCLAIM,
                    Tone.DANGER, () -> send(action, "", 0), () -> canSend(action)));
            contentRoot.child(row);
            contentRoot.child(commandHint(form == Form.REMOVE_ADMIN
                    ? ClaimMenuText.HINT_ADMIN_REMOVE_CMD : ClaimMenuText.HINT_UNCLAIM_CMD));
            return;
        }

        boolean trust = form == Form.TRUST;
        contentRoot.child(new ScaledTextComponent(Component.literal(trust
                ? ClaimMenuText.ADD_PLAYER : ClaimMenuText.REVOKE), 1.5f, INK));
        spacer(5);
        if (trust) {
            contentRoot.child(paragraph(ClaimMenuText.USERNAME, SECONDARY));
            UsernameBox field = new UsernameBox(0, 0, bodyWidth());
            field.setMaxLength(16);
            field.setFilter(value -> value.matches("[A-Za-z0-9_]*"));
            field.setValue(state.target());
            field.setResponder(value -> { state.target(value); syncWidgets(); });
            addContent(field, () -> canSend(MenuAction.TRUST));
            contentRoot.child(Components.wrapVanillaWidget(field));
            contentRoot.child(wrapButton("pick-player", Math.min(bodyWidth(), 150), PanelText.PICKER_OPEN,
                    Tone.NORMAL, () -> openPlayerPicker(true), () -> canSend(MenuAction.TRUST)));
        } else {
            ClaimMenuView.TrustedEntry entry = selectedEntry();
            contentRoot.child(paragraph(entry == null ? ClaimMenuText.TARGET_GONE : entry.name(), INK));
            if (entry != null) contentRoot.child(badges(entry.scopes()));
        }
        spacer(6);
        contentRoot.child(paragraph(ClaimMenuText.SCOPE_HELP, SECONDARY));
        spacer(6);
        FlowLayout scopes = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
        scopes.gap(6);
        for (TrustedPermission permission : TrustedPermission.values()) {
            int bit = 1 << permission.ordinal();
            String label = scopeChoice(permission);
            int buttonWidth = font.width("[x] " + permission.token()) + 14;
            VanillaButton scope = new VanillaButton("scope-" + permission.token(), 0, 0, buttonWidth, BUTTON_HEIGHT,
                    label, Tone.NORMAL, () -> { state.toggleScope(bit); refresh(false); });
            scope.narration = Component.literal(permission.token() + ": "
                    + ((state.scopeMask() & bit) != 0 ? ClaimMenuText.SELECTED : ClaimMenuText.NOT_SELECTED));
            addContent(scope, () -> canSend(formAction()));
            scopes.child(Components.wrapVanillaWidget(scope));
        }
        contentRoot.child(scopes);
        spacer(6);
        if (trust) {
            contentRoot.child(wrapButton("save", Math.min(bodyWidth(), 160), ClaimMenuText.SAVE_TRUST, Tone.PRIMARY,
                    () -> send(MenuAction.TRUST, state.target(), state.scopeMask()),
                    () -> canSend(MenuAction.TRUST) && state.target().matches("[A-Za-z0-9_]{1,16}") && state.scopeMask() != 0));
        } else {
            contentRoot.child(wrapButton("revoke-selected", Math.min(bodyWidth(), 174),
                    ClaimMenuText.REVOKE_SELECTED, Tone.PRIMARY,
                    () -> send(MenuAction.UNTRUST, state.target(), state.scopeMask()),
                    () -> canSend(MenuAction.UNTRUST) && selectedEntry() != null && state.scopeMask() != 0));
            contentRoot.child(wrapButton("revoke-all", Math.min(bodyWidth(), 174), ClaimMenuText.REVOKE_ALL, Tone.DANGER,
                    () -> send(MenuAction.UNTRUST, state.target(), 0),
                    () -> canSend(MenuAction.UNTRUST) && selectedEntry() != null));
        }
        contentRoot.child(wrapButton("cancel", 90, ClaimMenuText.CANCEL, Tone.NORMAL,
                this::cancelForm, () -> !state.pending()));
        contentRoot.child(commandHint(trust ? ClaimMenuText.TRUST_COMMAND_HINT : ClaimMenuText.HINT_UNTRUST_CMD));
    }

    private void send(MenuAction action, String target, int mask) {
        if (observeLocation()) refresh(true);
        if (!canSend(action)) return;
        if (action == MenuAction.TRUST && !target.matches("[A-Za-z0-9_]{1,16}")) {
            feedback = ClaimMenuText.NAME_REQUIRED;
            feedbackFailure = true;
            refresh(false);
            return;
        }
        if (action == MenuAction.UNTRUST && selectedEntry() == null) return;
        long request = state.beginRequest(now());
        if (request == 0) return;
        feedback = "";
        MenuActionRequest payload = new MenuActionRequest(ClaimMenuProtocol.ACTION_VERSION, menuId(), snapshot.revision(),
                request, snapshot.dimension(), snapshot.chunkX(), snapshot.chunkZ(), action, target, mask);
        if (!ClaimMenuClient.send(payload)) {
            state.acceptResult(menuId(), request, false);
            feedback = ClaimMenuText.UNAVAILABLE;
            feedbackFailure = true;
        }
        refresh(false);
        triggerImmediateNarration(false);
    }

    private void openForm(Form form, String target) {
        if (observeLocation()) refresh(true);
        if (!state.canMutate()) return;
        state.openForm(form, target);
        feedback = "";
        refresh(true);
        String preferred = form == Form.TRUST ? "username" : "cancel";
        allWidgets().stream().filter(w -> preferred.equals(focusId(w))).findFirst().ifPresent(w -> {
            setFocused(w);
            reveal(w);
        });
        triggerImmediateNarration(false);
    }

    // A result belongs to the screen it answered; moving to another view clears it so it is not read as new.
    private void cancelForm() { state.clearForm(); feedback = ""; refresh(true); }

    private void select(PanelPage next) {
        if (state.pending()) return;
        state.clearForm();
        panelPages.leavePage();
        if (next != page) feedback = "";
        page = next;
        refresh(true);
    }

    private void changeTrustedPage(int delta) { trustedPage += delta; refresh(true); }

    private boolean observeLocation() {
        boolean changed = state.observeLocation(liveLocation());
        if (changed && !page.isPanel()) feedback = "";
        return changed;
    }

    private Location liveLocation() {
        if (minecraft.player == null || minecraft.level == null) return null;
        var key = ClaimKeys.at(minecraft.player);
        return new Location(ClaimKeys.dimensionOf(minecraft.level), key.chunkX(), key.chunkZ());
    }

    private static Location location(ClaimMenuPayload value) { return new Location(value.dimension(), value.chunkX(), value.chunkZ()); }

    private ClaimMenuView view() {
        Location live = liveLocation();
        if (!state.stale() && location(snapshot).equals(live)) return snapshot.view();
        return ClaimMenuView.unknown(live == null ? snapshot.chunkX() : live.chunkX(), live == null ? snapshot.chunkZ() : live.chunkZ());
    }

    private String currentDimension() {
        Location live = liveLocation();
        return ClaimMenuText.dimension(live == null ? snapshot.dimension() : live.dimension());
    }

    private boolean allowed(MenuAction action) { return view().allowedActions().contains(action); }
    private boolean canSend(MenuAction action) { return state.canMutate() && allowed(action) && ClaimMenuClient.canSendActions(); }

    private MenuAction formAction() {
        return switch (state.form()) {
            case TRUST -> MenuAction.TRUST;
            case UNTRUST -> MenuAction.UNTRUST;
            case REMOVE_ADMIN -> MenuAction.REMOVE_ADMIN;
            default -> MenuAction.UNCLAIM;
        };
    }

    private ClaimMenuView.TrustedEntry selectedEntry() {
        return view().trusted().stream().filter(e -> e.playerId().toString().equals(state.target())).findFirst().orElse(null);
    }

    private String statusMessage() {
        if (state.stale()) return ClaimMenuText.STALE;
        if (state.pending()) return state.timedOut() ? "" : ClaimMenuText.PENDING;
        if (state.awaitingSnapshot()) return ClaimMenuText.AWAITING_SNAPSHOT;
        ClaimMenuView v = view();
        if (v.status() == ClaimMenuView.Status.UNKNOWN) {
            return ClaimMenuText.result(v.readinessReason()).orElse(ClaimMenuText.WAIT);
        }
        if (!v.allowedActions().isEmpty() && !ClaimMenuClient.canSendActions()) return ClaimMenuText.UNAVAILABLE;
        return "";
    }

    private static String resultText(MenuActionResultPayload result) {
        String key = result.messageKey();
        if (MessageText.keys().contains(key)) {
            return ClaimMenuText.result(key, result.arguments().toArray()).orElse(ClaimMenuText.RESULT_UNKNOWN);
        }
        return switch (key) {
            case MenuActionResultPayload.INVALID_REQUEST -> ClaimMenuText.INVALID_REQUEST;
            case MenuActionResultPayload.STALE_MENU -> ClaimMenuText.STALE_REQUEST;
            case MenuActionResultPayload.PENDING -> ClaimMenuText.SERVER_PENDING;
            case MenuActionResultPayload.RATE_LIMITED -> ClaimMenuText.RATE_LIMITED;
            default -> ClaimMenuText.RESULT_UNKNOWN;
        };
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        if (observeLocation()) refresh(true);
        g.fill(0, 0, width, height, 0x90000000);
        Rect panel = layout.panel();
        // A single 140 ms panel reveal establishes the overlay; content and navigation never stagger or loop.
        float progress = Math.min(1f, (System.nanoTime() - openedAt) / 140_000_000f);
        int offset = drawnOffset = Math.round((1 - progress) * 5);
        g.pose().pushPose();
        g.pose().translate(0, offset, 0);
        g.enableScissor(panel.x(), panel.y(), panel.right(), panel.bottom());
        drawBook(g);
        Rect body = layout.body();
        g.drawString(font, ClaimMenuText.TITLE, body.x() + 8, body.y() + 3, COVER_TEXT, false);
        // Page headings: the running head on the content page, and the player's page on the left. The space was
        // reserved by the layout, so leaving it blank read as a page that had failed to load.
        g.drawString(font, label(page), layout.rightPage().x() + 12, layout.rightPage().y() + 7, SECONDARY, false);
        if (layout.showsTwoPages()) {
            g.drawString(font, ClaimMenuText.SIDEBAR_PLAYER, layout.leftPage().x() + 12,
                    layout.leftPage().y() + 7, SECONDARY, false);
        }
        if (page.isPanel()) {
            if (!PanelClient.supported()) {
                // An older server: say so instead of sending a payload it would close the connection over.
                panelPages.message(g, font, layout, PanelText.UNSUPPORTED, DANGER);
            } else {
                panelPages.draw(g, font, layout, PanelClient.snapshot(page), mouseX, mouseY - offset);
                if (panelPages.formOpen()) drawPanelFormBackdrop(g);
            }
        } else {
            drawContent(g, mouseX, mouseY - offset, delta);
        }
        drawStrip(g);
        String footer = layout.panel().width() >= 420
                ? ClaimMenuText.FOOTER_WIDE : ClaimMenuText.FOOTER_COMPACT;
        g.drawString(font, trim(footer, layout.footer().width()), layout.footer().x(), layout.footer().y(), COVER_MUTED, false);
        // Chrome last, so the bookmarks and an open text field sit above whatever the page drew.
        for (AbstractWidget widget : chrome) widget.render(g, mouseX, mouseY - offset, delta);
        drawPortrait(g, mouseX, mouseY - offset);
        if (pickerOpen) drawPlayerPicker(g, mouseX, mouseY - offset);
        g.disableScissor();
        g.pose().popPose();
    }

    /** The leather cover, its two parchment pages and the spine between them. */
    private void drawBook(GuiGraphics g) {
        Rect body = layout.body();
        g.fill(body.x(), body.y(), body.right(), body.bottom(), COVER);
        border(g, body.x(), body.y(), body.width(), body.height(), INK);
        g.fill(body.x() + 1, body.y() + 1, body.right() - 1, body.y() + 2, COVER_MUTED);
        if (layout.showsTwoPages()) {
            drawPage(g, layout.leftPage());
            g.fill(layout.spine().x(), layout.spine().y(), layout.spine().right(), layout.spine().bottom(), SPINE);
        }
        drawPage(g, layout.rightPage());
    }

    private static void drawPage(GuiGraphics g, Rect page) {
        if (page.width() <= 0) return;
        g.fill(page.x(), page.y(), page.right(), page.bottom(), PANEL);
        border(g, page.x(), page.y(), page.width(), page.height(), BORDER);
    }

    /** The panel behind an open text field, with its label and the two keys that end it. */
    private void drawPanelFormBackdrop(GuiGraphics g) {
        Rect content = layout.content();
        int width = Math.min(240, content.width() - 16);
        int height = 20;
        int x = content.x() + (content.width() - width) / 2;
        int y = content.y() + content.height() / 2 - height / 2;
        g.fill(content.x(), content.y(), content.right(), content.bottom(), 0xB0D0D1C9);
        g.fill(x - 4, y - 20, x + width + 4, y + height + 40, PANEL);
        border(g, x - 4, y - 20, width + 8, height + 60, BORDER);
        g.drawString(font, trim(panelPages.formLabel(), width), x, y - 15, INK, false);
        if (panelPages.formPicksPlayer()) {
            Rect pick = panelFormPickButton();
            g.fill(pick.x(), pick.y(), pick.right(), pick.bottom(), INSET);
            border(g, pick.x(), pick.y(), pick.width(), pick.height(), BORDER);
            g.drawString(font, PanelText.PICKER_OPEN,
                    pick.x() + (pick.width() - font.width(PanelText.PICKER_OPEN)) / 2, pick.y() + 5, INK, false);
            g.drawString(font, PanelText.PICKER_HINT, x, y + height + 24, SECONDARY, false);
        }
        g.drawString(font, PanelText.FORM_HINT, x, y + height + (panelPages.formPicksPlayer() ? 34 : 26),
                SECONDARY, false);
    }

    /**
     * The fixed message strip. A result, a refusal and the sync state all land here, so nothing a player reads ever
     * pushes the page they are looking at.
     */
    private void drawStrip(GuiGraphics g) {
        Rect strip = layout.strip();
        g.fill(strip.x(), strip.y(), strip.right(), strip.bottom(), INSET);
        border(g, strip.x(), strip.y(), strip.width(), strip.height(), BORDER);
        String message = !feedback.isEmpty() ? feedback : statusMessage();
        int colour = !feedback.isEmpty() && feedbackFailure ? DANGER : INK;
        if (message.isEmpty()) message = ClaimMenuText.FOOT_SELECT;
        int y = strip.y() + 3;
        for (FormattedCharSequence line : font.split(Component.literal(message), strip.width() - 8)) {
            if (y + font.lineHeight > strip.bottom() - 1) break;
            g.drawString(font, line, strip.x() + 4, y, colour, false);
            y += font.lineHeight + 1;
        }
    }

    private void drawPortrait(GuiGraphics g, int mouseX, int mouseY) {
        if (!layout.showsPortrait()) return;
        Rect r = layout.portrait();
        g.fill(r.x(), r.y(), r.right(), r.bottom(), PORTRAIT);
        if (!modelFailed && minecraft.player != null) {
            try {
                // The card is short, so the model gets its own box above the name and a scale taken from that box.
                // A scale derived from the whole card height was two pixels here, which is why the figure vanished.
                int boxTop = r.y() + 2;
                int boxBottom = r.bottom() - 15;
                int boxHeight = Math.max(8, boxBottom - boxTop);
                int scale = Math.max(6, Math.min(r.width() / 2, (int) (boxHeight * 0.43f)));
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, r.x() + 4, boxTop, r.right() - 4, boxBottom,
                        scale, 0.0625f, mouseX, mouseY, minecraft.player);
            } catch (RuntimeException failure) {
                modelFailed = true;
                LoggerFactory.getLogger("nusacore").warn("Unable to render menu player portrait", failure);
            }
        }
        if (modelFailed) {
            int y = r.y() + 12;
            for (FormattedCharSequence line : font.split(Component.literal(ClaimMenuText.MODEL_UNAVAILABLE), r.width() - 12)) {
                g.drawString(font, line, r.x() + 6, y, ACCENT_TEXT, false);
                y += font.lineHeight + 2;
            }
        }
        if (minecraft.player != null) {
            String name = trim(minecraft.player.getGameProfile().getName(), r.width() - 12);
            g.drawString(font, name, r.x() + (r.width() - font.width(name)) / 2, r.bottom() - 16, ACCENT_TEXT, false);
        }
    }

    private void drawContent(GuiGraphics g, int mouseX, int mouseY, float delta) {
        Rect r = layout.content();
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        if (content != null) content.render(g, mouseX, mouseY, delta);
        g.disableScissor();
        int limit = layout.scrollLimit(contentHeight);
        if (limit > 0) {
            int thumb = Math.max(12, r.height() * r.height() / contentHeight);
            int top = r.y() + (r.height() - thumb) * scroll / limit;
            g.fill(r.right() - 2, r.y(), r.right(), r.bottom(), INSET);
            g.fill(r.right() - 2, top, r.right(), top + thumb, BORDER);
        }
    }

    @Override public boolean keyPressed(int key, int scancode, int modifiers) {
        if (pickerOpen) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                closePlayerPicker();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                List<PickerEntry> matches = pickerMatches();
                if (!matches.isEmpty()) applyPick(matches.getFirst());
                return true;
            }
            // Tab must not walk back into the page behind the picker; only the search field takes keys.
            if (key == GLFW.GLFW_KEY_TAB) return true;
            return super.keyPressed(key, scancode, modifiers);
        }
        if (panelPages.formOpen()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                confirmPanelForm();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                panelPages.closeForm();
                refresh(true);
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && state.form() != Form.NONE && !state.pending()) {
            cancelForm();
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            // Include scrolled-out widgets in the focus order, then reveal the focused control at full font size.
            List<AbstractWidget> widgets = allWidgets().stream().filter(w -> w.active).toList();
            if (widgets.isEmpty()) return true;
            int index = widgets.indexOf(getFocused());
            boolean shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
            int next = index < 0 ? (shift ? widgets.size() - 1 : 0)
                    : Math.floorMod(index + (shift ? -1 : 1), widgets.size());
            setFocused(widgets.get(next));
            reveal(widgets.get(next));
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_DOWN || key == GLFW.GLFW_KEY_PAGE_UP) {
            scrollBy((key == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (layout.content().height() - 20));
            return true;
        }
        return super.keyPressed(key, scancode, modifiers);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (observeLocation()) refresh(true);
        syncWidgets();
        mouseY -= drawnOffset;
        if (pickerOpen) return pickerClick(mouseX, mouseY, button);
        if (panelPages.formOpen() && panelPages.formPicksPlayer() && button == 0
                && panelFormPickButton().contains(mouseX, mouseY)) {
            openPlayerPicker(false);
            return true;
        }
        for (AbstractWidget widget : List.copyOf(chrome)) if (widget.mouseClicked(mouseX, mouseY, button)) {
            if (children().contains(widget)) setFocused(widget);
            return true;
        }
        if (page.isPanel()) {
            // A panel page draws itself, so its clicks are hit-tested against what was drawn, not recomputed.
            boolean handled = button == 0 && panelPages.click(mouseX, mouseY);
            if (handled && panelPages.formOpen()) refresh(false);
            return handled || layout.panel().contains(mouseX, mouseY);
        }
        if (layout.content().contains(mouseX, mouseY) && content != null) {
            if (!content.mouseClicked(mouseX, mouseY, button)) return false;
            // owo forwards the click; the Screen still owns focus, so find the widget the click landed on.
            double localX = mouseX - content.x();
            double localY = mouseY - content.y();
            for (ContentWidget item : contentWidgets) {
                AbstractWidget widget = item.widget;
                if (localX >= widget.getX() && localX < widget.getRight()
                        && localY >= widget.getY() && localY < widget.getBottom()) {
                    if (children().contains(widget)) {
                        setFocused(widget);
                        setDragging(widget instanceof EditBox);
                    }
                    break;
                }
            }
            return true;
        }
        return false;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (pickerOpen) return true;
        if (layout.content().contains(x, y)) {
            scrollBy((int) Math.round(-vertical * 24));
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private void scrollBy(int amount) {
        scroll = Math.max(0, Math.min(layout.scrollLimit(contentHeight), scroll + amount));
        syncWidgets();
    }

    private void revealFeedback() {
        // Feedback lives in the strip now, so there is nothing to scroll to. Kept as a no-op name for the call sites
        // that still say "make the answer visible"; the strip is always visible.
    }

    private void reveal(AbstractWidget widget) {
        for (ContentWidget item : contentWidgets) if (item.widget == widget) {
            scroll = layout.reveal(scroll, widget.getY() - 2, widget.getY() + widget.getHeight() + 2, contentHeight);
            syncWidgets();
            break;
        }
    }

    private void syncWidgets() {
        if (layout == null || content == null) return;
        for (AbstractWidget widget : chrome) if (widget instanceof VanillaButton b && !b.id.equals("close")) b.active = !state.pending();
        for (ContentWidget item : contentWidgets) {
            item.widget.active = item.enabled.getAsBoolean();
            if (item.widget instanceof EditBox field) field.setEditable(item.widget.active);
        }
        // The scroll offset moves the whole viewport rather than each widget, so a wrapped widget's own y stays the
        // content coordinate that reveal and the scroll limit are expressed in.
        content.moveAndResize(layout.content().x(), layout.content().y() - scroll,
                layout.content().width(), layout.content().height());
    }

    private VanillaButton addChrome(String id, Rect rect, String label, Tone tone, Runnable action) {
        VanillaButton widget = new VanillaButton(id, rect.x(), rect.y(), rect.width(), rect.height(), label, tone, action);
        chrome.add(addWidget(widget));
        return widget;
    }

    /** Builds a content button and mounts it in the tree; the wrapper reports its position back to the widget. */
    private io.wispforest.owo.ui.core.Component wrapButton(String id, int width, String label, Tone tone,
            Runnable action, BooleanSupplier enabled) {
        VanillaButton widget = new VanillaButton(id, 0, 0, width, BUTTON_HEIGHT, label, tone, action);
        addContent(widget, enabled);
        return Components.wrapVanillaWidget(widget);
    }

    private void addContent(AbstractWidget widget, BooleanSupplier enabled) {
        contentWidgets.add(new ContentWidget(widget, enabled));
    }

    private List<AbstractWidget> allWidgets() {
        List<AbstractWidget> widgets = new ArrayList<>(chrome);
        for (ContentWidget item : contentWidgets) widgets.add(item.widget);
        return widgets;
    }

    private static String focusId(GuiEventListener listener) {
        if (listener instanceof VanillaButton button) return button.id;
        if (listener instanceof UsernameBox) return "username";
        if (listener instanceof EditBox) return "panel-form";
        return "";
    }

    private int bodyWidth() { return layout.content().width() - 8; }

    private void spacer(int height) { contentRoot.child(Components.spacer(height)); }

    private LabelComponent paragraph(String value, int color) {
        LabelComponent label = Components.label(Component.literal(value));
        label.color(Color.ofArgb(color));
        label.horizontalSizing(Sizing.fill(100));
        label.maxWidth(bodyWidth());
        label.lineSpacing(3);
        return label;
    }

    private LabelComponent commandHint(String command) {
        return paragraph(ClaimMenuText.COMMAND_HINT + command, SECONDARY);
    }

    private FlowLayout keyValue(String key, String value) {
        FlowLayout column = Containers.verticalFlow(Sizing.expand(), Sizing.content());
        column.gap(1);
        column.child(paragraph(key, SECONDARY));
        column.child(paragraph(value, INK));
        return column;
    }

    private FlowLayout badges(Set<TrustedPermission> permissions) {
        FlowLayout row = Containers.horizontalFlow(Sizing.fill(100), Sizing.content());
        row.gap(4);
        for (TrustedPermission permission : TrustedPermission.values()) {
            if (!permissions.contains(permission)) continue;
            FlowLayout plate = Containers.horizontalFlow(Sizing.content(), Sizing.fixed(14));
            plate.surface(HudSurfaces.INSET_BAR);
            plate.padding(Insets.horizontal(5));
            plate.verticalAlignment(VerticalAlignment.CENTER);
            LabelComponent label = Components.label(Component.literal(permission.token()));
            label.color(Color.ofArgb(INK));
            plate.child(label);
            row.child(plate);
        }
        return row;
    }

    private String scopeChoice(TrustedPermission permission) {
        return ((state.scopeMask() & (1 << permission.ordinal())) != 0 ? "[x] " : "[ ] ") + permission.token();
    }

    private static String scopes(Set<TrustedPermission> permissions) {
        return java.util.Arrays.stream(TrustedPermission.values()).filter(permissions::contains)
                .map(TrustedPermission::token).collect(java.util.stream.Collectors.joining(", "));
    }

    private String trim(String value, int width) {
        return font.width(value) <= width ? value : font.plainSubstrByWidth(value, Math.max(0, width - font.width("..."))) + "...";
    }

    private static String date(long epoch) {
        if (epoch <= 0) return ClaimMenuText.NOT_AVAILABLE;
        try { return DATE.format(Instant.ofEpochSecond(epoch).atZone(ZoneOffset.UTC)); }
        catch (DateTimeException invalid) { return ClaimMenuText.NOT_AVAILABLE; }
    }

    private static String owner(ClaimMenuView view) {
        if (view.status() == ClaimMenuView.Status.ADMIN) return ClaimMenuText.ADMIN;
        return view.owner().isEmpty() ? ClaimMenuText.NO_OWNER : view.owner();
    }

    private static long now() { return System.nanoTime() / 1_000_000L; }

    /** Page icons drawn on the bookmarks. Only pages the rail shows need one. */
    private static ResourceLocation iconFor(PanelPage page) {
        return switch (page) {
            case CLAIMS -> ICON_LAND;
            case GUILD -> ICON_GUILD;
            case QUEST -> ICON_QUEST;
            case CONTRACTS -> ICON_QUEST;
            default -> ICON_LAND;
        };
    }

    private static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath("nusacore", "textures/gui/book/" + name + ".png");
    }

    private static void border(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private final class VanillaButton extends AbstractButton {
        private final String id;
        private final Tone tone;
        private final Runnable action;
        private Component narration;
        private ResourceLocation icon;
        private boolean bookmark;

        private VanillaButton(String id, int x, int y, int w, int h, String label, Tone tone, Runnable action) {
            super(x, y, w, h, Component.literal(label));
            this.id = id;
            this.tone = tone;
            this.action = action;
            if (font.width(label) > w - 10) setTooltip(Tooltip.create(Component.literal(label)));
        }

        /** Draws this control as a bookmark: an icon over the label, both centred in a narrow slot. */
        private VanillaButton asBookmark(ResourceLocation icon) {
            this.bookmark = true;
            this.icon = icon;
            return this;
        }

        @Override public void onPress() { if (active) action.run(); }

        @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            if (!bookmark) {
                boolean primary = tone == Tone.PRIMARY && active;
                int surface = primary ? ACCENT : (isHoveredOrFocused() && active ? HIGHLIGHT : tone == Tone.SELECTED || !active ? INSET : PANEL);
                int ink = primary ? ACCENT_TEXT : tone == Tone.DANGER && active ? DANGER : INK;
                g.fill(getX(), getY(), getRight(), getBottom(), surface);
                border(g, getX(), getY(), width, height, BORDER);
                if (isFocused()) {
                    border(g, getX() + 2, getY() + 2, width - 4, height - 4, primary ? ACCENT_TEXT : INK);
                } else if (active && tone != Tone.SELECTED) {
                    g.fill(getX() + 1, getY() + 1, getRight() - 1, getY() + 2, primary ? ACCENT : HIGHLIGHT);
                }
                String label = trim(getMessage().getString(), width - 10);
                g.drawString(font, label, getX() + (width - font.width(label)) / 2, getY() + (height - font.lineHeight) / 2, ink, false);
                return;
            }
            // Bookmark: a leather tab on the edge of the cover. The selected page gets the parchment tone and an ink
            // stripe, so the reader sees which page the book is open at without reading a label.
            boolean selected = tone == Tone.SELECTED;
            int surface = selected ? PANEL : (isHoveredOrFocused() && active ? HIGHLIGHT : TAB_IDLE);
            int ink = selected ? INK : TAB_IDLE_INK;
            g.fill(getX(), getY(), getRight(), getBottom(), surface);
            border(g, getX(), getY(), width, height, BORDER);
            if (selected) g.fill(getX() + 1, getY() + 2, getX() + 3, getBottom() - 2, INK);
            if (isFocused()) border(g, getX() + 2, getY() + 2, width - 4, height - 4, INK);
            // Bookmark slots are taller than their contents once there are only a few pages, so the icon-and-label
            // block is centred rather than pinned to the top, which read as a second tab hanging off the first.
            int iconSize = 16;
            String label = trim(getMessage().getString(), width - 4);
            boolean showIcon = icon != null && height >= iconSize + 4;
            boolean showLabel = height >= (showIcon ? iconSize + font.lineHeight + 2 : font.lineHeight);
            int blockHeight = (showIcon ? iconSize + 1 : 0) + (showLabel ? font.lineHeight : 0);
            int y = getY() + Math.max(2, (height - blockHeight) / 2);
            if (showIcon) {
                g.blit(icon, getX() + (width - iconSize) / 2, y, 0, 0, iconSize, iconSize, iconSize, iconSize);
                y += iconSize + 1;
            }
            if (showLabel) {
                g.drawString(font, label, getX() + (width - font.width(label)) / 2, y, ink, false);
            }
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
        @Override protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
            return narration == null ? super.createNarrationMessage() : narration.copy();
        }
    }

    private final class UsernameBox extends EditBox {
        private UsernameBox(int x, int y, int width) {
            super(ClaimMenuScreen.this.font, x, y, width, BUTTON_HEIGHT, Component.literal(ClaimMenuText.USERNAME));
            setTextColor(INK);
            setTextColorUneditable(INK);
            setBordered(false);
            setHint(Component.literal(ClaimMenuText.USERNAME_HINT).withStyle(style -> style.withColor(SECONDARY & 0xFFFFFF)));
        }

        @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            g.fill(getX(), getY(), getRight(), getBottom(), active ? HIGHLIGHT : INSET);
            border(g, getX(), getY(), width, height, BORDER);
            if (isFocused()) border(g, getX() + 1, getY() + 1, width - 2, height - 2, INK);
            g.enableScissor(getX() + 3, getY() + 3, getRight() - 3, getBottom() - 3);
            g.pose().pushPose();
            g.pose().translate(4, 6, 0);
            super.renderWidget(g, mouseX - 4, mouseY - 6, delta);
            g.pose().popPose();
            g.disableScissor();
        }

        @Override public void onClick(double mouseX, double mouseY) {
            super.onClick(mouseX - 4, mouseY - 6);
        }

        @Override protected void onDrag(double mouseX, double mouseY, double dx, double dy) {
            super.onDrag(mouseX - 4, mouseY - 6, dx, dy);
        }

        @Override public int getInnerWidth() { return Math.max(1, width - 10); }
    }
}
