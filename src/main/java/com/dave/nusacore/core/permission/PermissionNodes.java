package com.dave.nusacore.core.permission;

import java.util.Objects;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;

import me.lucko.fabric.api.permissions.v0.Permissions;
import net.minecraft.commands.CommandSourceStack;

/**
 * The single registry of NusaCore permission nodes.
 *
 * <p>Nodes use the {@code nusacore.<module>.<action>} layout so LuckPerms can grant them individually.
 *
 * <p>Fallback: the Fabric Permissions API invokes its provider event and returns {@code TriState.DEFAULT} when
 * no provider answers. Every NusaCore node treats that as denied, so with LuckPerms absent the commands stay
 * locked instead of open. No node is granted by default and there is no operator bypass; the node has to be
 * granted to a LuckPerms group or user. LuckPerms operators are not exempt either, because the gate checks the
 * node rather than the vanilla permission level.
 */
public final class PermissionNodes {
    /** Fallback used when no permission provider (for example LuckPerms) supplies a value. */
    public static final boolean DEFAULT_DENIED = false;

    /** Allows {@code /lobby}, the teleport to the Overworld world spawn. */
    public static final String SPAWN_LOBBY = "nusacore.spawn.lobby";

    /** Allows a player to move the vanilla Overworld spawn with {@code /setlobby}. */
    public static final String SPAWN_SET_LOBBY = "nusacore.spawn.setlobby";

    /** Allows {@code /claim}, claiming the player's current chunk. */
    public static final String CLAIM_CREATE = "nusacore.claim.create";

    /** Allows {@code /unclaim}, releasing the player's own claim. */
    public static final String CLAIM_UNCLAIM = "nusacore.claim.unclaim";

    /** Allows {@code /trust} and {@code /untrust} on the player's own claim. */
    public static final String CLAIM_TRUST = "nusacore.claim.trust";

    /** Allows creating and removing administrator claims through {@code /claim admin}. */
    public static final String CLAIM_ADMIN = "nusacore.claim.admin";

    /**
     * Skips claim protection. This is the one bypass node named in the project specification.
     *
     * <p>It is deliberately separate from {@link #CLAIM_ADMIN}: bypassing protection never grants the right to
     * create, remove, or manage a claim.
     */
    public static final String CLAIM_BYPASS = "nusacore.admin.bypass";

    /** Allows opening the read-only claim screen through {@code /menu}. */
    public static final String MENU_OPEN = "nusacore.menu.open";

    /**
     * Allows the NusaCore sidebar. Separate from {@link #MENU_OPEN} so a server can hand new players the menu without
     * turning on a persistent overlay, and so hiding the sidebar costs nothing when the node is missing.
     */
    public static final String HUD_VIEW = "nusacore.hud.land";

    /** Allows reading the executing player's Scrip balance. */
    public static final String CURRENCY_BALANCE = "nusacore.currency.balance";

    /** Allows granting Scrip to an online player. */
    public static final String CURRENCY_ADMIN_GRANT = "nusacore.currency.admin.grant";

    /** Node that opening the profile page requires. */
    public static final String PROFILE_VIEW = "nusacore.profile.view";

    /** Send Scrip to another online player with /pay. */
    public static final String CURRENCY_PAY = "nusacore.currency.pay";

    /** Allows founding a guild and paying its configured price. */
    public static final String GUILD_CREATE = "nusacore.guild.create";

    /** Allows reading a guild's about page and member list. */
    public static final String GUILD_INFO = "nusacore.guild.info";

    /** Allows listing every guild. */
    public static final String GUILD_LIST = "nusacore.guild.list";

    /** Allows inviting a player to the caller's guild. */
    public static final String GUILD_INVITE = "nusacore.guild.invite";

    /** Allows accepting or declining a pending invite. */
    public static final String GUILD_ACCEPT = "nusacore.guild.accept";

    /** Allows leaving a guild as a member. */
    public static final String GUILD_LEAVE = "nusacore.guild.leave";

    /** Allows the owner to remove a member. */
    public static final String GUILD_KICK = "nusacore.guild.kick";

    /** Allows the owner to move ownership to another member. */
    public static final String GUILD_TRANSFER = "nusacore.guild.transfer";

    /** Allows the owner to rename the guild and change its description. */
    public static final String GUILD_MANAGE = "nusacore.guild.manage";

    /** Allows the owner to disband the guild. */
    public static final String GUILD_DISBAND = "nusacore.guild.disband";

    /** Allows listing the quests offered on this server. */
    public static final String QUEST_LIST = "nusacore.quest.list";

    /** Allows reading one player's progress and point balance. */
    public static final String QUEST_INFO = "nusacore.quest.info";

    /** Allows an administrator to define, delete, and grant quest progress. */
    public static final String QUEST_ADMIN = "nusacore.quest.admin";

    /** Allows publishing a player contract. Safe for players: publishing costs Scrip and pays one taker. */
    public static final String QUEST_PUBLISH = "nusacore.quest.publish";

    /** Allows reading the contract board, taking a contract, and releasing one. */
    public static final String QUEST_TAKE = "nusacore.quest.take";

    /** Allows cancelling a contract you published. */
    public static final String QUEST_CANCEL = "nusacore.quest.cancel";

    /** Allows reading your own tax invoices and what you owe. */
    public static final String TAX_VIEW = "nusacore.tax.view";
    /** Allows paying your own tax invoices and changing your own autodebit setting. */
    public static final String TAX_PAY = "nusacore.tax.pay";

    /** Allows issuing due invoices on demand, for an administrator who does not want to wait for a cycle. */
    public static final String TAX_ADMIN = "nusacore.tax.admin";

    /** Allows selling items to a shop keeper and opening the shop screen. */
    public static final String SHOP_SELL = "nusacore.shop.sell";
    /** Allows placing and removing shop keepers. Grants no sale of its own. */
    public static final String SHOP_ADMIN = "nusacore.shop.admin";
    /** Allows editing the shared purchase catalog, separate from NPC placement and selling. */
    public static final String SHOP_CATALOG = "nusacore.shop.catalog";

    /** Skips the horse revival fee. For staff testing a horse without paying. */
    public static final String REVIVAL_EXEMPT = "nusacore.revival.exempt";

    /** Allows reading the executing player's own playtime from the vanilla play_time statistic. */
    public static final String PLAYTIME_VIEW = "nusacore.playtime.view";

    /**
     * Allows reading another online player's playtime with {@code /playtime <player>}. Separate from
     * {@link #PLAYTIME_VIEW} so a server can let players see their own hours without letting them read everyone else's.
     */
    public static final String PLAYTIME_OTHERS = "nusacore.playtime.others";

    /**
     * Allows {@code /economy stats}: the wallet distribution and the faucet/sink totals of the ledger. Staff only; the
     * report describes every player's balance, not the caller's.
     */
    public static final String ECONOMY_STATS = "nusacore.economy.stats";

    /** Reads one's own NusaID, and resolves someone else's by name. */
    public static final String IDENTITY_VIEW = "nusacore.identity.view";

    /** Moves an account link between identities, and revokes one. Deliberately not implied by any other node. */
    public static final String IDENTITY_ADMIN = "nusacore.identity.admin";

    /** Skips the horse cap. For staff testing without releasing a horse first. */
    public static final String HORSE_CAP_EXEMPT = "nusacore.horse.exempt";

    private PermissionNodes() {
    }

    /** Checks a node for a command source, denying when no provider answers. */
    public static boolean check(CommandSourceStack source, String node) {
        return Permissions.check(source, Objects.requireNonNull(node, "node"), DEFAULT_DENIED);
    }

    /**
     * Checks a node for a player entity, denying when no provider answers.
     *
     * <p>Protection runs on gameplay callbacks that have a player but no command source, so the same
     * default-deny fallback has to be reachable from an entity. LuckPerms resolves an entity through its player
     * adapter, so the node is the same one a command would check.
     */
    public static boolean check(net.minecraft.world.entity.Entity entity, String node) {
        return Permissions.check(entity, Objects.requireNonNull(node, "node"), DEFAULT_DENIED);
    }

    /** The message shown when a command is denied because the node is missing. */
    public static net.minecraft.network.chat.Component denied() {
        return MessageText.component(Messages.NO_PERMISSION);
    }
}
