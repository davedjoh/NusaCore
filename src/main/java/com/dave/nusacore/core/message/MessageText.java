package com.dave.nusacore.core.message;

import java.util.Map;

import net.minecraft.network.chat.Component;

/**
 * Key to text mapping behind {@link Messages}. It lives separately so the mapping can be read and tested
 * without building components, and so a future language file only has to replace this lookup.
 */
public final class MessageText {
    private static final Map<String, String> ENGLISH = Map.ofEntries(
            Map.entry(Messages.NO_PERMISSION, "You do not have permission to use this command."),
            Map.entry(Messages.PLAYERS_ONLY, "Only players can use this command."),
            Map.entry(Messages.LOBBY_NO_OVERWORLD, "Could not reach the Overworld. You were not teleported."),
            Map.entry(Messages.LOBBY_NO_SAFE_DESTINATION,
                    "No safe place near the world spawn was found. You were not teleported."),
            Map.entry(Messages.LOBBY_SUCCESS, "Teleported to the world spawn."),
            Map.entry(Messages.LOBBY_COUNTDOWN_STARTED,
                    "Teleporting to the world spawn in %s seconds. Do not move."),
            Map.entry(Messages.LOBBY_COUNTDOWN_TICK, "Teleporting in %s..."),
            Map.entry(Messages.LOBBY_ALREADY_PENDING, "A lobby teleport is already counting down."),
            Map.entry(Messages.LOBBY_COUNTDOWN_CANCELLED_MOVED, "Lobby teleport cancelled because you moved."),
            Map.entry(Messages.LOBBY_COUNTDOWN_CANCELLED_DIED, "Lobby teleport cancelled because you died."),
            Map.entry(Messages.LOBBY_COUNTDOWN_CANCELLED_DIMENSION,
                    "Lobby teleport cancelled because you changed dimension."),
            Map.entry(Messages.LOBBY_COUNTDOWN_CANCELLED_DENIED,
                    "Lobby teleport cancelled because you no longer have permission."),
            Map.entry(Messages.LOBBY_COUNTDOWN_CANCELLED_DISCONNECTED,
                    "Lobby teleport cancelled because you disconnected."),
            Map.entry(Messages.LOBBY_COUNTDOWN_SERVER_STOPPING,
                    "Lobby teleport cancelled because the server is stopping."),
            Map.entry(Messages.LOBBY_TELEPORT_FAILED, "The server could not move you. You were not teleported."),
            Map.entry(Messages.LOBBY_NOT_AVAILABLE, "You are no longer connected, so nothing was teleported."),
            Map.entry(Messages.SET_LOBBY_NOT_OVERWORLD, "Only players in the Overworld can set the lobby."),
            Map.entry(Messages.SET_LOBBY_OUT_OF_BOUNDS, "Your position is outside the valid world bounds."),
            Map.entry(Messages.SET_LOBBY_SUCCESS,
                    "Vanilla world spawn moved to (%s, %s, %s), facing %s degrees. /lobby now uses this spawn."),
            Map.entry(Messages.CLAIM_CREATED, "Claimed this chunk. This is your one free claim."),
            Map.entry(Messages.CLAIM_ALREADY_OWNED,
                    "You already own a claim. Each player gets one free chunk."),
            Map.entry(Messages.CLAIM_CHUNK_TAKEN, "This chunk is already claimed."),
            Map.entry(Messages.CLAIM_NOT_CLAIMED, "This chunk is not claimed."),
            Map.entry(Messages.CLAIM_NOT_OWNER, "Only the claim owner can do that."),
            Map.entry(Messages.CLAIM_REMOVED, "Unclaimed this chunk."),
            Map.entry(Messages.CLAIM_ADMIN_CREATED, "Created an administrator claim on this chunk."),
            Map.entry(Messages.CLAIM_ADMIN_REMOVED, "Removed the claim on this chunk."),
            Map.entry(Messages.CLAIM_STORAGE_UNAVAILABLE, "Claim storage is not available. Nothing was changed."),
            Map.entry(Messages.CLAIM_STORAGE_NOT_READY, "Claims are still loading. Try again shortly."),
            Map.entry(Messages.CLAIM_STORAGE_ERROR, "The claim change could not be saved. Nothing was changed."),
            Map.entry(Messages.CLAIM_TRUST_ADDED,
                    "Added that player to this claim's trusted list with the requested access."),
            Map.entry(Messages.CLAIM_TRUST_ALREADY,
                    "That player already has those permissions on this claim."),
            Map.entry(Messages.CLAIM_TRUST_REMOVED,
                    "Removed those permissions from that player on this claim."),
            Map.entry(Messages.CLAIM_TRUST_NOT_FOUND, "That player does not have those permissions here."),
            Map.entry(Messages.CLAIM_TRUST_SELF, "You cannot trust yourself."),
            Map.entry(Messages.CLAIM_TRUST_SCOPE, "Unknown trust scope. Use build, containers, or use."),
            Map.entry(Messages.CLAIM_PLAYER_NOT_FOUND, "Could not find a player named %s."),
            Map.entry(Messages.CLAIM_READY_LOADING, "Claims are loading. Nothing can be changed yet."),
            Map.entry(Messages.CLAIM_READY_UNAVAILABLE,
                    "Claim storage is unavailable on this server. Nothing can be changed."),
            Map.entry(Messages.CLAIM_READY_READY, "Claims are loaded."),
            Map.entry(Messages.CLAIM_OWNED, "This chunk is claimed by %s."),
            Map.entry(Messages.CLAIM_OWNED_ADMIN, "This chunk is an administrator claim."),
            Map.entry(Messages.CLAIM_OWNED_TRUSTED, "Trusted here: %s"),
            Map.entry(Messages.CLAIM_OWNED_NONE, "This chunk is unclaimed."),
            Map.entry(Messages.CLAIM_INSPECT_OWN, "This chunk is yours."),
            Map.entry(Messages.CLAIM_INSPECT_OTHER, "This chunk is claimed by another player."),
            Map.entry(Messages.CLAIM_BORDER_ON,
                    "Claim borders are on. Green is yours or a claim you are trusted in, orange is someone else's, "
                            + "white is administrator land."),
            Map.entry(Messages.CLAIM_BORDER_OFF, "Claim borders are off."),
            Map.entry(Messages.CURRENCY_BALANCE, "Your balance: %s Scrip."),
            Map.entry(Messages.CURRENCY_GRANTED, "Granted %s Scrip to %s. Their balance is now %s Scrip."),
            Map.entry(Messages.CURRENCY_STORAGE_LOADING, "Scrip storage is loading. Try again shortly."),
            Map.entry(Messages.CURRENCY_STORAGE_UNAVAILABLE, "Scrip storage is unavailable. Nothing was changed."),
            Map.entry(Messages.CURRENCY_STORAGE_ERROR, "The Scrip operation could not be completed."),
            Map.entry(Messages.CURRENCY_TARGET_OFFLINE, "That player must be online to receive a grant."),
            Map.entry(Messages.CURRENCY_GRANT_OVERFLOW, "That grant would exceed the maximum balance."),
            Map.entry(Messages.GUILD_CREATED, "Founded the guild %s for %s Scrip."),
            Map.entry(Messages.GUILD_DISBANDED, "Disbanded %s. %s Scrip was returned to the owner."),
            Map.entry(Messages.GUILD_RENAMED, "Renamed the guild to %s for %s Scrip."),
            Map.entry(Messages.GUILD_DESCRIPTION_CHANGED, "Updated the guild description for %s Scrip."),
            Map.entry(Messages.GUILD_INVITED, "Invited %s to %s."),
            Map.entry(Messages.GUILD_JOINED, "You joined %s."),
            Map.entry(Messages.GUILD_DECLINED, "Declined the invite to %s."),
            Map.entry(Messages.GUILD_LEFT, "You left %s."),
            Map.entry(Messages.GUILD_KICKED, "Removed %s from %s."),
            Map.entry(Messages.GUILD_OWNERSHIP_TRANSFERRED, "%s is now the owner of %s."),
            Map.entry(Messages.GUILD_NOT_CONFIGURED, "Guild %s is not configured on this server."),
            Map.entry(Messages.GUILD_STORAGE_LOADING, "Guild storage is loading. Try again shortly."),
            Map.entry(Messages.GUILD_STORAGE_UNAVAILABLE, "Guild storage is unavailable. Nothing was changed."),
            Map.entry(Messages.GUILD_STORAGE_ERROR, "The guild change could not be saved. Nothing was changed."),
            Map.entry(Messages.GUILD_NAME_INVALID,
                    "Guild names are 3 to 24 letters, digits, or underscores."),
            Map.entry(Messages.GUILD_NAME_TAKEN, "A guild named %s already exists."),
            Map.entry(Messages.GUILD_NAME_UNCHANGED, "That is already the guild name. Nothing was charged."),
            Map.entry(Messages.GUILD_DESCRIPTION_INVALID,
                    "Guild descriptions are up to 120 characters on one line."),
            Map.entry(Messages.GUILD_DESCRIPTION_UNCHANGED,
                    "That is already the guild description. Nothing was charged."),
            Map.entry(Messages.GUILD_ALREADY_IN_GUILD, "You already belong to a guild."),
            Map.entry(Messages.GUILD_NO_GUILD, "You do not belong to a guild."),
            Map.entry(Messages.GUILD_NOT_OWNER, "Only the owner of %s can do that."),
            Map.entry(Messages.GUILD_FULL, "%s is full at %s members."),
            Map.entry(Messages.GUILD_INSUFFICIENT_FUNDS, "That costs %s Scrip and your balance is lower."),
            Map.entry(Messages.GUILD_INVITE_SELF, "You cannot invite yourself."),
            Map.entry(Messages.GUILD_ALREADY_INVITED, "That player already has a pending invite from this guild."),
            Map.entry(Messages.GUILD_NO_INVITE, "There is no pending invite from that guild."),
            Map.entry(Messages.GUILD_OWNER_CANNOT_LEAVE,
                    "Transfer ownership or disband the guild instead of leaving."),
            Map.entry(Messages.GUILD_CANNOT_KICK_SELF, "You cannot remove yourself. Use /guild leave."),
            Map.entry(Messages.GUILD_TARGET_NOT_MEMBER, "That player is not a plain member of your guild."),
            Map.entry(Messages.GUILD_TRANSFER_SELF, "You already own this guild."),
            Map.entry(Messages.GUILD_TARGET_IN_GUILD, "That player already belongs to a guild."),
            Map.entry(Messages.GUILD_TARGET_NOT_FOUND, "Could not find a player named %s."),            Map.entry(Messages.GUILD_ALREADY_APPLIED, "That request was already applied."),
            Map.entry(Messages.GUILD_INFO_HEADER, "Guild %s, %s member(s)"),
            Map.entry(Messages.GUILD_INFO_OWNER, "Owner: %s"),
            Map.entry(Messages.GUILD_INFO_DESCRIPTION, "About: %s"),
            Map.entry(Messages.GUILD_INFO_MEMBERS, "Members: %s"),
            Map.entry(Messages.GUILD_INFO_INVITES, "Pending invites: %s"),
            Map.entry(Messages.GUILD_LIST_ENTRY, "%s, %s member(s)"),
            Map.entry(Messages.GUILD_LIST_EMPTY, "No guilds exist yet."),
            Map.entry(Messages.GUILD_INVITE_HINT, "Use /guild accept %s to join."),
            Map.entry(Messages.GUILD_CONFIRM_DISBAND,
                    "Disbanding deletes the guild. Run /guild disband confirm to continue."),
            Map.entry(Messages.GUILD_CONFIRM_TRANSFER,
                    "Run /guild transfer %s confirm to move ownership."),

            // --- Quest -----------------------------------------------------------
            Map.entry(Messages.QUEST_DEFINED, "Defined quest %s."),
            Map.entry(Messages.QUEST_DELETED, "Deleted the quest and its progress."),
            Map.entry(Messages.QUEST_PROGRESSED, "%s is at %s."),
            Map.entry(Messages.QUEST_COMPLETED, "Completed %s."),
            Map.entry(Messages.QUEST_ALREADY_REWARDED, "%s was already rewarded."),
            Map.entry(Messages.QUEST_ALREADY_COMPLETE, "%s is already complete."),
            Map.entry(Messages.QUEST_NOT_READY, "Quests are not available yet."),
            Map.entry(Messages.QUEST_STORAGE_ERROR, "The quest change could not be saved. Nothing was changed."),
            Map.entry(Messages.QUEST_STORAGE_LOADING, "Quests are still loading. Try again shortly."),
            Map.entry(Messages.QUEST_STORAGE_UNAVAILABLE, "Quest storage is not available. Nothing was changed."),
            Map.entry(Messages.QUEST_NO_MATCH, "That activity does not advance any active quest."),
            Map.entry(Messages.QUEST_UNKNOWN, "No quest is titled %s."),
            Map.entry(Messages.QUEST_AMBIGUOUS,
                    "More than one quest is titled %s. Rename one before using it here."),
            Map.entry(Messages.QUEST_TITLE_INVALID,
                    "Use /quest create <personal|guild> <block_break|entity_kill|admin> <title> <target>"
                            + " <points> <scrip>."),
            Map.entry(Messages.QUEST_TARGET_INVALID, "The quest target is out of range."),
            Map.entry(Messages.QUEST_REWARD_INVALID, "The quest reward is invalid: %s"),
            Map.entry(Messages.QUEST_GUILD_NEEDS_GP, "A guild quest must reward GP."),
            Map.entry(Messages.QUEST_NO_GUILD, "You are not in a guild, so a guild quest cannot count for you."),
            Map.entry(Messages.QUEST_NOT_A_MEMBER, "You are not a member of that guild."),
            Map.entry(Messages.QUEST_BELOW_THRESHOLD,
                    "Your contribution is below this quest's eligibility threshold."),
            Map.entry(Messages.QUEST_AMOUNT_INVALID, "The amount must be 1 or more."),
            Map.entry(Messages.QUEST_LIST_EMPTY, "No quests are defined yet."),
            Map.entry(Messages.QUEST_LIST_ENTRY, "%s - %s x %s"),
            Map.entry(Messages.QUEST_INFO_HEADER, "Quest: %s"),
            Map.entry(Messages.QUEST_INFO_PROGRESS, "Progress: %s / %s"),
            Map.entry(Messages.QUEST_INFO_REWARD, "Reward: %s points, %s Scrip"),
            Map.entry(Messages.QUEST_INFO_POINTS, "Your points: %s | Guild points: %s"),

            // --- Tax -------------------------------------------------------------
            Map.entry(Messages.TAX_ISSUED, "Issued %s tax invoice(s)."),
            Map.entry(Messages.TAX_NOTHING_ISSUED, "Nothing is due, so no invoice was issued."),
            Map.entry(Messages.TAX_PAID, "Paid %s Scrip. %s Scrip still owed on cycle %s."),
            Map.entry(Messages.TAX_SETTLED, "Paid %s Scrip. Cycle %s is settled."),
            Map.entry(Messages.TAX_ALREADY_PAID, "That invoice is already settled."),
            Map.entry(Messages.TAX_UNKNOWN_INVOICE, "You have no invoice with that number."),
            Map.entry(Messages.TAX_INSUFFICIENT_FUNDS, "You need %s Scrip but your wallet does not have it."),
            Map.entry(Messages.TAX_NOT_PAYER, "That invoice belongs to another player."),
            Map.entry(Messages.TAX_NOT_CONFIGURED,
                    "Tax is not configured on this server, so nothing is billed."),
            Map.entry(Messages.TAX_NOT_READY, "Tax is not available yet."),
            Map.entry(Messages.TAX_STORAGE_ERROR, "The tax change could not be saved. Nothing was changed."),
            Map.entry(Messages.TAX_STORAGE_LOADING, "Tax data is still loading. Try again shortly."),
            Map.entry(Messages.TAX_STORAGE_UNAVAILABLE, "Tax storage is not available. Nothing was changed."),
            Map.entry(Messages.TAX_AMOUNT_INVALID, "The amount must be 1 or more."),
            Map.entry(Messages.TAX_AUTODEBIT_ON, "Autodebit is on for %s tax."),
            Map.entry(Messages.TAX_AUTODEBIT_OFF, "Autodebit is off for %s tax."),
            Map.entry(Messages.TAX_AUTODEBIT_RAN, "Autodebit settled %s invoice(s)."),
            Map.entry(Messages.TAX_NONE, "You have no tax invoices."),
            Map.entry(Messages.TAX_ENTRY, "#%s %s - %s Scrip owed, %s, due %s"),
            Map.entry(Messages.TAX_SUMMARY, "You owe %s Scrip in total. %s"),
            Map.entry(Messages.TAX_SUSPENDED,
                    "A claim is suspended for unpaid tax: it cannot be used until the arrears are cleared."),

            // --- Transport -------------------------------------------------------
            Map.entry(Messages.TRANSPORT_REGISTERED, "Registered this %s. It is yours alone now, for %s Scrip."),
            Map.entry(Messages.TRANSPORT_RELEASED, "Released this %s. It is nobody's animal again."),
            Map.entry(Messages.TRANSPORT_ALREADY_REGISTERED, "That animal already has an owner."),
            Map.entry(Messages.TRANSPORT_UNKNOWN, "You have not registered that animal."),
            Map.entry(Messages.TRANSPORT_NOT_OWNER, "That animal belongs to another player."),
            Map.entry(Messages.TRANSPORT_INSUFFICIENT_FUNDS,
                    "A licence costs %s Scrip and your wallet does not have it."),
            Map.entry(Messages.TRANSPORT_LIMIT, "You already hold the maximum of %s transport licences."),
            Map.entry(Messages.TRANSPORT_NOT_CONFIGURED,
                    "Transport licences are not configured on this server, so nothing can be registered."),
            Map.entry(Messages.TRANSPORT_NOT_READY, "Transport licences are not available yet."),
            Map.entry(Messages.TRANSPORT_STORAGE_ERROR,
                    "The transport change could not be saved. Nothing was changed."),
            Map.entry(Messages.TRANSPORT_STORAGE_LOADING, "Transport licences are still loading. Try again shortly."),
            Map.entry(Messages.TRANSPORT_STORAGE_UNAVAILABLE,
                    "Transport storage is not available. Nothing was changed."),
            Map.entry(Messages.TRANSPORT_ALREADY_APPLIED, "That request was already applied."),
            Map.entry(Messages.TRANSPORT_NO_TARGET,
                    "Look at an animal or ride one, then run the command again."),
            Map.entry(Messages.TRANSPORT_NOT_AN_ANIMAL,
                    "Only horses, donkeys, mules, llamas, and camels can be registered."),
            Map.entry(Messages.TRANSPORT_PROTECTED, "%s belongs to another player."),
            Map.entry(Messages.TRANSPORT_NONE, "You have not registered any transport."),
            Map.entry(Messages.TRANSPORT_ENTRY, "#%s %s - registered %s"),

            // --- Revival ---------------------------------------------------------
            Map.entry(Messages.REVIVAL_NO_SCRIP,
                    "Reviving a horse costs %s Scrip and your wallet does not have it."),
            Map.entry(Messages.REVIVAL_CHARGED, "Revival cost %s Scrip."));

    private MessageText() {
    }

    /** Resolves the text for a key, or the key itself when it is missing. */
    public static String resolve(String key) {
        return ENGLISH.getOrDefault(key, key);
    }

    /** Resolves the text for a key and fills its placeholders. */
    public static String resolve(String key, Object... arguments) {
        return String.format(resolve(key), arguments);
    }

    /** Component for a key. All player-facing output goes through this method. */
    public static Component component(String key) {
        return Component.literal(resolve(key));
    }

    /** Component for a key with filled placeholders. */
    public static Component component(String key, Object... arguments) {
        return Component.literal(resolve(key, arguments));
    }

    /** Every key that has text, for coverage tests. */
    public static java.util.Set<String> keys() {
        return ENGLISH.keySet();
    }
}
