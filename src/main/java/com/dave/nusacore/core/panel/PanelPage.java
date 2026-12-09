package com.dave.nusacore.core.panel;

/**
 * The pages the /menu rail can show.
 *
 * <p>{@link #RAIL} is the book navigation: claims, quests, contracts, guild. Other page ordinals remain on the
 * wire without adding bookmarks to the book.
 *
 * <p>Ordinals are part of the panel protocol: the rail index a client sends back is this ordinal, so reordering these
 * constants would silently open the wrong page. Add new pages at the end, never in the middle.
 */
public enum PanelPage {
    /** The chunk the player stands on. Claim data, its own channel. */
    LAND,
    /** The trusted list of that chunk. */
    ACCESS,
    /** Every claim the viewer owns, with its tax state. */
    CLAIMS,
    /** The viewer's guild: members, invites, and the owner's actions. */
    GUILD,
    /** The viewer's quests and progress. */
    QUEST,
    /** The viewer's invoices, arrears, and the autodebit switch. */
    TAX,
    /** The viewer's own identity and the online players they can pay. */
    PROFILE,
    /** Player-written contracts: the board, the viewer's takings, and their own postings. */
    CONTRACTS;

    /** The visible bookmarks, in the order used by the book UI. */
    public static final java.util.List<PanelPage> RAIL =
            java.util.List.of(CLAIMS, QUEST, CONTRACTS, GUILD);

    /** The pages this channel carries; LAND and ACCESS travel on the claim channel. */
    public boolean isPanel() {
        return this == CLAIMS || this == GUILD || this == QUEST || this == TAX || this == PROFILE
                || this == CONTRACTS;
    }

    public static PanelPage of(int ordinal) {
        PanelPage[] values = values();
        if (ordinal < 0 || ordinal >= values.length) throw new IllegalArgumentException("Bad page " + ordinal);
        return values[ordinal];
    }

    /** Rail label, resolved by the client from its message catalog rather than sent as text. */
    public String labelKey() {
        return "nusacore.menu.page." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
