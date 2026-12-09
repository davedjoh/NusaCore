package com.dave.nusacore.core.panel;

/**
 * One intent a panel page may send. Ordinals are part of the panel action protocol.
 *
 * <p>Every action is a request, never a decision: the server resolves the guild, the role, the price, the contract's
 * owner and the balance inside the write transaction. The panel adds no new permission node — it reuses the ones the
 * commands check.
 */
public enum PanelAction {
    GUILD_CREATE,
    GUILD_INVITE,
    GUILD_ACCEPT,
    GUILD_LEAVE,
    GUILD_KICK,
    GUILD_TRANSFER,
    GUILD_RENAME,
    GUILD_DESCRIBE,
    GUILD_DISBAND,
    TAX_PAY,
    TAX_AUTODEBIT_ON,
    TAX_AUTODEBIT_OFF,
    /** Ask the server for a claim wand. */
    CLAIM_NEW,
    /** Release one claim the player owns. The target is the claim key. */
    CLAIM_RELEASE,
    /** Trust one player on one claim. The target is {@code key|name}. */
    CLAIM_TRUST,
    /** Remove one player's trust on one claim. The target is {@code key|name}. */
    CLAIM_UNTRUST,
    /** Send Scrip to another player from the profile page. The target is {@code name|playerId|amount}. */
    PAY_SEND,
    /** Take an open contract from the board. The target is its title. */
    QUEST_TAKE,
    /** Put a held contract back on the board. The target is its title. */
    QUEST_RELEASE,
    /** Cancel a contract the viewer published and refund its escrow. The target is its title. */
    QUEST_CANCEL,
    /** Publish a contract. The target is {@code kind|target|escrow|subject|title}. */
    QUEST_PUBLISH;

    public static PanelAction of(int ordinal) {
        PanelAction[] values = values();
        if (ordinal < 0 || ordinal >= values.length) throw new IllegalArgumentException("Bad action " + ordinal);
        return values[ordinal];
    }

    /** True when the action needs a player name in the request's target. */
    public boolean needsName() {
        return this == GUILD_INVITE || this == GUILD_KICK || this == GUILD_TRANSFER || this == GUILD_ACCEPT;
    }

    /** True when the action needs a free-text value in the request's target. */
    public boolean needsText() {
        return this == GUILD_RENAME || this == GUILD_DESCRIBE || this == GUILD_CREATE
                || this == CLAIM_RELEASE || this == CLAIM_TRUST || this == CLAIM_UNTRUST
                || this == PAY_SEND || isQuest();
    }

    /** True when the action spends Scrip and must name its price before the click. */
    public boolean costs() {
        return this == GUILD_CREATE || this == GUILD_RENAME || this == GUILD_DESCRIBE
                || this == QUEST_PUBLISH;
    }

    public boolean isTax() {
        return this == TAX_PAY || this == TAX_AUTODEBIT_ON || this == TAX_AUTODEBIT_OFF;
    }

    /** True when the action belongs to the contract page. */
    public boolean isQuest() {
        return this == QUEST_TAKE || this == QUEST_RELEASE || this == QUEST_CANCEL || this == QUEST_PUBLISH;
    }

    /** True when the action belongs to the claim page. */
    public boolean isClaim() {
        return this == CLAIM_NEW || this == CLAIM_RELEASE || this == CLAIM_TRUST || this == CLAIM_UNTRUST;
    }

    public boolean belongsTo(PanelPage page) {
        if (isClaim()) return page == PanelPage.CLAIMS;
        if (isTax()) return page == PanelPage.CLAIMS || page == PanelPage.TAX;
        if (isQuest()) return page == PanelPage.CONTRACTS;
        return page == (this == PAY_SEND ? PanelPage.PROFILE : PanelPage.GUILD);
    }
}
