package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.MenuAction;
import com.dave.nusacore.core.claim.TrustedPermission;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.ui.MenuInteractionState;
import com.dave.nusacore.core.ui.MenuInteractionState.Form;
import com.dave.nusacore.core.ui.MenuInteractionState.Location;
import com.dave.nusacore.core.ui.MenuLayout;
import com.dave.nusacore.core.ui.MenuLayout.Rect;
import com.dave.nusacore.network.ClaimMenuPayload;
import com.dave.nusacore.network.ClaimMenuProtocol;
import com.dave.nusacore.network.MenuActionRequest;
import com.dave.nusacore.network.MenuActionResultPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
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

import static com.dave.nusacore.client.MenuPalette.*;

/** Native widgets on one stone work surface; the server owns every mutation and displayed land value. */
final class ClaimMenuScreen extends Screen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));
    private static final int BUTTON_HEIGHT = 22;
    private enum Page { LAND, ACCESS }
    private enum Tone { NORMAL, PRIMARY, DANGER, SELECTED }
    private record TextLine(FormattedCharSequence text, int x, int y, int color, float scale) { }
    private record Plate(int x, int y, int width, int height) { }
    private record ContentWidget(AbstractWidget widget, int y, BooleanSupplier enabled) { }

    private ClaimMenuPayload snapshot;
    private final MenuInteractionState state;
    private final long openedAt = System.nanoTime();
    private MenuLayout layout;
    private Page page = Page.LAND;
    private int trustedPage;
    private int scroll;
    private int contentHeight;
    private final List<AbstractWidget> chrome = new ArrayList<>();
    private final List<ContentWidget> contentWidgets = new ArrayList<>();
    private final List<TextLine> lines = new ArrayList<>();
    private final List<Plate> plates = new ArrayList<>();
    private String feedback = "";
    private boolean feedbackFailure;
    private boolean modelFailed;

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
        if (!awaitingResultView && !snapshot.view().equals(value.view())) feedback = "";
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
        if (result.success() && page == Page.ACCESS && !snapshot.view().canReadTrusted()) page = Page.LAND;
        refresh(false);
        revealFeedback();
        triggerImmediateNarration(false);
    }

    @Override protected void init() {
        layout = MenuLayout.at(width, height);
        observeLocation();
        refresh(false);
    }

    @Override public void tick() {
        if (observeLocation()) refresh(true);
        if (state.checkTimeout(now())) {
            feedback = ClaimMenuText.TIMEOUT;
            feedbackFailure = true;
            refresh(false);
            revealFeedback();
            triggerImmediateNarration(false);
        }
        syncWidgets();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { ClaimMenuClient.close(menuId()); }

    @Override public Component getNarrationMessage() {
        ClaimMenuView v = view();
        String details = v.status() == ClaimMenuView.Status.UNKNOWN ? "" : ClaimMenuText.OWNER + ": " + owner(v) + ". ";
        if (v.status() != ClaimMenuView.Status.UNKNOWN && v.status() != ClaimMenuView.Status.WILDERNESS) {
            details += ClaimMenuText.EXPIRY + ": " + ClaimMenuText.EXPIRY_UNSET + ". "
                    + ClaimMenuText.CREATED + ": " + date(v.createdAtEpochSecond()) + ". ";
        }
        String form = switch (state.form()) {
            case UNCLAIM -> ClaimMenuText.CONFIRM_UNCLAIM + " " + ClaimMenuText.CONFIRM_DETAIL;
            case REMOVE_ADMIN -> ClaimMenuText.CONFIRM_ADMIN + " " + ClaimMenuText.CONFIRM_DETAIL;
            case TRUST -> ClaimMenuText.ADD_PLAYER + ". " + ClaimMenuText.SCOPE_HELP;
            case UNTRUST -> ClaimMenuText.REVOKE + ": "
                    + (selectedEntry() == null ? ClaimMenuText.TARGET_GONE : selectedEntry().name());
            default -> "";
        };
        return Component.literal(ClaimMenuText.TITLE + ". " + (page == Page.LAND ? ClaimMenuText.NAV_LAND : ClaimMenuText.NAV_TRUST)
                + ". " + ClaimMenuText.status(v.status()) + ". " + ClaimMenuText.coordinates(v) + ". "
                + currentDimension() + ". " + details + form + ". " + statusMessage() + " " + feedback);
    }

    @Override protected Component getUsageNarration() {
        return Component.translatable("menu.nusacore.narration.navigation");
    }

    private void refresh(boolean resetScroll) {
        if (layout == null) return;
        String focusId = focusId(getFocused());
        clearFocus();
        clearWidgets();
        chrome.clear();
        contentWidgets.clear();
        lines.clear();
        plates.clear();
        if (resetScroll) scroll = 0;
        addChrome("close", layout.close(), ClaimMenuText.CLOSE, Tone.NORMAL, this::onClose);
        addChrome("land", layout.tab(0), ClaimMenuText.NAV_LAND,
                page == Page.LAND ? Tone.SELECTED : Tone.NORMAL, () -> select(Page.LAND));
        addChrome("access", layout.tab(1), ClaimMenuText.NAV_TRUST,
                page == Page.ACCESS ? Tone.SELECTED : Tone.NORMAL, () -> select(Page.ACCESS));

        int bottom;
        if (state.form() != Form.NONE) bottom = buildForm();
        else if (page == Page.LAND) bottom = buildLand();
        else bottom = buildAccess();
        String status = statusMessage();
        if (!status.isEmpty()) bottom = paragraph(status, bottom + 10, SECONDARY);
        if (!feedback.isEmpty()) bottom = paragraph(feedback, bottom + 8, feedbackFailure ? DANGER : INK);
        contentHeight = bottom + 6;
        scroll = Math.min(scroll, layout.scrollLimit(contentHeight));
        syncWidgets();
        AbstractWidget focus = allWidgets().stream().filter(w -> focusId.equals(focusId(w)) && w.active).findFirst().orElse(null);
        if (focus != null) {
            setFocused(focus);
            reveal(focus);
        }
    }

    private int buildLand() {
        ClaimMenuView v = view();
        int y = heading(ClaimMenuText.status(v.status()), 0);
        y = paragraph(ClaimMenuText.coordinates(v) + "  /  " + currentDimension(), y + 8, SECONDARY);
        if (v.status() == ClaimMenuView.Status.UNKNOWN) return y;
        y += 14;
        int half = (bodyWidth() - 16) / 2;
        int ownerHeight = keyValue(ClaimMenuText.OWNER, owner(v), 0, y, half);
        int expiryHeight = v.status() == ClaimMenuView.Status.WILDERNESS ? 0
                : keyValue(ClaimMenuText.EXPIRY, ClaimMenuText.EXPIRY_UNSET, half + 16, y, half);
        y += Math.max(ownerHeight, expiryHeight) + 10;
        if (v.status() != ClaimMenuView.Status.WILDERNESS) {
            y = paragraph(ClaimMenuText.CREATED + ": " + date(v.createdAtEpochSecond()) + " (UTC)", y, SECONDARY);
        }
        if (v.status() == ClaimMenuView.Status.OTHER && !v.viewerScopes().isEmpty()) {
            y = paragraph(ClaimMenuText.HUD_ACCESS_A + scopes(v.viewerScopes()), y + 8, INK);
        }
        y += 14;
        if (allowed(MenuAction.CLAIM)) {
            button("claim", 0, y, Math.min(bodyWidth(), 154), ClaimMenuText.CLAIM, Tone.PRIMARY,
                    () -> send(MenuAction.CLAIM, "", 0), () -> canSend(MenuAction.CLAIM));
            y += 30;
            y = commandHint(ClaimMenuText.HINT_CLAIM_CMD, y) + 8;
        } else if (allowed(MenuAction.TRUST) || allowed(MenuAction.UNTRUST)) {
            int first = Math.min(154, (bodyWidth() - 8) / 2);
            button("manage", 0, y, first, ClaimMenuText.MANAGE_ACCESS, Tone.PRIMARY,
                    () -> select(Page.ACCESS), () -> !state.pending());
            if (allowed(MenuAction.UNCLAIM)) {
                button("unclaim", first + 8, y, bodyWidth() - first - 8, ClaimMenuText.UNCLAIM, Tone.DANGER,
                        () -> openForm(Form.UNCLAIM, ""), () -> canSend(MenuAction.UNCLAIM));
            }
            y += 30;
            y = commandHint(ClaimMenuText.TRUST_COMMAND_HINT
                    + (allowed(MenuAction.UNCLAIM) ? "  |  " + ClaimMenuText.HINT_UNCLAIM_CMD : ""), y);
            y += 8;
        } else if (allowed(MenuAction.UNCLAIM) || allowed(MenuAction.REMOVE_ADMIN)) {
            boolean admin = allowed(MenuAction.REMOVE_ADMIN);
            MenuAction action = admin ? MenuAction.REMOVE_ADMIN : MenuAction.UNCLAIM;
            button("remove", 0, y, Math.min(bodyWidth(), 180), admin ? ClaimMenuText.REMOVE_ADMIN : ClaimMenuText.UNCLAIM,
                    Tone.DANGER, () -> openForm(admin ? Form.REMOVE_ADMIN : Form.UNCLAIM, ""), () -> canSend(action));
            y += 30;
            y = commandHint(admin ? ClaimMenuText.HINT_ADMIN_REMOVE_CMD : ClaimMenuText.HINT_UNCLAIM_CMD, y) + 8;
        } else if (v.status() != ClaimMenuView.Status.UNKNOWN) {
            y = paragraph(v.status() == ClaimMenuView.Status.ADMIN ? ClaimMenuText.HINT_ADMIN : ClaimMenuText.ACTION_DENIED, y, SECONDARY) + 8;
        }
        if (v.status() != ClaimMenuView.Status.UNKNOWN) {
            y = paragraph(ClaimMenuText.CLAIM_SLOT + ": " + ClaimMenuText.claimSlot(v.ownedClaimCount(), 1)
                    + " " + ClaimMenuText.FREE_CHUNKS, y, SECONDARY);
        }
        return y;
    }

    private int buildAccess() {
        ClaimMenuView v = view();
        int y = heading(ClaimMenuText.TRUSTED, 0) + 10;
        if (v.status() == ClaimMenuView.Status.UNKNOWN) return paragraph(ClaimMenuText.TRUSTED_WAITING, y, SECONDARY);
        if (!v.canReadTrusted()) return paragraph(ClaimMenuText.TRUSTED_OWNER_ONLY, y, SECONDARY);
        if (allowed(MenuAction.TRUST)) {
            button("add", 0, y, Math.min(bodyWidth(), 150), ClaimMenuText.ADD_PLAYER, Tone.PRIMARY,
                    () -> openForm(Form.TRUST, ""), () -> canSend(MenuAction.TRUST));
            y += 32;
            y = commandHint(ClaimMenuText.TRUST_COMMAND_HINT, y) + 8;
        }
        if (allowed(MenuAction.UNTRUST) && !v.trusted().isEmpty()) {
            y = commandHint(ClaimMenuText.HINT_UNTRUST_CMD, y) + 8;
        }
        if (v.trusted().isEmpty()) return paragraph(ClaimMenuText.NO_TRUSTED, y, SECONDARY);
        int pageSize = layout.trustedPageSize();
        int pages = (v.trusted().size() + pageSize - 1) / pageSize;
        trustedPage = Math.min(trustedPage, pages - 1);
        int start = trustedPage * pageSize;
        for (int i = start; i < Math.min(start + pageSize, v.trusted().size()); i++) {
            ClaimMenuView.TrustedEntry entry = v.trusted().get(i);
            int actionWidth = 88;
            int nameWidth = bodyWidth() - (allowed(MenuAction.UNTRUST) ? actionWidth + 8 : 0);
            text(trim(entry.name(), nameWidth), 0, y + 2, INK, 1);
            text(entry.online() ? ClaimMenuText.ONLINE : ClaimMenuText.OFFLINE, 0, y + 14, SECONDARY, 1);
            if (allowed(MenuAction.UNTRUST)) {
                var revoke = button("revoke-" + entry.playerId(), bodyWidth() - actionWidth, y, actionWidth,
                        ClaimMenuText.REVOKE, Tone.NORMAL, () -> openForm(Form.UNTRUST, entry.playerId().toString()),
                        () -> canSend(MenuAction.UNTRUST));
                revoke.narration = Component.literal(ClaimMenuText.REVOKE + ": " + entry.name() + ". " + scopes(entry.scopes()));
                revoke.setTooltip(Tooltip.create(Component.literal(entry.name() + "\n" + entry.playerId())));
            }
            y = badges(entry.scopes(), y + 27) + 10;
        }
        if (pages > 1) {
            int buttonWidth = Math.min(100, (bodyWidth() - 56) / 2);
            button("previous", 0, y, buttonWidth, ClaimMenuText.PREVIOUS, Tone.NORMAL,
                    () -> changeTrustedPage(-1), () -> trustedPage > 0 && !state.pending());
            button("next", bodyWidth() - buttonWidth, y, buttonWidth, ClaimMenuText.NEXT, Tone.NORMAL,
                    () -> changeTrustedPage(1), () -> trustedPage + 1 < pages && !state.pending());
            text((trustedPage + 1) + " / " + pages, buttonWidth + 8, y + 7, SECONDARY, 1);
            y += 30;
        }
        return y;
    }

    private int buildForm() {
        Form form = state.form();
        if (form == Form.UNCLAIM || form == Form.REMOVE_ADMIN) {
            int y = heading(form == Form.REMOVE_ADMIN ? ClaimMenuText.CONFIRM_ADMIN : ClaimMenuText.CONFIRM_UNCLAIM, 0);
            y = paragraph(ClaimMenuText.coordinates(view()) + " / " + currentDimension(), y + 10, SECONDARY);
            y = paragraph(ClaimMenuText.CONFIRM_DETAIL, y + 12, INK) + 14;
            int half = (bodyWidth() - 8) / 2;
            button("cancel", 0, y, half, ClaimMenuText.CANCEL, Tone.NORMAL, this::cancelForm, () -> !state.pending());
            MenuAction action = formAction();
            button("confirm", half + 8, y, bodyWidth() - half - 8,
                    form == Form.REMOVE_ADMIN ? ClaimMenuText.REMOVE_ADMIN : ClaimMenuText.UNCLAIM,
                    Tone.DANGER, () -> send(action, "", 0), () -> canSend(action));
            return commandHint(form == Form.REMOVE_ADMIN ? ClaimMenuText.HINT_ADMIN_REMOVE_CMD : ClaimMenuText.HINT_UNCLAIM_CMD, y + 30);
        }
        boolean trust = form == Form.TRUST;
        int y = heading(trust ? ClaimMenuText.ADD_PLAYER : ClaimMenuText.REVOKE, 0) + 10;
        if (trust) {
            text(ClaimMenuText.USERNAME, 0, y, SECONDARY, 1);
            y += 14;
            UsernameBox field = new UsernameBox(layout.content().x(), layout.content().y() + y, bodyWidth());
            field.setMaxLength(16);
            field.setFilter(value -> value.matches("[A-Za-z0-9_]*"));
            field.setValue(state.target());
            field.setResponder(value -> { state.target(value); syncWidgets(); });
            addContent(field, y, () -> canSend(MenuAction.TRUST));
            y += 32;
        } else {
            ClaimMenuView.TrustedEntry entry = selectedEntry();
            y = paragraph(entry == null ? ClaimMenuText.TARGET_GONE : entry.name(), y, INK);
            if (entry != null) y = badges(entry.scopes(), y + 6);
            y += 10;
        }
        y = paragraph(ClaimMenuText.SCOPE_HELP, y, SECONDARY) + 10;
        int x = 0;
        for (TrustedPermission permission : TrustedPermission.values()) {
            int bit = 1 << permission.ordinal();
            String label = scopeChoice(permission);
            int buttonWidth = font.width("[x] " + permission.token()) + 14;
            if (x + buttonWidth > bodyWidth() && x > 0) { x = 0; y += 28; }
            int atY = y;
            VanillaButton scope = button("scope-" + permission.token(), x, atY, buttonWidth, label, Tone.NORMAL,
                    () -> { state.toggleScope(bit); refresh(false); }, () -> canSend(formAction()));
            scope.narration = Component.literal(permission.token() + ": "
                    + ((state.scopeMask() & bit) != 0 ? ClaimMenuText.SELECTED : ClaimMenuText.NOT_SELECTED));
            x += buttonWidth + 6;
        }
        y += 34;
        if (trust) {
            button("save", 0, y, Math.min(bodyWidth(), 160), ClaimMenuText.SAVE_TRUST, Tone.PRIMARY,
                    () -> send(MenuAction.TRUST, state.target(), state.scopeMask()),
                    () -> canSend(MenuAction.TRUST) && state.target().matches("[A-Za-z0-9_]{1,16}") && state.scopeMask() != 0);
            y += 30;
        } else {
            button("revoke-selected", 0, y, Math.min(bodyWidth(), 174), ClaimMenuText.REVOKE_SELECTED, Tone.PRIMARY,
                    () -> send(MenuAction.UNTRUST, state.target(), state.scopeMask()),
                    () -> canSend(MenuAction.UNTRUST) && selectedEntry() != null && state.scopeMask() != 0);
            y += 28;
            button("revoke-all", 0, y, Math.min(bodyWidth(), 174), ClaimMenuText.REVOKE_ALL, Tone.DANGER,
                    () -> send(MenuAction.UNTRUST, state.target(), 0),
                    () -> canSend(MenuAction.UNTRUST) && selectedEntry() != null);
            y += 28;
        }
        button("cancel", 0, y, 90, ClaimMenuText.CANCEL, Tone.NORMAL, this::cancelForm, () -> !state.pending());
        return commandHint(trust ? ClaimMenuText.TRUST_COMMAND_HINT : ClaimMenuText.HINT_UNTRUST_CMD, y + 28);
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
        revealFeedback();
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

    private void select(Page next) {
        if (state.pending()) return;
        state.clearForm();
        if (next != page) feedback = "";
        page = next;
        refresh(true);
    }

    private void changeTrustedPage(int delta) { trustedPage += delta; refresh(true); }

    private boolean observeLocation() {
        boolean changed = state.observeLocation(liveLocation());
        if (changed) feedback = "";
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
        int offset = Math.round((1 - progress) * 5);
        g.pose().pushMatrix();
        g.pose().translate(0, offset);
        g.enableScissor(panel.x(), panel.y(), panel.right(), panel.bottom());
        g.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), PANEL);
        border(g, panel.x(), panel.y(), panel.width(), panel.height(), BORDER);
        g.fill(panel.x() + 1, panel.y() + 1, panel.right() - 1, panel.y() + 2, HIGHLIGHT);
        g.fill(panel.x() + 1, panel.y() + 1, panel.x() + 2, panel.bottom() - 1, HIGHLIGHT);
        g.drawString(font, ClaimMenuText.TITLE, layout.navigation().x(), panel.y() + 19, INK, false);
        drawSoon(g, layout.tab(2), ClaimMenuText.NAV_GUILD);
        drawSoon(g, layout.tab(3), ClaimMenuText.NAV_QUEST);
        for (AbstractWidget widget : chrome) widget.render(g, mouseX, mouseY - offset, delta);
        drawPortrait(g, mouseX, mouseY - offset);
        drawContent(g, mouseX, mouseY - offset, delta);
        String footer = layout.panel().width() >= 420
                ? ClaimMenuText.FOOTER_WIDE : ClaimMenuText.FOOTER_COMPACT;
        g.drawString(font, trim(footer, layout.footer().width()), layout.footer().x(), layout.footer().y(), SECONDARY, false);
        g.disableScissor();
        g.pose().popMatrix();
    }

    private void drawSoon(GuiGraphics g, Rect r, String name) {
        // Guild and Quest are module labels, not dead navigation widgets.
        String label = name + " (" + ClaimMenuText.SOON + ")";
        if (font.width(label) <= r.width()) {
            g.drawString(font, label, r.x() + (r.width() - font.width(label)) / 2, r.y() + 8, SECONDARY, false);
        } else {
            g.drawString(font, name, r.x() + (r.width() - font.width(name)) / 2, r.y() + 2, SECONDARY, false);
            g.drawString(font, ClaimMenuText.SOON, r.x() + (r.width() - font.width(ClaimMenuText.SOON)) / 2, r.y() + 13, SECONDARY, false);
        }
    }

    private void drawPortrait(GuiGraphics g, int mouseX, int mouseY) {
        if (!layout.showsPortrait()) return;
        Rect r = layout.portrait();
        g.fill(r.x(), r.y(), r.right(), r.bottom(), PORTRAIT);
        if (!modelFailed && minecraft.player != null) {
            try {
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, r.x() + 4, r.y() + 8, r.right() - 4, r.bottom() - 28,
                        Math.min((int) ((r.height() - 40) * 0.5f), r.width() / 2), 0.0625f, mouseX, mouseY, minecraft.player);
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
            String name = trim(minecraft.player.getGameProfile().name(), r.width() - 12);
            g.drawString(font, name, r.x() + (r.width() - font.width(name)) / 2, r.bottom() - 16, ACCENT_TEXT, false);
        }
    }

    private void drawContent(GuiGraphics g, int mouseX, int mouseY, float delta) {
        Rect r = layout.content();
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        for (Plate p : plates) g.fill(r.x() + p.x, r.y() + p.y - scroll, r.x() + p.x + p.width, r.y() + p.y + p.height - scroll, INSET);
        for (TextLine line : lines) {
            g.pose().pushMatrix();
            g.pose().translate(r.x() + line.x, r.y() + line.y - scroll);
            g.pose().scale(line.scale, line.scale);
            g.drawString(font, line.text, 0, 0, line.color, false);
            g.pose().popMatrix();
        }
        for (ContentWidget item : contentWidgets) item.widget.render(g, mouseX, mouseY, delta);
        g.disableScissor();
        int limit = layout.scrollLimit(contentHeight);
        if (limit > 0) {
            int thumb = Math.max(12, r.height() * r.height() / contentHeight);
            int top = r.y() + (r.height() - thumb) * scroll / limit;
            g.fill(r.right() - 2, r.y(), r.right(), r.bottom(), INSET);
            g.fill(r.right() - 2, top, r.right(), top + thumb, BORDER);
        }
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE && state.form() != Form.NONE && !state.pending()) {
            cancelForm();
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_TAB) {
            // Include scrolled-out widgets in the focus order, then reveal the focused control at full font size.
            List<AbstractWidget> widgets = allWidgets().stream().filter(w -> w.active).toList();
            if (widgets.isEmpty()) return true;
            int index = widgets.indexOf(getFocused());
            int next = index < 0 ? (event.hasShiftDown() ? widgets.size() - 1 : 0)
                    : Math.floorMod(index + (event.hasShiftDown() ? -1 : 1), widgets.size());
            setFocused(widgets.get(next));
            reveal(widgets.get(next));
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_PAGE_DOWN || event.key() == GLFW.GLFW_KEY_PAGE_UP) {
            scrollBy((event.key() == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (layout.content().height() - 20));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (observeLocation()) refresh(true);
        syncWidgets();
        for (AbstractWidget widget : List.copyOf(chrome)) if (widget.mouseClicked(event, doubled)) {
            if (children().contains(widget)) setFocused(widget);
            return true;
        }
        if (layout.content().contains(event.x(), event.y())) {
            for (ContentWidget item : List.copyOf(contentWidgets)) if (item.widget.mouseClicked(event, doubled)) {
                if (children().contains(item.widget)) {
                    setFocused(item.widget);
                    setDragging(true);
                }
                return true;
            }
        }
        return false;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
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
        scroll = layout.scrollLimit(contentHeight);
        syncWidgets();
    }

    private void reveal(AbstractWidget widget) {
        for (ContentWidget item : contentWidgets) if (item.widget == widget) {
            scroll = layout.reveal(scroll, item.y - 2, item.y + item.widget.getHeight() + 2, contentHeight);
            syncWidgets();
            break;
        }
    }

    private void syncWidgets() {
        if (layout == null) return;
        for (AbstractWidget widget : chrome) if (widget instanceof VanillaButton b && !b.id.equals("close")) b.active = !state.pending();
        for (ContentWidget item : contentWidgets) {
            item.widget.setY(layout.content().y() + item.y - scroll);
            item.widget.active = item.enabled.getAsBoolean();
            item.widget.visible = item.widget.getBottom() > layout.content().y() && item.widget.getY() < layout.content().bottom();
            if (item.widget instanceof EditBox field) field.setEditable(item.widget.active);
        }
    }

    private VanillaButton addChrome(String id, Rect rect, String label, Tone tone, Runnable action) {
        VanillaButton widget = new VanillaButton(id, rect.x(), rect.y(), rect.width(), rect.height(), label, tone, action);
        chrome.add(addWidget(widget));
        return widget;
    }

    private VanillaButton button(String id, int x, int y, int width, String label, Tone tone, Runnable action, BooleanSupplier enabled) {
        VanillaButton widget = new VanillaButton(id, layout.content().x() + x, layout.content().y() + y, width, BUTTON_HEIGHT, label, tone, action);
        addContent(widget, y, enabled);
        return widget;
    }

    private void addContent(AbstractWidget widget, int y, BooleanSupplier enabled) {
        contentWidgets.add(new ContentWidget(addWidget(widget), y, enabled));
    }

    private List<AbstractWidget> allWidgets() {
        List<AbstractWidget> widgets = new ArrayList<>(chrome);
        for (ContentWidget item : contentWidgets) widgets.add(item.widget);
        return widgets;
    }

    private static String focusId(GuiEventListener listener) {
        if (listener instanceof VanillaButton button) return button.id;
        return listener instanceof UsernameBox ? "username" : "";
    }

    private int bodyWidth() { return layout.content().width() - 8; }

    private int heading(String value, int y) {
        float scale = 1.5f;
        for (FormattedCharSequence part : font.split(Component.literal(value), (int) (bodyWidth() / scale))) {
            lines.add(new TextLine(part, 0, y, INK, scale));
            y += (int) Math.ceil((font.lineHeight + 2) * scale);
        }
        return y;
    }

    private int paragraph(String value, int y, int color) {
        return wrapped(value, 0, y, bodyWidth(), color);
    }

    private int commandHint(String command, int y) {
        return paragraph(ClaimMenuText.COMMAND_HINT + command, y, SECONDARY);
    }

    private int wrapped(String value, int x, int y, int width, int color) {
        for (FormattedCharSequence part : font.split(Component.literal(value), Math.max(1, width))) {
            lines.add(new TextLine(part, x, y, color, 1));
            y += font.lineHeight + 3;
        }
        return y;
    }

    private void text(String value, int x, int y, int color, float scale) {
        lines.add(new TextLine(Component.literal(value).getVisualOrderText(), x, y, color, scale));
    }

    private int keyValue(String key, String value, int x, int y, int width) {
        int bottom = wrapped(key, x, y, width, SECONDARY) + 3;
        return wrapped(value, x, bottom, width, INK) - y;
    }

    private int badges(Set<TrustedPermission> permissions, int y) {
        int x = 0;
        for (TrustedPermission permission : TrustedPermission.values()) {
            if (!permissions.contains(permission)) continue;
            int width = font.width(permission.token()) + 10;
            if (x + width > bodyWidth() && x > 0) { x = 0; y += 17; }
            plates.add(new Plate(x, y, width, 14));
            text(permission.token(), x + 5, y + 3, INK, 1);
            x += width + 4;
        }
        return y + 14;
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

        private VanillaButton(String id, int x, int y, int w, int h, String label, Tone tone, Runnable action) {
            super(x, y, w, h, Component.literal(label));
            this.id = id;
            this.tone = tone;
            this.action = action;
            if (font.width(label) > w - 10) setTooltip(Tooltip.create(Component.literal(label)));
        }

        @Override public void onPress(InputWithModifiers input) { if (active) action.run(); }

        @Override protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float delta) {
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
            setTextShadow(false);
            setBordered(false);
            setHint(Component.literal(ClaimMenuText.USERNAME_HINT).withStyle(style -> style.withColor(SECONDARY & 0xFFFFFF)));
        }

        @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            g.fill(getX(), getY(), getRight(), getBottom(), active ? HIGHLIGHT : INSET);
            border(g, getX(), getY(), width, height, BORDER);
            if (isFocused()) border(g, getX() + 1, getY() + 1, width - 2, height - 2, INK);
            g.enableScissor(getX() + 3, getY() + 3, getRight() - 3, getBottom() - 3);
            g.pose().pushMatrix();
            g.pose().translate(4, 6);
            super.renderWidget(g, mouseX - 4, mouseY - 6, delta);
            g.pose().popMatrix();
            g.disableScissor();
        }

        @Override public void onClick(MouseButtonEvent event, boolean doubled) {
            super.onClick(new MouseButtonEvent(event.x() - 4, event.y() - 6, event.buttonInfo()), doubled);
        }

        @Override protected void onDrag(MouseButtonEvent event, double dx, double dy) {
            super.onDrag(new MouseButtonEvent(event.x() - 4, event.y() - 6, event.buttonInfo()), dx, dy);
        }

        @Override public int getInnerWidth() { return Math.max(1, width - 10); }
    }
}
