package com.dave.nusacore.client;

import com.dave.nusacore.core.message.PanelText;
import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.ui.MenuLayout;
import com.dave.nusacore.network.PanelPayload;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.dave.nusacore.client.BookPalette.*;

/**
 * Draws the /menu pages that are not the land under the player, and turns clicks into actions.
 *
 * <p>Everything here reads a {@link PanelPayload} and nothing else: no price, no role, no "may I" decision is made on
 * this side. A button is drawn only where the payload says the action applies, and pressing it sends an intent the
 * server may still refuse.
 *
 * <p>Drawing and hit-testing are the same pass. Each control registers its rectangle and its action as it is drawn, and
 * a click is matched against that list. The alternative — recomputing a row's y in the click handler — is how the first
 * version of this class ended up with an "Terima" button whose clickable area sat twenty pixels above the button, and a
 * kick button that was not clickable at all. A control that is not drawn is not clickable, by construction.
 *
 * <p>Lists page rather than scroll. Four member rows, four quest rows, five invoices, four payees — the sizes are chosen
 * so the page fits the panel at the smallest window the frame supports, which is the same rule the shop's chest follows.
 */
final class PanelPages {
    interface Actions {
        void panel(PanelAction action, String target);
        void page(PanelPage page);
    }

    private record Target(MenuLayout.Rect rect, Runnable action) { }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));
    private static final int ROW = 20;
    private static final int CLAIM_ROW = 38;
    private static final int CLAIM_ROW_OPEN = 66;
    private static final int CLAIM_ROW_GAP = 4;
    private static final int MEMBER_ROWS = 4;
    private static final int QUEST_ROWS = 4;
    private static final int INVOICE_ROWS = 5;
    private static final int DIRECTORY_ROWS = 3;
    private static final int CONTRACT_ROW = 40;
    private static final int CONTRACT_MINE_ROW = 44;

    /** The kinds a player contract may count. An admin-counted contract is refused by the server. */
    private static final QuestObjectiveKind[] PUBLISH_KINDS = {
            QuestObjectiveKind.BLOCK_BREAK, QuestObjectiveKind.BLOCK_PLACE, QuestObjectiveKind.ENTITY_KILL,
            QuestObjectiveKind.ENTITY_BREED, QuestObjectiveKind.ITEM_CRAFT, QuestObjectiveKind.ITEM_PICKUP,
            QuestObjectiveKind.ITEM_CONSUME
    };

    private final List<Target> targets = new ArrayList<>();
    private Actions actions;

    private int memberPage;
    private int questPage;
    private int invoicePage;
    private boolean manageOpen;
    private PanelAction confirm;
    /** The contract tab: 0 board, 1 the viewer's contracts, 2 publish. */
    private int contractTab;
    private int boardPage;
    private int minePage;
    /** A published contract waiting for its second click before it is cancelled. */
    private String cancelConfirm = "";
    private String draftTitle = "";
    private String draftSubject = "any";
    private long draftTarget = 32;
    private long draftEscrow = 100;
    private QuestObjectiveKind draftKind = QuestObjectiveKind.BLOCK_BREAK;
    /** The action the last click sent, so a successful contract result can return to the right tab. */
    private PanelAction sent;

    /** The claim row whose detail is open, as its wire target, or empty when the list is collapsed. */
    private String selectedClaim = "";
    /** The claim waiting for a second click before it is released. */
    private String releaseConfirm = "";
    /** 0 shows the daily tab, 1 the rest. */
    private int questTab;

    /** An inline text form, drawn by the screen because it owns the widgets. */
    private PanelAction formAction;
    /** A publish field being typed, instead of a whole action; empty when the form belongs to an action. */
    private String formField = "";
    private String formLabel = "";
    private String formValue = "";
    /** Prefix put in front of the typed value, for a form whose answer belongs to one claim. */
    private String formTarget = "";

    /** The screen's action sink, set once at construction so a drawn control can carry its own action. */
    void actions(Actions sink) { this.actions = sink; }

    boolean formOpen() { return formAction != null || !formField.isEmpty(); }
    String formLabel() { return formLabel; }
    String formValue() { return formValue; }
    PanelAction formAction() { return formAction; }
    String formField() { return formField; }
    String formTarget() { return formTarget; }

    /** True for the forms that may be filled from the player picker. */
    boolean formPicksPlayer() {
        return formAction == PanelAction.GUILD_INVITE || formAction == PanelAction.GUILD_KICK
                || formAction == PanelAction.GUILD_TRANSFER || formAction == PanelAction.CLAIM_TRUST
                || formAction == PanelAction.PAY_SEND;
    }

    void openForm(PanelAction action) {
        openForm(action, "");
    }

    void openForm(PanelAction action, String targetPrefix) {
        releaseConfirm = "";
        cancelConfirm = "";
        formField = "";
        formAction = action;
        formValue = "";
        formTarget = targetPrefix;
        formLabel = switch (action) {
            case GUILD_CREATE, GUILD_RENAME -> PanelText.GUILD_NAME_HINT;
            case GUILD_DESCRIBE -> PanelText.GUILD_DESCRIPTION_HINT;
            case GUILD_INVITE, GUILD_KICK, GUILD_TRANSFER -> PanelText.GUILD_TARGET_HINT;
            case CLAIM_TRUST -> PanelText.CLAIMS_TRUST_HINT;
            case PAY_SEND -> PanelText.PROFILE_PAY_AMOUNT;
            default -> "";
        };
    }

    /** Opens one publish field. Its value is kept in the draft, not sent as an action. */
    void openField(String field, String label, String value) {
        formAction = null;
        formTarget = "";
        formField = field;
        formLabel = label;
        formValue = value;
        cancelConfirm = "";
    }

    /** Applies a typed publish field and closes the form. Invalid numbers keep the old value. */
    void commitField(String value) {
        String text = value == null ? "" : value.trim();
        switch (formField) {
            case "title" -> draftTitle = text;
            case "subject" -> draftSubject = text.isEmpty() ? "any" : text;
            case "target" -> draftTarget = positive(text, draftTarget);
            case "escrow" -> draftEscrow = positive(text, draftEscrow);
            default -> { }
        }
        closeForm();
    }

    private static long positive(String text, long fallback) {
        try {
            long value = Long.parseLong(text);
            return value >= 1 ? Math.min(1_000_000L, value) : fallback;
        } catch (NumberFormatException notANumber) {
            return fallback;
        }
    }

    void formValue(String value) { formValue = value; }
    void closeForm() {
        formAction = null;
        formField = "";
        formValue = "";
        formLabel = "";
        formTarget = "";
    }

    void leavePage() {
        targets.clear();
        confirm = null;
        releaseConfirm = "";
        cancelConfirm = "";
        sent = null;
        closeForm();
        draftReset();
    }

    void reset() {
        leavePage();
        memberPage = 0;
        questPage = 0;
        invoicePage = 0;
        manageOpen = false;
        selectedClaim = "";
        questTab = 0;
        contractTab = 0;
        boardPage = 0;
        minePage = 0;
    }

    /** After a successful contract action: keep the tab, except a publish returns to the board to show it. */
    void contractSuccess() {
        PanelAction action = sent;
        sent = null;
        closeForm();
        cancelConfirm = "";
        releaseConfirm = "";
        confirm = null;
        if (action == PanelAction.QUEST_PUBLISH) {
            contractTab = 0;
            boardPage = 0;
            draftReset();
        }
    }

    private void draftReset() {
        draftTitle = "";
        draftSubject = "any";
        draftTarget = 32;
        draftEscrow = 100;
        draftKind = QuestObjectiveKind.BLOCK_BREAK;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------------------

    void draw(GuiGraphics g, Font font, MenuLayout layout, PanelPayload payload, int mouseX, int mouseY) {
        // One pass: whatever is drawn here is what a click can hit.
        targets.clear();
        MenuLayout.Rect content = layout.content();
        if (payload == null) {
            drawLines(g, font, content, List.of(PanelText.LOADING), SECONDARY);
            return;
        }
        if (payload.readiness() == PanelPayload.DENIED) {
            drawLines(g, font, content, List.of(PanelText.DENIED), DANGER);
            return;
        }
        if (payload.readiness() == PanelPayload.UNAVAILABLE) {
            drawLines(g, font, content, List.of(PanelText.UNAVAILABLE), DANGER);
            return;
        }
        if (payload.readiness() == PanelPayload.LOADING) {
            drawLines(g, font, content, List.of(PanelText.LOADING), SECONDARY);
            return;
        }
        switch (payload.pageKind()) {
            case GUILD -> drawGuild(g, font, layout, payload.guild(), mouseX, mouseY);
            case QUEST -> drawQuest(g, font, layout, payload.quest(), mouseX, mouseY);
            case CONTRACTS -> drawContracts(g, font, layout, payload.contracts(), mouseX, mouseY);
            case TAX -> drawTax(g, font, layout, payload.tax(), mouseX, mouseY);
            case CLAIMS -> drawClaims(g, font, layout, payload.claims(), mouseX, mouseY);
            case PROFILE -> drawProfile(g, font, layout, payload.profile(), mouseX, mouseY);
            default -> { }
        }
    }

    /** A single sentence instead of a page: the server does not carry this channel, or the page was refused. */
    void message(GuiGraphics g, Font font, MenuLayout layout, String text, int colour) {
        targets.clear();
        drawLines(g, font, layout.content(), List.of(text), colour);
    }

    private void drawGuild(GuiGraphics g, Font font, MenuLayout layout, PanelPayload.Guild guild, int mouseX,
            int mouseY) {
        MenuLayout.Rect content = layout.content();
        int y = content.y();
        if (!guild.joined()) {
            y = card(g, font, content, y, PanelText.GUILD_NO_GUILD, PanelText.GUILD_NO_GUILD_SUB, null, INK);
            if (!guild.invites().isEmpty()) {
                y = section(g, font, content, y, PanelText.GUILD_INVITES);
                for (String invite : guild.invites()) {
                    MenuLayout.Rect row = new MenuLayout.Rect(content.x(), y, content.width(), ROW);
                    g.drawString(font, invite, row.x() + 4, row.y() + 6, INK, false);
                    MenuLayout.Rect accept = button(row.right() - 62, row.y() + 2, 58, 16);
                    drawButton(g, font, accept, PanelText.GUILD_ACCEPT, true, true, mouseX, mouseY,
                            () -> panel(PanelAction.GUILD_ACCEPT, invite));
                    y += ROW;
                }
                y += 3;
            }
            // The directory is the page's whole point when the player has no guild, so it is shown whether or not the
            // server prices creation.
            y = section(g, font, content, y, PanelText.GUILD_DIRECTORY);
            int shown = 0;
            for (PanelPayload.Summary entry : guild.directory()) {
                if (shown++ >= DIRECTORY_ROWS) break;
                MenuLayout.Rect row = new MenuLayout.Rect(content.x(), y, content.width(), ROW - 4);
                g.drawString(font, entry.name(), row.x() + 4, row.y() + 2, INK, false);
                String count = String.format(PanelText.GUILD_MEMBER_COUNT, entry.memberCount());
                g.drawString(font, count, row.right() - 4 - font.width(count), row.y() + 2, SECONDARY, false);
                y += ROW - 4;
            }
            if (guild.directory().isEmpty()) {
                g.drawString(font, PanelText.GUILD_NONE_ON_SERVER, content.x() + 4, y, SECONDARY, false);
                y += 12;
            }
            // The create button names its price; with creation not configured it is absent, not disabled.
            if (guild.createEnabled()) {
                String label = guild.createPrice() > 0
                        ? PanelText.GUILD_CREATE + " · " + guild.createPrice() + " Scrip"
                        : PanelText.GUILD_CREATE;
                MenuLayout.Rect create = button(content.x(), content.bottom() - 20, Math.min(150, content.width()), 20);
                drawButton(g, font, create, label, true, true, mouseX, mouseY,
                        () -> openForm(PanelAction.GUILD_CREATE));
            } else {
                g.drawString(font, PanelText.GUILD_PRICE_UNSET, content.x() + 4, content.bottom() - 14, SECONDARY,
                        false);
            }
            return;
        }

        // Joined: identity card, then members, then the action row.
        String cap = guild.memberCap() > 0
                ? String.format(PanelText.GUILD_CAP, guild.memberCount(), guild.memberCap())
                : String.format(PanelText.GUILD_CAP_NONE, guild.memberCount());
        if (guild.createdAtEpochSecond() > 0) {
            cap = cap + " · " + String.format(PanelText.GUILD_FOUNDED,
                    DATE.format(Instant.ofEpochSecond(guild.createdAtEpochSecond()).atZone(ZoneOffset.UTC)));
        }
        y = card(g, font, content, y, guild.name(), clip(font, guild.description(), content.width() - 12),
                clip(font, cap, content.width() - 12), INK);
        y += 2;
        y = section(g, font, content, y, PanelText.GUILD_MEMBERS);

        List<PanelPayload.Member> members = guild.members();
        int pages = Math.max(1, (members.size() + MEMBER_ROWS - 1) / MEMBER_ROWS);
        memberPage = Math.min(memberPage, pages - 1);
        int start = memberPage * MEMBER_ROWS;
        for (int index = start; index < Math.min(start + MEMBER_ROWS, members.size()); index++) {
            PanelPayload.Member member = members.get(index);
            MenuLayout.Rect row = new MenuLayout.Rect(content.x(), y, content.width(), ROW);
            g.fill(row.x(), row.y(), row.right(), row.y() + 1, BORDER);
            int dot = member.online() ? ACCENT : INSET;
            g.fill(row.x() + 4, row.y() + 9, row.x() + 8, row.y() + 13, dot);
            g.drawString(font, member.name(), row.x() + 12, row.y() + 6, INK, false);
            String role = member.owner() ? PanelText.GUILD_OWNER : PanelText.GUILD_MEMBER;
            int roleWidth = font.width(role) + 8;
            boolean kickable = guild.owner() && !member.owner();
            int roleRight = row.right() - (kickable ? 66 : 4);
            g.fill(roleRight - roleWidth, row.y() + 4, roleRight, row.y() + 16, member.owner() ? ACCENT : INSET);
            g.drawString(font, role, roleRight - roleWidth + 4, row.y() + 7,
                    member.owner() ? ACCENT_TEXT : INK, false);
            if (kickable) {
                MenuLayout.Rect kick = button(row.right() - 62, row.y() + 3, 58, 15);
                drawButton(g, font, kick, PanelText.GUILD_KICK, false, true, mouseX, mouseY,
                        () -> panel(PanelAction.GUILD_KICK, member.name()));
            }
            y += ROW;
        }
        if (pages > 1) pager(g, font, content, y, memberPage, pages, mouseX, mouseY, false);

        int actionsY = content.bottom() - 20;
        if (manageOpen && guild.owner()) {
            actionsY = manage(g, font, content, actionsY, guild, mouseX, mouseY);
        }
        if (guild.owner()) {
            MenuLayout.Rect manageButton = button(content.right() - 96, actionsY, 96, 20);
            drawButton(g, font, manageButton, PanelText.GUILD_MANAGE, true, true, mouseX, mouseY,
                    () -> { manageOpen = !manageOpen; confirm = null; });
            // The owner leaves by disbanding or transferring, so this row carries invite instead of leave: the panel
            // claims to support inviting, and without a button here the action would have no way in.
            MenuLayout.Rect invite = button(manageButton.x() - 4 - 74, actionsY, 74, 20);
            drawButton(g, font, invite, PanelText.GUILD_INVITE, false, true, mouseX, mouseY,
                    () -> openForm(PanelAction.GUILD_INVITE));
        } else {
            MenuLayout.Rect leave = button(content.right() - 58, actionsY, 58, 20);
            drawButton(g, font, leave, PanelText.GUILD_LEAVE, false, true, mouseX, mouseY,
                    () -> panel(PanelAction.GUILD_LEAVE, ""));
        }
    }

    private int manage(GuiGraphics g, Font font, MenuLayout.Rect content, int y, PanelPayload.Guild guild,
            int mouseX, int mouseY) {
        int top = Math.max(content.y(), y - 4 * 18 - 6);
        MenuLayout.Rect box = new MenuLayout.Rect(content.x(), top, content.width(), 4 * 18 + 6);
        g.fill(box.x(), box.y(), box.right(), box.bottom(), HIGHLIGHT);
        border(g, box, BORDER);
        PanelAction[] items = {PanelAction.GUILD_RENAME, PanelAction.GUILD_DESCRIBE, PanelAction.GUILD_TRANSFER,
                PanelAction.GUILD_DISBAND};
        String[] labels = {PanelText.GUILD_RENAME, PanelText.GUILD_DESCRIBE, PanelText.GUILD_TRANSFER,
                PanelText.GUILD_DISBAND};
        long[] prices = {guild.renamePrice(), guild.describePrice(), 0L, 0L};
        int rowY = box.y() + 3;
        for (int index = 0; index < items.length; index++) {
            PanelAction action = items[index];
            MenuLayout.Rect row = new MenuLayout.Rect(box.x() + 3, rowY, box.width() - 6, 16);
            boolean danger = action == PanelAction.GUILD_DISBAND;
            boolean asking = confirm == action;
            g.drawString(font, asking ? PanelText.GUILD_CONFIRM : labels[index], row.x() + 3, row.y() + 4,
                    danger || asking ? DANGER : INK, false);
            String price = prices[index] > 0 ? prices[index] + " Scrip" : "";
            if (!price.isEmpty() && !asking) {
                g.drawString(font, price, row.right() - 4 - font.width(price), row.y() + 4, SECONDARY, false);
            }
            target(row, () -> choose(action));
            rowY += 18;
        }
        return top - 22;
    }

    /** A manage row: destructive or ownership-changing entries ask once, the rest open their form. */
    private void choose(PanelAction action) {
        boolean asks = action == PanelAction.GUILD_DISBAND || action == PanelAction.GUILD_TRANSFER;
        if (asks && confirm != action) {
            confirm = action;
            return;
        }
        confirm = null;
        if (action == PanelAction.GUILD_DISBAND) panel(action, "");
        else openForm(action);
    }

    private void drawProfile(GuiGraphics g, Font font, MenuLayout layout, PanelPayload.Profile profile, int mouseX,
            int mouseY) {
        MenuLayout.Rect content = layout.content();
        int y = content.y();

        String identity = profile.nusaId().isEmpty()
                ? PanelText.PROFILE_NO_NUSAID
                : String.format(PanelText.PROFILE_NUSAID, profile.nusaId());
        String guildFact = profile.guild().isEmpty()
                ? PanelText.PROFILE_NO_GUILD
                : String.format(PanelText.PROFILE_GUILD, profile.guild());
        String facts = guildFact + "    " + String.format(PanelText.PROFILE_BALANCE, profile.balance());
        String claims = String.format(PanelText.PROFILE_CLAIMS, profile.claimedBlocks(), profile.freeBlocks());
        y = card(g, font, content, y, profile.name(), clip(font, facts, content.width() - 12),
                clip(font, identity + "    " + claims, content.width() - 12), INK);
        y += 2;
        y = section(g, font, content, y, PanelText.PROFILE_PLAYERS);

        if (profile.players().isEmpty()) {
            g.drawString(font, PanelText.PROFILE_NO_PLAYERS, content.x() + 4, y, SECONDARY, false);
            return;
        }
        for (PanelPayload.Payee payee : profile.players()) {
            if (y + ROW > content.bottom()) break;
            MenuLayout.Rect row = new MenuLayout.Rect(content.x(), y, content.width(), ROW);
            g.fill(row.x(), row.y(), row.right(), row.y() + 1, BORDER);
            MenuLayout.Rect pay = button(row.right() - 50, row.y() + 3, 46, 15);
            int textRight = profile.payEnabled() ? pay.x() - 6 : row.right() - 4;
            g.drawString(font, payee.name(), row.x() + 4, row.y() + 2, INK, false);
            String payeeGuild = payee.guild().isEmpty() ? PanelText.PROFILE_NO_GUILD : payee.guild();
            String detail = (payee.nusaId().isEmpty()
                    ? PanelText.PROFILE_NO_NUSAID
                    : String.format(PanelText.PROFILE_NUSAID, payee.nusaId())) + "    " + payeeGuild;
            g.drawString(font, clip(font, detail, textRight - row.x() - 8),
                    row.x() + 4, row.y() + 11, SECONDARY, false);
            if (profile.payEnabled()) {
                drawButton(g, font, pay, PanelText.PROFILE_PAY, true, true, mouseX, mouseY,
                        () -> openForm(PanelAction.PAY_SEND,
                                payee.name() + "|" + payee.playerId() + "|"));
            }
            y += ROW;
        }
    }

    private void drawQuest(GuiGraphics g, Font font, MenuLayout layout, PanelPayload.Quest quest, int mouseX,
            int mouseY) {        MenuLayout.Rect content = layout.content();
        int y = content.y();

        // Two tabs, one page. The server splits the lists, so this is a switch, not a filter.
        int half = (content.width() - 4) / 2;
        MenuLayout.Rect dailyTab = new MenuLayout.Rect(content.x(), y, half, 18);
        MenuLayout.Rect normalTab = new MenuLayout.Rect(content.x() + half + 4, y, half, 18);
        drawButton(g, font, dailyTab, PanelText.QUEST_TAB_DAILY, questTab == 0, true, mouseX, mouseY,
                () -> { questTab = 0; questPage = 0; });
        drawButton(g, font, normalTab, PanelText.QUEST_TAB_NORMAL, questTab == 1, true, mouseX, mouseY,
                () -> { questTab = 1; questPage = 0; });
        y += 23;

        List<PanelPayload.Row> rows = questTab == 0 ? quest.daily() : quest.player();
        if (rows.isEmpty()) {
            g.drawString(font, questTab == 0 ? PanelText.QUEST_DAILY_EMPTY : PanelText.QUEST_NORMAL_EMPTY,
                    content.x() + 4, y + 2, SECONDARY, false);
        } else {
            int perPage = 4;
            int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
            questPage = Math.min(questPage, pages - 1);
            int start = questPage * perPage;
            for (int index = start; index < Math.min(start + perPage, rows.size()); index++) {
                PanelPayload.Row row = rows.get(index);
                MenuLayout.Rect box = new MenuLayout.Rect(content.x(), y, content.width(), 42);
                g.fill(box.x(), box.y(), box.right(), box.bottom(), row.completed() ? 0xFFE6E9DD : HIGHLIGHT);
                border(g, box, row.completed() ? ACCENT : BORDER);
                g.drawString(font, clip(font, row.title(), box.width() - 92), box.x() + 4, box.y() + 4, INK, false);
                String reward = row.reward();
                if (!reward.isEmpty()) {
                    int width = font.width(reward) + 6;
                    g.fill(box.right() - width - 4, box.y() + 3, box.right() - 4, box.y() + 14,
                            row.completed() ? INSET : ACCENT);
                    g.drawString(font, reward, box.right() - width, box.y() + 5,
                            row.completed() ? INK : ACCENT_TEXT, false);
                }
                int barY = box.y() + 19;
                g.fill(box.x() + 4, barY, box.right() - 4, barY + 4, INSET);
                g.fill(box.x() + 4, barY, box.x() + 4 + (box.width() - 8) * row.percent() / 100, barY + 4, ACCENT);
                String progress = row.completed()
                        ? String.format(PanelText.QUEST_PROGRESS, row.progress(), row.target()) + " · "
                                + PanelText.QUEST_DONE
                        : String.format(PanelText.QUEST_PROGRESS, row.progress(), row.target());
                int progressWidth = font.width(progress);
                String hint = clip(font, row.hint(), Math.max(0, box.width() - 12 - progressWidth));
                g.drawString(font, hint, box.x() + 4, box.y() + 28, SECONDARY, false);
                g.drawString(font, progress, box.right() - 4 - progressWidth, box.y() + 28, SECONDARY, false);
                y += 46;
            }
            if (pages > 1) pager(g, font, content, y, questPage, pages, mouseX, mouseY, true);
        }

        String points = String.format(PanelText.QUEST_POINTS_CHIP, quest.points());
        g.drawString(font, points, content.right() - 2 - font.width(points), content.bottom() - 9, SECONDARY, false);
    }

    /**
     * The contract page: the open board, the viewer's own contracts, and the publish form.
     *
     * <p>The page never decides whether a contract may move. A button is drawn where the server said the viewer holds
     * the node, and the server re-checks everything inside the quest repository.
     */
    private void drawContracts(GuiGraphics g, Font font, MenuLayout layout, PanelPayload.Contracts contracts,
            int mouseX, int mouseY) {
        MenuLayout.Rect content = layout.content();
        int y = content.y();
        int third = (content.width() - 8) / 3;
        MenuLayout.Rect board = button(content.x(), y, third, 18);
        MenuLayout.Rect mine = button(board.right() + 4, y, third, 18);
        MenuLayout.Rect publish = button(mine.right() + 4, y, content.right() - mine.right() - 4, 18);
        drawButton(g, font, board, PanelText.CONTRACT_TAB_BOARD, contractTab == 0, true, mouseX, mouseY,
                () -> { contractTab = 0; cancelConfirm = ""; });
        drawButton(g, font, mine, PanelText.CONTRACT_TAB_MINE, contractTab == 1, true, mouseX, mouseY,
                () -> { contractTab = 1; cancelConfirm = ""; });
        drawButton(g, font, publish, PanelText.CONTRACT_TAB_PUBLISH, contractTab == 2, true, mouseX, mouseY,
                () -> { contractTab = 2; cancelConfirm = ""; });
        y += 23;

        switch (contractTab) {
            case 1 -> drawContractMine(g, font, content, contracts, mouseX, mouseY, y);
            case 2 -> drawContractPublish(g, font, content, contracts, mouseX, mouseY, y);
            default -> drawContractBoard(g, font, content, contracts, mouseX, mouseY, y);
        }
    }

    private void drawContractBoard(GuiGraphics g, Font font, MenuLayout.Rect content, PanelPayload.Contracts contracts,
            int mouseX, int mouseY, int y) {
        List<PanelPayload.Contract> rows = contracts.open();
        if (rows.isEmpty()) {
            g.drawString(font, PanelText.CONTRACT_BOARD_EMPTY, content.x() + 4, y + 2, INK, false);
            g.drawString(font, clip(font, PanelText.CONTRACT_BOARD_HINT, content.width() - 8), content.x() + 4,
                    y + 14, SECONDARY, false);
            return;
        }
        int boardRows = contractRowsPerPage(content, CONTRACT_ROW + 3);
        int pages = Math.max(1, (rows.size() + boardRows - 1) / boardRows);
        boardPage = Math.min(boardPage, pages - 1);
        int start = boardPage * boardRows;
        for (int index = start; index < Math.min(start + boardRows, rows.size()); index++) {
            PanelPayload.Contract row = rows.get(index);
            MenuLayout.Rect box = new MenuLayout.Rect(content.x(), y, content.width(), CONTRACT_ROW);
            g.fill(box.x(), box.y(), box.right(), box.bottom(), HIGHLIGHT);
            border(g, box, BORDER);
            int chip = font.width(String.format(PanelText.CONTRACT_REWARD, row.escrow())) + 8;
            int textWidth = box.width() - 12 - Math.max(chip, contracts.canTake() ? 74 : 0);
            g.drawString(font, clip(font, row.title(), textWidth), box.x() + 4, box.y() + 4, INK, false);
            String meta = row.hint() + " · " + row.target()
                    + (row.person().isEmpty() ? "" : " · " + String.format(PanelText.CONTRACT_FROM, row.person()));
            g.drawString(font, clip(font, meta, textWidth), box.x() + 4, box.y() + 16, SECONDARY, false);
            contractReward(g, font, box, row.escrow());
            if (contracts.canTake()) {
                MenuLayout.Rect take = button(box.right() - 58, box.y() + 21, 54, 15);
                drawButton(g, font, take, PanelText.CONTRACT_TAKE, true, true, mouseX, mouseY,
                        () -> panel(PanelAction.QUEST_TAKE, row.title()));
            }
            y += CONTRACT_ROW + 3;
        }
        if (pages > 1) contractPager(g, font, content, pages, boardPage, true, mouseX, mouseY);
    }

    /** One row on the board or in "Kontrakku": a title, its detail, the escrow, and the one action it allows. */
    private void drawContractMine(GuiGraphics g, Font font, MenuLayout.Rect content, PanelPayload.Contracts contracts,
            int mouseX, int mouseY, int y) {
        List<MineRow> rows = new ArrayList<>();
        for (PanelPayload.Contract row : contracts.taken()) rows.add(new MineRow(row, false));
        for (PanelPayload.Contract row : contracts.published()) rows.add(new MineRow(row, true));
        if (rows.isEmpty()) {
            g.drawString(font, PanelText.CONTRACT_MINE_EMPTY, content.x() + 4, y + 2, INK, false);
            g.drawString(font, clip(font, PanelText.CONTRACT_MINE_HINT, content.width() - 8), content.x() + 4,
                    y + 14, SECONDARY, false);
            return;
        }
        int mineRows = contractRowsPerPage(content, CONTRACT_MINE_ROW + 3);
        int pages = Math.max(1, (rows.size() + mineRows - 1) / mineRows);
        minePage = Math.min(minePage, pages - 1);
        int start = minePage * mineRows;
        for (int index = start; index < Math.min(start + mineRows, rows.size()); index++) {
            MineRow entry = rows.get(index);
            PanelPayload.Contract row = entry.contract();
            MenuLayout.Rect box = new MenuLayout.Rect(content.x(), y, content.width(), CONTRACT_MINE_ROW);
            g.fill(box.x(), box.y(), box.right(), box.bottom(), HIGHLIGHT);
            border(g, box, BORDER);
            boolean action = entry.published() ? contracts.canCancel() : contracts.canTake();
            int chip = font.width(String.format(PanelText.CONTRACT_REWARD, row.escrow())) + 8;
            int textWidth = box.width() - 12 - Math.max(chip, action ? 76 : 0);
            g.drawString(font, clip(font, row.title(), textWidth), box.x() + 4, box.y() + 4, INK, false);
            String meta;
            if (entry.published()) {
                meta = row.taken()
                        ? String.format(PanelText.CONTRACT_TAKEN_BY, row.person().isEmpty() ? "?" : row.person())
                        : PanelText.CONTRACT_WAITING;
            } else {
                meta = row.hint() + " · " + String.format(PanelText.CONTRACT_PROGRESS,
                        Math.min(row.progress(), row.target()), row.target());
            }
            g.drawString(font, clip(font, meta, textWidth), box.x() + 4, box.y() + 16, SECONDARY, false);
            if (!entry.published()) {
                // A published row has no progress of the viewer's own to show; a waiting contract draws no bar.
                g.fill(box.x() + 4, box.y() + 27, box.right() - 4, box.y() + 31, INSET);
                g.fill(box.x() + 4, box.y() + 27, box.x() + 4 + (box.width() - 8) * row.percent() / 100,
                        box.y() + 31, ACCENT);
            }
            contractReward(g, font, box, row.escrow());
            if (action) {
                if (entry.published()) {
                    boolean asking = row.title().equals(cancelConfirm);
                    MenuLayout.Rect cancel = button(box.right() - 72, box.y() + 22, 68, 16);
                    drawButton(g, font, cancel,
                            asking ? PanelText.CONTRACT_CANCEL_CONFIRM : PanelText.CONTRACT_CANCEL, false, true,
                            mouseX, mouseY, () -> {
                                if (!asking) {
                                    cancelConfirm = row.title();
                                    return;
                                }
                                cancelConfirm = "";
                                panel(PanelAction.QUEST_CANCEL, row.title());
                            });
                } else {
                    MenuLayout.Rect release = button(box.right() - 58, box.y() + 22, 54, 16);
                    drawButton(g, font, release, PanelText.CONTRACT_RELEASE, false, true, mouseX, mouseY,
                            () -> panel(PanelAction.QUEST_RELEASE, row.title()));
                }
            }
            y += CONTRACT_MINE_ROW + 3;
        }
        if (pages > 1) contractPager(g, font, content, pages, minePage, false, mouseX, mouseY);
    }

    /** The publish form. Its fields keep a draft locally; only the final button spends anything. */
    private void drawContractPublish(GuiGraphics g, Font font, MenuLayout.Rect content,
            PanelPayload.Contracts contracts, int mouseX, int mouseY, int y) {
        if (!contracts.canPublish()) {
            g.drawString(font, PanelText.CONTRACT_NO_PERMISSION, content.x() + 4, y + 2, DANGER, false);
            return;
        }
        int fieldWidth = content.width();
        // A short page gives each field a thinner line instead of pushing the summary onto the last one.
        int rowHeight = content.height() >= 200 ? 20 : 17;
        y = contractField(g, font, content, fieldWidth, y, rowHeight, PanelText.CONTRACT_TITLE,
                draftTitle.isEmpty() ? PanelText.CONTRACT_UNSET : draftTitle, PanelText.CONTRACT_CHANGE, mouseX, mouseY,
                () -> openField("title", PanelText.CONTRACT_TITLE_HINT, draftTitle));
        y = contractField(g, font, content, fieldWidth, y, rowHeight, PanelText.CONTRACT_KIND,
                PanelText.kindLabel(draftKind), PanelText.CONTRACT_NEXT, mouseX, mouseY, this::nextKind);
        y = contractField(g, font, content, fieldWidth, y, rowHeight, PanelText.CONTRACT_SUBJECT, draftSubject,
                PanelText.CONTRACT_CHANGE, mouseX, mouseY,
                () -> openField("subject", PanelText.CONTRACT_SUBJECT_HINT, draftSubject));
        y = contractField(g, font, content, fieldWidth, y, rowHeight, PanelText.CONTRACT_TARGET,
                String.valueOf(draftTarget), PanelText.CONTRACT_CHANGE, mouseX, mouseY,
                () -> openField("target", PanelText.CONTRACT_TARGET_HINT, String.valueOf(draftTarget)));
        y = contractField(g, font, content, fieldWidth, y, rowHeight, PanelText.CONTRACT_ESCROW,
                String.format(PanelText.CONTRACT_REWARD, draftEscrow), PanelText.CONTRACT_CHANGE, mouseX, mouseY,
                () -> openField("escrow", PanelText.CONTRACT_ESCROW_HINT, String.valueOf(draftEscrow)));

        if (content.height() >= 200) {
            g.drawString(font, clip(font, PanelText.CONTRACT_SCOPE_HINT, content.width() - 8), content.x() + 2,
                    y + 2, SECONDARY, false);
            g.drawString(font, clip(font, PanelText.CONTRACT_PUBLISH_HINT, content.width() - 8), content.x() + 2,
                    y + 13, SECONDARY, false);
            y += 24;
        } else {
            y += 2;
        }

        MenuLayout.Rect summary = new MenuLayout.Rect(content.x(), y, content.width(), 18);
        g.fill(summary.x(), summary.y(), summary.right(), summary.bottom(), ZONE);
        border(g, summary, BORDER);
        if (contracts.walletReady()) {
            long after = Math.max(0L, contracts.balance() - draftEscrow);
            g.drawString(font, clip(font, String.format(PanelText.CONTRACT_SUMMARY, draftEscrow, contracts.balance(),
                    after), summary.width() - 8), summary.x() + 4, summary.y() + 5, INK, false);
        } else {
            g.drawString(font, clip(font, PanelText.CONTRACT_WALLET_NOT_READY, summary.width() - 8),
                    summary.x() + 4, summary.y() + 5, DANGER, false);
        }
        boolean ready = contracts.walletReady() && draftTitle.trim().length() >= 3
                && draftTitle.trim().length() <= 48 && draftTarget >= 1 && draftEscrow >= 1;
        MenuLayout.Rect publish = button(content.right() - 122, summary.bottom() + 4, 122, 18);
        drawButton(g, font, publish, PanelText.CONTRACT_PUBLISH, true, ready, mouseX, mouseY,
                () -> panel(PanelAction.QUEST_PUBLISH, publishTarget()));
    }

    private int contractField(GuiGraphics g, Font font, MenuLayout.Rect content, int width, int y, int height,
            String label, String value, String buttonLabel, int mouseX, int mouseY, Runnable action) {
        MenuLayout.Rect row = new MenuLayout.Rect(content.x(), y, width, height);
        g.fill(row.x(), row.bottom() - 1, row.right(), row.bottom(), INSET);
        int textY = row.y() + (height - 8) / 2;
        g.drawString(font, label, row.x() + 2, textY, SECONDARY, false);
        g.drawString(font, clip(font, value, row.width() - 70 - 62), row.x() + 70, textY, INK, false);
        MenuLayout.Rect change = button(row.right() - 58, row.y() + (height - 16) / 2, 56, 16);
        drawButton(g, font, change, buttonLabel, false, true, mouseX, mouseY, action);
        return y + height + 1;
    }

    private void nextKind() {
        int index = 0;
        for (int i = 0; i < PUBLISH_KINDS.length; i++) {
            if (PUBLISH_KINDS[i] == draftKind) {
                index = i;
                break;
            }
        }
        draftKind = PUBLISH_KINDS[(index + 1) % PUBLISH_KINDS.length];
    }

    private String publishTarget() {
        return draftKind.name() + "|" + draftTarget + "|" + draftEscrow + "|" + draftSubject + "|" + draftTitle;
    }

    /** The escrow chip in the top-right corner of a contract row. */
    private void contractReward(GuiGraphics g, Font font, MenuLayout.Rect box, long escrow) {
        String reward = String.format(PanelText.CONTRACT_REWARD, escrow);
        int width = font.width(reward) + 8;
        g.fill(box.right() - width - 4, box.y() + 3, box.right() - 4, box.y() + 14, ACCENT);
        g.drawString(font, reward, box.right() - width, box.y() + 5, ACCENT_TEXT, false);
    }

    /** How many contract rows fit between the tab bar and the pager, at this page height. */
    private static int contractRowsPerPage(MenuLayout.Rect content, int rowStep) {
        return Math.max(1, (content.height() - 23 - 20) / Math.max(1, rowStep));
    }

    private void contractPager(GuiGraphics g, Font font, MenuLayout.Rect content, int pages, int current,
            boolean board, int mouseX, int mouseY) {
        MenuLayout.Rect prev = button(content.x(), content.bottom() - 16, 26, 15);
        MenuLayout.Rect next = button(content.x() + 30, content.bottom() - 16, 26, 15);
        drawButton(g, font, prev, "<", false, current > 0, mouseX, mouseY,
                () -> { if (board) boardPage = Math.max(0, boardPage - 1); else minePage = Math.max(0, minePage - 1); });
        drawButton(g, font, next, ">", false, current + 1 < pages, mouseX, mouseY,
                () -> { if (board) boardPage++; else minePage++; });
        g.drawString(font, (current + 1) + " / " + pages, content.x() + 62, content.bottom() - 12, SECONDARY, false);
    }

    private record MineRow(PanelPayload.Contract contract, boolean published) { }

    private void drawTax(GuiGraphics g, Font font, MenuLayout layout, PanelPayload.Tax tax, int mouseX, int mouseY) {
        MenuLayout.Rect content = layout.content();
        int y = content.y();
        if (tax.invoices().isEmpty() && tax.arrears() == 0) {
            card(g, font, content, y, PanelText.TAX_CLEAR, PanelText.TAX_CLEAR_SUB, null, ACCENT);
        } else {
            MenuLayout.Rect box = new MenuLayout.Rect(content.x(), y, content.width(), 44);
            g.fill(box.x(), box.y(), box.right(), box.bottom(), tax.suspendedClaims() > 0 ? 0xFFEDE3D6 : HIGHLIGHT);
            border(g, box, tax.suspendedClaims() > 0 ? 0xFF8A5A2A : BORDER);
            g.drawString(font, String.format(PanelText.TAX_ARREARS, tax.arrears()), box.x() + 5, box.y() + 5, INK, false);
            String suspended = tax.suspendedClaims() > 0
                    ? String.format(PanelText.TAX_SUSPENDED, tax.suspendedClaims())
                    : PanelText.TAX_SUSPENDED_NONE;
            g.drawString(font, suspended, box.x() + 5, box.y() + 17,
                    tax.suspendedClaims() > 0 ? DANGER : SECONDARY, false);
            if (tax.arrears() > 0) {
                MenuLayout.Rect pay = button(box.right() - 84, box.y() + 24, 78, 17);
                drawButton(g, font, pay, String.format(PanelText.TAX_PAY, tax.arrears()), true, true, mouseX, mouseY,
                        () -> panel(PanelAction.TAX_PAY, ""));
            }
            y += 48;
        }

        if (!tax.invoices().isEmpty()) {
            y = section(g, font, content, y, PanelText.TAX_TITLE);
            int pages = Math.max(1, (tax.invoices().size() + INVOICE_ROWS - 1) / INVOICE_ROWS);
            invoicePage = Math.min(invoicePage, pages - 1);
            int start = invoicePage * INVOICE_ROWS;
            Instant now = Instant.now();
            for (int index = start; index < Math.min(start + INVOICE_ROWS, tax.invoices().size()); index++) {
                PanelPayload.Invoice invoice = tax.invoices().get(index);
                MenuLayout.Rect row = new MenuLayout.Rect(content.x(), y, content.width(), ROW);
                g.fill(row.x(), row.y(), row.right(), row.y() + 1, BORDER);
                g.drawString(font, clip(font, invoice.label(), row.width() - 132), row.x() + 3, row.y() + 6, INK, false);
                String due = dueLabel(invoice, now);
                g.drawString(font, due, row.right() - 46 - font.width(due), row.y() + 6,
                        invoice.overdue() ? DANGER : SECONDARY, false);
                String amount = String.valueOf(invoice.amount());
                g.drawString(font, amount, row.right() - 3 - font.width(amount), row.y() + 6,
                        invoice.overdue() ? DANGER : INK, false);
                y += ROW;
            }
            if (pages > 1) y = pager(g, font, content, y, invoicePage, pages, mouseX, mouseY, false);
        }

        // The autodebit switch, at the bottom where it reads as a setting rather than an action.
        MenuLayout.Rect toggle = new MenuLayout.Rect(content.x(), content.bottom() - 18, content.width(), 16);
        g.drawString(font, PanelText.TAX_AUTODEBIT, toggle.x() + 2, toggle.y() + 4, INK, false);
        String state = tax.autodebit() ? PanelText.TAX_AUTODEBIT_ON : PanelText.TAX_AUTODEBIT_OFF;
        int width = font.width(state) + 10;
        g.fill(toggle.right() - width, toggle.y(), toggle.right(), toggle.y() + 14, tax.autodebit() ? ACCENT : INSET);
        g.drawString(font, state, toggle.right() - width + 5, toggle.y() + 3,
                tax.autodebit() ? ACCENT_TEXT : INK, false);
        target(toggle, () -> panel(tax.autodebit() ? PanelAction.TAX_AUTODEBIT_OFF : PanelAction.TAX_AUTODEBIT_ON, ""));
    }

    private void drawClaims(GuiGraphics g, Font font, MenuLayout layout, PanelPayload.Claims claims, int mouseX,
            int mouseY) {
        MenuLayout.Rect content = layout.content();
        int y = content.y();

        // Allowance first: it is the number that decides whether the next claim is free.
        String allowance = String.format(PanelText.CLAIMS_ALLOWANCE, claims.usedBlocks(), claims.freeBlocks());
        g.drawString(font, allowance, content.x() + 2, y + 5, INK, false);
        if (claims.canAdd()) {
            MenuLayout.Rect add = button(content.right() - 112, y, 112, 18);
            drawButton(g, font, add, PanelText.CLAIMS_ADD, true, true, mouseX, mouseY,
                    () -> panel(PanelAction.CLAIM_NEW, ""));
        }
        y += 20;
        int percent = claims.freeBlocks() <= 0 ? 100
                : (int) Math.min(100, claims.usedBlocks() * 100 / claims.freeBlocks());
        g.fill(content.x(), y, content.right(), y + 5, INSET);
        g.fill(content.x(), y, content.x() + content.width() * percent / 100, y + 5,
                percent >= 100 ? 0xFF8A5A2A : ACCENT);
        y += 9;

        int stripHeight = 22;
        int listBottom = content.bottom() - stripHeight - 3;
        if (claims.rows().isEmpty()) {
            g.drawString(font, PanelText.CLAIMS_EMPTY, content.x() + 4, y + 4, INK, false);
            g.drawString(font, PanelText.CLAIMS_EMPTY_HINT, content.x() + 4, y + 16, SECONDARY, false);
        } else {
            // Keep a selected row's full action strip on the page, even if it was the last collapsed row that fit.
            int start = 0;
            if (!selectedClaim.isEmpty()) {
                for (int i = 0; i < claims.rows().size(); i++) {
                    if (!claimTarget(claims.rows().get(i)).equals(selectedClaim)) continue;
                    int preceding = Math.max(0, (listBottom - y - CLAIM_ROW_OPEN) / (CLAIM_ROW + CLAIM_ROW_GAP));
                    start = Math.max(0, i - preceding);
                    break;
                }
            }
            for (int i = start; i < claims.rows().size(); i++) {
                PanelPayload.Claim claim = claims.rows().get(i);
                String target = claimTarget(claim);
                boolean open = target.equals(selectedClaim);
                int height = open ? CLAIM_ROW_OPEN : CLAIM_ROW;
                if (y + height > listBottom) break;
                MenuLayout.Rect box = new MenuLayout.Rect(content.x(), y, content.width(), height);
                g.fill(box.x(), box.y(), box.right(), box.bottom(), claim.suspended() ? 0xFFEDE3D6 : HIGHLIGHT);
                border(g, box, open ? ACCENT : claim.suspended() ? 0xFF8A5A2A : BORDER);
                String size = String.format(PanelText.CLAIMS_AREA, claim.width(), claim.depth());
                g.drawString(font, size, box.x() + 5, box.y() + 4, INK, false);
                String dim = claim.dimension().startsWith("minecraft:")
                        ? claim.dimension().substring("minecraft:".length()) : claim.dimension();
                g.drawString(font, dim, box.x() + 9 + font.width(size), box.y() + 4, SECONDARY, false);
                String meta = claim.minX() + ", " + claim.minZ() + " · "
                        + (claim.trusted() == 0
                                ? PanelText.CLAIMS_NO_TRUST
                                : String.format(PanelText.CLAIMS_TRUST, claim.trusted()));
                g.drawString(font, clip(font, meta, box.width() - 24), box.x() + 5, box.y() + 16, SECONDARY, false);
                g.drawString(font, open ? "⌄" : "›", box.right() - 12, box.y() + 12, SECONDARY, false);
                if (claim.suspended()) {
                    g.drawString(font, String.format(PanelText.CLAIMS_SUSPENDED, claim.arrears()),
                            box.x() + 5, box.y() + 27, DANGER, false);
                }
                // The card is behind its buttons, so register it first for reverse-order hit testing.
                target(box, () -> {
                    selectedClaim = open ? "" : target;
                    releaseConfirm = "";
                });
                if (open) {
                    int actionsY = box.y() + 40;
                    MenuLayout.Rect trust = button(box.x() + 5, actionsY, 96, 16);
                    drawButton(g, font, trust, PanelText.CLAIMS_TRUST_ADD, false, true, mouseX, mouseY,
                            () -> openForm(PanelAction.CLAIM_TRUST, target + "|"));
                    boolean asking = target.equals(releaseConfirm);
                    MenuLayout.Rect release = button(trust.right() + 6, actionsY, 70, 16);
                    drawButton(g, font, release, asking ? PanelText.CLAIMS_RELEASE_CONFIRM : PanelText.CLAIMS_RELEASE,
                            false, true, mouseX, mouseY, () -> {
                                if (!asking) {
                                    releaseConfirm = target;
                                    return;
                                }
                                if (!target.equals(releaseConfirm)) return;
                                releaseConfirm = "";
                                panel(PanelAction.CLAIM_RELEASE, target);
                            });
                }
                y += height + CLAIM_ROW_GAP;
            }
        }

        // Tax as one strip: the only tax facts a claim page needs.
        MenuLayout.Rect strip = new MenuLayout.Rect(content.x(), content.bottom() - stripHeight, content.width(),
                stripHeight);
        g.fill(strip.x(), strip.y(), strip.right(), strip.bottom(), claims.suspended() > 0 ? 0xFFEDE3D6 : ZONE);
        border(g, strip, claims.suspended() > 0 ? 0xFF8A5A2A : BORDER);
        String owed = claims.arrears() > 0
                ? String.format(PanelText.CLAIMS_TAX_OWED, claims.arrears())
                : PanelText.CLAIMS_TAX_CLEAR;
        if (claims.suspended() > 0) owed += String.format(PanelText.CLAIMS_TAX_SUSPENDED, claims.suspended());
        g.drawString(font, owed, strip.x() + 5, strip.y() + 7,
                claims.arrears() > 0 ? DANGER : SECONDARY, false);
        String switchLabel = PanelText.CLAIMS_AUTODEBIT + ": "
                + (claims.autodebit() ? PanelText.TAX_AUTODEBIT_ON : PanelText.TAX_AUTODEBIT_OFF);
        int switchWidth = font.width(switchLabel) + 8;
        g.drawString(font, switchLabel, strip.right() - switchWidth, strip.y() + 7, INK, false);
        target(new MenuLayout.Rect(strip.right() - switchWidth - 2, strip.y(), switchWidth + 2, strip.height()),
                () -> panel(claims.autodebit() ? PanelAction.TAX_AUTODEBIT_OFF : PanelAction.TAX_AUTODEBIT_ON, ""));
        if (claims.arrears() > 0) {
            MenuLayout.Rect pay = button(strip.x() + 5, strip.y() + 2, 58, 17);
            drawButton(g, font, pay, PanelText.TAX_PAY_SHORT, true, true, mouseX, mouseY,
                    () -> panel(PanelAction.TAX_PAY, ""));
        }
    }

    /** The wire form of one claim: dimension and four bounds, joined so one string carries it. */
    static String claimTarget(PanelPayload.Claim claim) {
        return claim.dimension() + "|" + claim.minX() + "|" + claim.minZ() + "|" + claim.maxX() + "|"
                + claim.maxZ();
    }

    // ---------------------------------------------------------------------------------------------------------
    // Clicks
    // ---------------------------------------------------------------------------------------------------------

    /**
     * The topmost control under the pointer, or nothing.
     *
     * <p>The list is rebuilt on every frame, in draw order, so the last match is the one drawn on top — which is the
     * one a player sees under the cursor.
     */
    boolean click(double mouseX, double mouseY) {
        if (formOpen()) return false;
        for (int index = targets.size() - 1; index >= 0; index--) {
            Target target = targets.get(index);
            if (!target.rect().contains(mouseX, mouseY)) continue;
            target.action().run();
            return true;
        }
        confirm = null;
        releaseConfirm = "";
        cancelConfirm = "";
        return false;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Small drawing helpers
    // ---------------------------------------------------------------------------------------------------------

    private int card(GuiGraphics g, Font font, MenuLayout.Rect content, int y, String title, String subtitle,
            String extra, int titleColour) {
        MenuLayout.Rect box = new MenuLayout.Rect(content.x(), y, content.width(), extra == null ? 34 : 44);
        g.fill(box.x(), box.y(), box.right(), box.bottom(), HIGHLIGHT);
        border(g, box, BORDER);
        g.drawString(font, title, box.x() + 5, box.y() + 4, titleColour, false);
        if (subtitle != null && !subtitle.isEmpty()) {
            g.drawString(font, subtitle, box.x() + 5, box.y() + 15, SECONDARY, false);
        }
        if (extra != null) {
            g.drawString(font, extra, box.x() + 5, box.y() + 27, SECONDARY, false);
        }
        return box.bottom() + 4;
    }

    private int section(GuiGraphics g, Font font, MenuLayout.Rect content, int y, String label) {
        g.drawString(font, label.toUpperCase(Locale.ROOT), content.x() + 2, y, SECONDARY, false);
        return y + 11;
    }

    private int pager(GuiGraphics g, Font font, MenuLayout.Rect content, int y, int page, int pages, int mouseX,
            int mouseY, boolean quest) {
        MenuLayout.Rect prev = button(content.x(), content.bottom() - 16, 26, 15);
        MenuLayout.Rect next = button(content.x() + 30, content.bottom() - 16, 26, 15);
        drawButton(g, font, prev, "<", false, page > 0, mouseX, mouseY,
                () -> { if (quest) questPage = Math.max(0, questPage - 1); else invoicePage = Math.max(0, invoicePage - 1); });
        drawButton(g, font, next, ">", false, page + 1 < pages, mouseX, mouseY,
                () -> { if (quest) questPage++; else invoicePage++; });
        g.drawString(font, (page + 1) + " / " + pages, content.x() + 62, content.bottom() - 12, SECONDARY, false);
        return y;
    }

    private static MenuLayout.Rect button(int x, int y, int width, int height) {
        return new MenuLayout.Rect(x, y, width, height);
    }

    /** "lewat 3 hari" / "12 hari lagi", from the invoice's own due date. */
    private static String dueLabel(PanelPayload.Invoice invoice, Instant now) {
        long seconds = invoice.dueEpochSecond() - now.getEpochSecond();
        if (seconds <= 0) {
            long days = Math.max(1, java.time.Duration.ofSeconds(-seconds).toDays());
            return String.format(PanelText.TAX_OVERDUE, days);
        }
        long days = java.time.Duration.ofSeconds(seconds).toDays();
        return days <= 0 ? PanelText.TAX_DUE_TODAY : String.format(PanelText.TAX_DUE_IN, days);
    }

    private void drawButton(GuiGraphics g, Font font, MenuLayout.Rect r, String label, boolean primary, boolean active,
            int mouseX, int mouseY, Runnable action) {
        boolean hover = r.contains(mouseX, mouseY);
        int surface = !active ? INSET : primary ? ACCENT : (hover ? ZONE : HIGHLIGHT);
        int ink = !active ? SECONDARY : primary ? ACCENT_TEXT : INK;
        g.fill(r.x(), r.y(), r.right(), r.bottom(), surface);
        border(g, r, active ? BORDER : INSET);
        String text = font.width(label) > r.width() - 6
                ? font.plainSubstrByWidth(label, Math.max(0, r.width() - 10)) + "..." : label;
        g.drawString(font, text, r.x() + (r.width() - font.width(text)) / 2,
                r.y() + (r.height() - font.lineHeight) / 2 + 1, ink, false);
        if (active && action != null) target(r, action);
    }

    private void target(MenuLayout.Rect rect, Runnable action) {
        targets.add(new Target(rect, action));
    }

    private void panel(PanelAction action, String value) {
        releaseConfirm = "";
        sent = action;
        if (actions != null) actions.panel(action, value);
    }

    private void page(PanelPage next) {
        if (actions != null) actions.page(next);
    }

    private void drawLines(GuiGraphics g, Font font, MenuLayout.Rect content, List<String> lines, int colour) {
        int y = content.y() + 4;
        for (String line : lines) {
            for (var wrapped : font.split(Component.literal(line), content.width() - 8)) {
                g.drawString(font, wrapped, content.x() + 4, y, colour, false);
                y += font.lineHeight + 2;
            }
        }
    }

    private static String clip(Font font, String text, int width) {
        if (text == null || text.isEmpty()) return "";
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - 8)) + "...";
    }

    private static void border(GuiGraphics g, MenuLayout.Rect r, int colour) {
        g.fill(r.x(), r.y(), r.right(), r.y() + 1, colour);
        g.fill(r.x(), r.bottom() - 1, r.right(), r.bottom(), colour);
        g.fill(r.x(), r.y(), r.x() + 1, r.bottom(), colour);
        g.fill(r.right() - 1, r.y(), r.right(), r.bottom(), colour);
    }
}
