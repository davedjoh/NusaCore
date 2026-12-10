package com.dave.nusacore.core.message;

import net.minecraft.network.chat.Component;

/**
 * Central player-facing text. Command and gameplay code must not hardcode text; it resolves a key here.
 *
 * <p>Messages are literal English components for now. The keys are stable, so a future language file can
 * replace {@link MessageText#resolve(String)} without touching command code.
 */
public final class Messages {
    public static final String NO_PERMISSION = "command.nusacore.no_permission";
    public static final String PLAYERS_ONLY = "command.nusacore.players_only";
    public static final String LOBBY_NO_OVERWORLD = "nusacore.command.lobby.no_overworld";
    public static final String LOBBY_NO_SAFE_DESTINATION = "nusacore.command.lobby.no_safe_destination";
    public static final String LOBBY_SUCCESS = "nusacore.command.lobby.success";
    public static final String LOBBY_COUNTDOWN_STARTED = "nusacore.command.lobby.countdown.started";
    public static final String LOBBY_COUNTDOWN_TICK = "nusacore.command.lobby.countdown.tick";
    public static final String LOBBY_ALREADY_PENDING = "nusacore.command.lobby.countdown.already_pending";
    public static final String LOBBY_COUNTDOWN_CANCELLED_MOVED = "nusacore.command.lobby.countdown.cancelled.moved";
    public static final String LOBBY_COUNTDOWN_CANCELLED_DIED = "nusacore.command.lobby.countdown.cancelled.died";
    public static final String LOBBY_COUNTDOWN_CANCELLED_DIMENSION =
            "nusacore.command.lobby.countdown.cancelled.dimension";
    public static final String LOBBY_COUNTDOWN_CANCELLED_DENIED =
            "nusacore.command.lobby.countdown.cancelled.denied";
    public static final String LOBBY_COUNTDOWN_CANCELLED_DISCONNECTED =
            "nusacore.command.lobby.countdown.cancelled.disconnected";
    public static final String LOBBY_COUNTDOWN_SERVER_STOPPING = "nusacore.command.lobby.countdown.server_stopping";
    public static final String LOBBY_TELEPORT_FAILED = "nusacore.command.lobby.teleport_failed";
    public static final String LOBBY_NOT_AVAILABLE = "nusacore.command.lobby.not_available";
    public static final String SET_LOBBY_NOT_OVERWORLD = "nusacore.command.setlobby.not_overworld";
    public static final String SET_LOBBY_OUT_OF_BOUNDS = "nusacore.command.setlobby.out_of_bounds";
    public static final String SET_LOBBY_SUCCESS = "nusacore.command.setlobby.success";

    public static final String CLAIM_CREATED = "nusacore.claim.created";
    public static final String CLAIM_CREATED_FREE = "nusacore.claim.created.free";
    public static final String CLAIM_CREATED_PAID = "nusacore.claim.created.paid";
    public static final String CLAIM_NEEDS_SCRIP = "nusacore.claim.needs_scrip";
    public static final String CLAIM_NOT_CONFIGURED = "nusacore.claim.not_configured";
    public static final String CLAIM_CREATE_BUSY = "nusacore.claim.create.busy";
    public static final String CLAIM_ALLOWANCE = "nusacore.claim.allowance";
    public static final String CLAIM_AREA_INVALID = "nusacore.claim.area.invalid";
    public static final String CLAIM_WAND_CORNER = "nusacore.claim.wand.corner";
    public static final String CLAIM_WAND_CANCELLED = "nusacore.claim.wand.cancelled";
    public static final String CLAIM_ELSEWHERE = "nusacore.claim.elsewhere";
    public static final String CLAIM_ALREADY_OWNED = "nusacore.claim.already_owned";
    public static final String CLAIM_CHUNK_TAKEN = "nusacore.claim.chunk_taken";
    public static final String CLAIM_NOT_CLAIMED = "nusacore.claim.not_claimed";
    public static final String CLAIM_NOT_OWNER = "nusacore.claim.not_owner";
    public static final String CLAIM_REMOVED = "nusacore.claim.removed";
    public static final String CLAIM_ADMIN_CREATED = "nusacore.claim.admin.created";
    public static final String CLAIM_ADMIN_REMOVED = "nusacore.claim.admin.removed";
    public static final String CLAIM_STORAGE_UNAVAILABLE = "nusacore.claim.storage.unavailable";
    public static final String CLAIM_STORAGE_NOT_READY = "nusacore.claim.storage.not_ready";
    public static final String CLAIM_STORAGE_ERROR = "nusacore.claim.storage.error";
    public static final String CLAIM_TRUST_ADDED = "nusacore.claim.trust.added";
    public static final String CLAIM_TRUST_ALREADY = "nusacore.claim.trust.already";
    public static final String CLAIM_TRUST_REMOVED = "nusacore.claim.trust.removed";
    public static final String CLAIM_TRUST_NOT_FOUND = "nusacore.claim.trust.not_found";
    public static final String CLAIM_TRUST_SELF = "nusacore.claim.trust.self";
    public static final String CLAIM_TRUST_SCOPE = "nusacore.claim.trust.scope";
    public static final String CLAIM_PLAYER_NOT_FOUND = "nusacore.claim.player.not_found";
    public static final String CLAIM_READY_LOADING = "nusacore.claim.ready.loading";
    public static final String CLAIM_READY_UNAVAILABLE = "nusacore.claim.ready.unavailable";
    public static final String CLAIM_READY_READY = "nusacore.claim.ready.ready";
    public static final String CLAIM_OWNED = "nusacore.claim.owned";
    public static final String CLAIM_OWNED_ADMIN = "nusacore.claim.owned.admin";
    public static final String CLAIM_OWNED_TRUSTED = "nusacore.claim.owned.trusted";
    public static final String CLAIM_OWNED_NONE = "nusacore.claim.owned.unclaimed";
    public static final String CLAIM_INSPECT_OWN = "nusacore.claim.inspect.own";
    public static final String CLAIM_INSPECT_OTHER = "nusacore.claim.inspect.other";
    public static final String CLAIM_INSPECT_SUSPENDED = "nusacore.claim.inspect.suspended";
    public static final String CLAIM_SUSPENDED = "nusacore.claim.suspended";
    public static final String CLAIM_UNCLAIM_ARREARS = "nusacore.claim.unclaim.arrears";
    public static final String CLAIM_BORDER_ON = "nusacore.claim.border.on";
    public static final String CLAIM_BORDER_OFF = "nusacore.claim.border.off";

    public static final String CURRENCY_BALANCE = "nusacore.currency.balance";
    public static final String CURRENCY_GRANTED = "nusacore.currency.granted";
    public static final String CURRENCY_STORAGE_LOADING = "nusacore.currency.storage.loading";
    public static final String CURRENCY_STORAGE_UNAVAILABLE = "nusacore.currency.storage.unavailable";
    public static final String CURRENCY_STORAGE_ERROR = "nusacore.currency.storage.error";
    public static final String CURRENCY_TARGET_OFFLINE = "nusacore.currency.target.offline";
    public static final String CURRENCY_GRANT_OVERFLOW = "nusacore.currency.grant.overflow";
    public static final String CURRENCY_PAY_PROMPT = "nusacore.currency.pay.prompt";
    public static final String CURRENCY_PAY_PROFILE = "nusacore.currency.pay.profile";
    public static final String CURRENCY_PAY_PROFILE_GUILD = "nusacore.currency.pay.profile.guild";
    public static final String CURRENCY_PAY_NO_GUILD = "nusacore.currency.pay.no_guild";
    public static final String CURRENCY_PAY_SEND = "nusacore.currency.pay.send";
    public static final String CURRENCY_PAY_CANCEL_HINT = "nusacore.currency.pay.cancel";
    public static final String CURRENCY_PAY_SENT = "nusacore.currency.pay.sent";
    public static final String CURRENCY_PAY_RECEIVED = "nusacore.currency.pay.received";
    public static final String CURRENCY_PAY_SELF = "nusacore.currency.pay.self";
    public static final String CURRENCY_PAY_NOT_ENOUGH = "nusacore.currency.pay.not_enough";
    public static final String CURRENCY_PAY_OVERFLOW = "nusacore.currency.pay.overflow";
    public static final String CURRENCY_PAY_CONFLICT = "nusacore.currency.pay.conflict";
    public static final String CURRENCY_PAY_INVALID_CONFIRM = "nusacore.currency.pay.invalid_confirm";

    // --- Guild: outcomes --------------------------------------------------------------------------------------
    public static final String GUILD_CREATED = "nusacore.guild.created";
    public static final String GUILD_DISBANDED = "nusacore.guild.disbanded";
    public static final String GUILD_RENAMED = "nusacore.guild.renamed";
    public static final String GUILD_DESCRIPTION_CHANGED = "nusacore.guild.description.changed";
    public static final String GUILD_INVITED = "nusacore.guild.invited";
    public static final String GUILD_JOINED = "nusacore.guild.joined";
    public static final String GUILD_DECLINED = "nusacore.guild.declined";
    public static final String GUILD_LEFT = "nusacore.guild.left";
    public static final String GUILD_KICKED = "nusacore.guild.kicked";
    public static final String GUILD_OWNERSHIP_TRANSFERRED = "nusacore.guild.ownership.transferred";

    // --- Guild: refusals --------------------------------------------------------------------------------------
    public static final String GUILD_NOT_CONFIGURED = "nusacore.guild.not_configured";
    public static final String GUILD_STORAGE_LOADING = "nusacore.guild.storage.loading";
    public static final String GUILD_STORAGE_UNAVAILABLE = "nusacore.guild.storage.unavailable";
    public static final String GUILD_STORAGE_ERROR = "nusacore.guild.storage.error";
    public static final String GUILD_NAME_INVALID = "nusacore.guild.name.invalid";
    public static final String GUILD_NAME_TAKEN = "nusacore.guild.name.taken";
    public static final String GUILD_NAME_UNCHANGED = "nusacore.guild.name.unchanged";
    public static final String GUILD_DESCRIPTION_INVALID = "nusacore.guild.description.invalid";
    public static final String GUILD_DESCRIPTION_UNCHANGED = "nusacore.guild.description.unchanged";
    public static final String GUILD_ALREADY_IN_GUILD = "nusacore.guild.already_in_guild";
    public static final String GUILD_NO_GUILD = "nusacore.guild.no_guild";
    public static final String GUILD_NOT_OWNER = "nusacore.guild.not_owner";
    public static final String GUILD_FULL = "nusacore.guild.full";
    public static final String GUILD_INSUFFICIENT_FUNDS = "nusacore.guild.insufficient_funds";
    public static final String GUILD_INVITE_SELF = "nusacore.guild.invite.self";
    public static final String GUILD_ALREADY_INVITED = "nusacore.guild.invite.already";
    public static final String GUILD_NO_INVITE = "nusacore.guild.invite.none";
    public static final String GUILD_OWNER_CANNOT_LEAVE = "nusacore.guild.owner.cannot_leave";
    public static final String GUILD_CANNOT_KICK_SELF = "nusacore.guild.kick.self";
    public static final String GUILD_TARGET_NOT_MEMBER = "nusacore.guild.target.not_member";
    public static final String GUILD_TRANSFER_SELF = "nusacore.guild.transfer.self";
    public static final String GUILD_TARGET_IN_GUILD = "nusacore.guild.target.in_guild";
    public static final String GUILD_TARGET_NOT_FOUND = "nusacore.guild.target.not_found";
    public static final String GUILD_ALREADY_APPLIED = "nusacore.guild.already_applied";

    // --- Quest: results -------------------------------------------------------
    public static final String QUEST_DEFINED = "nusacore.quest.defined";
    public static final String QUEST_UPDATED = "nusacore.quest.updated";
    public static final String QUEST_DELETED = "nusacore.quest.deleted";
    public static final String QUEST_PROGRESSED = "nusacore.quest.progressed";
    public static final String QUEST_COMPLETED_REWARD = "nusacore.quest.completed.reward";
    public static final String QUEST_PROGRESS_ACTION = "nusacore.quest.progress.action";
    public static final String QUEST_ALREADY_REWARDED = "nusacore.quest.already_rewarded";
    public static final String QUEST_ALREADY_COMPLETE = "nusacore.quest.already_complete";
    public static final String QUEST_NOT_READY = "nusacore.quest.not_ready";
    public static final String QUEST_STORAGE_ERROR = "nusacore.quest.storage.error";
    public static final String QUEST_STORAGE_LOADING = "nusacore.quest.storage.loading";
    public static final String QUEST_STORAGE_UNAVAILABLE = "nusacore.quest.storage.unavailable";
    public static final String QUEST_NO_MATCH = "nusacore.quest.no_match";
    public static final String QUEST_UNKNOWN = "nusacore.quest.unknown";
    public static final String QUEST_AMBIGUOUS = "nusacore.quest.ambiguous";
    public static final String QUEST_TITLE_INVALID = "nusacore.quest.title.invalid";
    public static final String QUEST_TARGET_INVALID = "nusacore.quest.target.invalid";
    public static final String QUEST_SUBJECT_INVALID = "nusacore.quest.subject.invalid";
    public static final String QUEST_REWARD_INVALID = "nusacore.quest.reward.invalid";
    public static final String QUEST_GUILD_NEEDS_GP = "nusacore.quest.guild.needs_gp";
    public static final String QUEST_NO_GUILD = "nusacore.quest.no_guild";
    public static final String QUEST_NOT_A_MEMBER = "nusacore.quest.not_a_member";
    public static final String QUEST_BELOW_THRESHOLD = "nusacore.quest.below_threshold";
    public static final String QUEST_AMOUNT_INVALID = "nusacore.quest.amount.invalid";
    public static final String QUEST_CONTRACT_PUBLISHED = "nusacore.quest.contract.published";
    public static final String QUEST_CONTRACT_TAKEN = "nusacore.quest.contract.taken";
    public static final String QUEST_CONTRACT_RELEASED = "nusacore.quest.contract.released";
    public static final String QUEST_CONTRACT_CANCELLED = "nusacore.quest.contract.cancelled";
    public static final String QUEST_CONTRACT_TAKEN_ALREADY = "nusacore.quest.contract.taken_already";
    public static final String QUEST_CONTRACT_DONE = "nusacore.quest.contract.done";
    public static final String QUEST_CONTRACT_NOT_TAKER = "nusacore.quest.contract.not_taker";
    public static final String QUEST_CONTRACT_NOT_PUBLISHER = "nusacore.quest.contract.not_publisher";
    public static final String QUEST_CONTRACT_OWN = "nusacore.quest.contract.own";
    public static final String QUEST_NOT_ENOUGH_SCRIP = "nusacore.quest.scrip.short";
    public static final String QUEST_BOARD_EMPTY = "nusacore.quest.board.empty";
    public static final String QUEST_BOARD_ENTRY = "nusacore.quest.board.entry";

    // --- Identity (NusaID) ----------------------------------------------------
    public static final String IDENTITY_OWN = "nusacore.identity.own";
    public static final String IDENTITY_LOOKUP = "nusacore.identity.lookup";
    public static final String IDENTITY_LOOKUP_MISS = "nusacore.identity.lookup.miss";
    public static final String IDENTITY_LOOKUP_RESULT = "nusacore.identity.lookup.result";
    public static final String IDENTITY_CREATED = "nusacore.identity.created";
    public static final String IDENTITY_REVOKED = "nusacore.identity.revoked";
    public static final String IDENTITY_REVOKE_NOOP = "nusacore.identity.revoke.noop";
    public static final String IDENTITY_RELINKED = "nusacore.identity.relinked";
    public static final String IDENTITY_RELINK_MISS = "nusacore.identity.relink.miss";
    public static final String IDENTITY_UNAVAILABLE = "nusacore.identity.unavailable";
    public static final String IDENTITY_INVALID = "nusacore.identity.invalid";

    // --- Quest: views ---------------------------------------------------------
    public static final String QUEST_LIST_EMPTY = "nusacore.quest.list.empty";
    public static final String QUEST_LIST_ENTRY = "nusacore.quest.list.entry";
    public static final String QUEST_INFO_HEADER = "nusacore.quest.info.header";
    public static final String QUEST_INFO_OBJECTIVE = "nusacore.quest.info.objective";
    public static final String QUEST_INFO_PROGRESS = "nusacore.quest.info.progress";
    public static final String QUEST_INFO_REWARD = "nusacore.quest.info.reward";
    public static final String QUEST_INFO_NO_GUILD = "nusacore.quest.info.no_guild";
    public static final String QUEST_INFO_POINTS = "nusacore.quest.info.points";

    // --- Quest: fragments the views are built from ------------------------------------
    public static final String QUEST_OBJECTIVE_BREAK_ANY = "nusacore.quest.objective.break.any";
    public static final String QUEST_OBJECTIVE_BREAK = "nusacore.quest.objective.break";
    public static final String QUEST_OBJECTIVE_KILL_ANY = "nusacore.quest.objective.kill.any";
    public static final String QUEST_OBJECTIVE_KILL = "nusacore.quest.objective.kill";
    public static final String QUEST_OBJECTIVE_ADMIN = "nusacore.quest.objective.admin";
    public static final String QUEST_OBJECTIVE_PLACE_ANY = "nusacore.quest.objective.place.any";
    public static final String QUEST_OBJECTIVE_PLACE = "nusacore.quest.objective.place";
    public static final String QUEST_OBJECTIVE_CRAFT_ANY = "nusacore.quest.objective.craft.any";
    public static final String QUEST_OBJECTIVE_CRAFT = "nusacore.quest.objective.craft";
    public static final String QUEST_OBJECTIVE_PICKUP_ANY = "nusacore.quest.objective.pickup.any";
    public static final String QUEST_OBJECTIVE_PICKUP = "nusacore.quest.objective.pickup";
    public static final String QUEST_OBJECTIVE_CONSUME_ANY = "nusacore.quest.objective.consume.any";
    public static final String QUEST_OBJECTIVE_CONSUME = "nusacore.quest.objective.consume";
    public static final String QUEST_OBJECTIVE_BREED_ANY = "nusacore.quest.objective.breed.any";
    public static final String QUEST_OBJECTIVE_BREED = "nusacore.quest.objective.breed";
    public static final String QUEST_REWARD_PP = "nusacore.quest.reward.pp";
    public static final String QUEST_REWARD_GP = "nusacore.quest.reward.gp";
    public static final String QUEST_REWARD_SCRIP = "nusacore.quest.reward.scrip";
    public static final String QUEST_REWARD_SCRIP_SHARED = "nusacore.quest.reward.scrip.shared";
    public static final String QUEST_REWARD_ITEM = "nusacore.quest.reward.item";
    public static final String QUEST_REWARD_ITEM_SHARED = "nusacore.quest.reward.item.shared";
    public static final String QUEST_REWARD_ITEM_EACH = "nusacore.quest.reward.item.each";
    public static final String QUEST_REWARD_NOTHING = "nusacore.quest.reward.nothing";
    public static final String QUEST_REWARD_SEPARATOR = "nusacore.quest.reward.separator";

    // --- Tax: results ---------------------------------------------------------
    public static final String TAX_ISSUED = "nusacore.tax.issued";
    public static final String TAX_NOTHING_ISSUED = "nusacore.tax.nothing_issued";
    public static final String TAX_PAID = "nusacore.tax.paid";
    public static final String TAX_SETTLED = "nusacore.tax.settled";
    public static final String TAX_ALREADY_PAID = "nusacore.tax.already_paid";
    public static final String TAX_UNKNOWN_INVOICE = "nusacore.tax.unknown_invoice";
    public static final String TAX_INSUFFICIENT_FUNDS = "nusacore.tax.insufficient_funds";
    public static final String TAX_NOT_PAYER = "nusacore.tax.not_payer";
    public static final String TAX_NOT_CONFIGURED = "nusacore.tax.not_configured";
    public static final String TAX_NOT_READY = "nusacore.tax.not_ready";
    public static final String TAX_STORAGE_ERROR = "nusacore.tax.storage.error";
    public static final String TAX_STORAGE_LOADING = "nusacore.tax.storage.loading";
    public static final String TAX_STORAGE_UNAVAILABLE = "nusacore.tax.storage.unavailable";
    public static final String TAX_AMOUNT_INVALID = "nusacore.tax.amount.invalid";
    public static final String TAX_AUTODEBIT_ON = "nusacore.tax.autodebit.on";
    public static final String TAX_AUTODEBIT_OFF = "nusacore.tax.autodebit.off";
    public static final String TAX_AUTODEBIT_RAN = "nusacore.tax.autodebit.ran";

    // --- Tax: views -----------------------------------------------------------
    public static final String TAX_NONE = "nusacore.tax.none";
    public static final String TAX_ENTRY = "nusacore.tax.entry";
    public static final String TAX_SUMMARY = "nusacore.tax.summary";
    public static final String TAX_SUSPENDED = "nusacore.tax.suspended";

    // --- Shop ----------------------------------------------------------------
    public static final String SHOP_SOLD = "nusacore.shop.sold";
    public static final String SHOP_SOLD_BATCH = "nusacore.shop.sold.batch";
    public static final String SHOP_SOLD_BATCH_PARTIAL = "nusacore.shop.sold.batch.partial";
    public static final String SHOP_NOTHING_TO_SELL = "nusacore.shop.nothing_to_sell";
    public static final String SHOP_TOO_SMALL = "nusacore.shop.too_small";
    public static final String SHOP_ITEM_NOT_BUYABLE = "nusacore.shop.item_not_buyable";
    public static final String SHOP_NOT_CONFIGURED = "nusacore.shop.not_configured";
    public static final String SHOP_NOT_READY = "nusacore.shop.not_ready";
    public static final String SHOP_STORAGE_ERROR = "nusacore.shop.storage.error";
    public static final String SHOP_STORAGE_LOADING = "nusacore.shop.storage.loading";
    public static final String SHOP_STORAGE_UNAVAILABLE = "nusacore.shop.storage.unavailable";
    public static final String SHOP_SALE_UNKNOWN = "nusacore.shop.sale.unknown";
    public static final String SHOP_LIMIT = "nusacore.shop.limit";
    public static final String SHOP_PRICE_LINE = "nusacore.shop.price.line";
    public static final String SHOP_PRICE_NONE = "nusacore.shop.price.none";
    public static final String SHOP_QUOTE_LINE = "nusacore.shop.quote.line";
    public static final String SHOP_QUOTE_TOO_SMALL = "nusacore.shop.quote.too_small";
    public static final String SHOP_UNDO_NONE = "nusacore.shop.undo.none";
    public static final String SHOP_UNDO_PREVIEW_REMOVE = "nusacore.shop.undo.preview.remove";
    public static final String SHOP_UNDO_PREVIEW_UPDATE = "nusacore.shop.undo.preview.update";
    public static final String SHOP_UNDO_PREVIEW_RESTORE = "nusacore.shop.undo.preview.restore";
    public static final String SHOP_UNDO_DONE_REMOVED = "nusacore.shop.undo.done.removed";
    public static final String SHOP_UNDO_DONE_PRICE = "nusacore.shop.undo.done.price";
    public static final String SHOP_UNDO_NO_PENDING = "nusacore.shop.undo.no_pending";
    public static final String SHOP_UNDO_STALE = "nusacore.shop.undo.stale";
    public static final String SHOP_UNDO_BUSY = "nusacore.shop.undo.busy";
    public static final String SHOP_UNDO_FAILED = "nusacore.shop.undo.failed";
    public static final String SHOP_UNDO_FILE_CHANGED = "nusacore.shop.undo.file_changed";
    public static final String SHOP_UNDO_UNSUPPORTED = "nusacore.shop.undo.unsupported";
    public static final String SHOP_UNDO_LEGACY = "nusacore.shop.undo.legacy";
    public static final String SHOP_UNDO_UNCHANGED = "nusacore.shop.undo.unchanged";
    public static final String SHOP_NPC_SPAWNED = "nusacore.shop.npc.spawned";
    public static final String SHOP_NPC_REMOVED = "nusacore.shop.npc.removed";
    public static final String SHOP_NPC_NONE = "nusacore.shop.npc.none";
    public static final String SHOP_USE_KEEPER = "nusacore.shop.use.keeper";
    public static final String SHOP_CLIENT_REQUIRED = "nusacore.shop.client.required";
    public static final String SHOP_ADMIN_CLIENT_REQUIRED = "nusacore.shop.admin.client_required";
    public static final String SHOP_MENU_TITLE = "nusacore.shop.menu.title";
    public static final String SHOP_MENU_BALANCE = "nusacore.shop.menu.balance";
    public static final String SHOP_MENU_NOT_CONFIGURED = "nusacore.shop.menu.not_configured";
    public static final String SHOP_MENU_NOT_READY = "nusacore.shop.menu.not_ready";
    public static final String SHOP_MENU_EMPTY = "nusacore.shop.menu.empty";
    public static final String SHOP_MENU_HINT = "nusacore.shop.menu.hint";
    public static final String SHOP_MENU_HELD = "nusacore.shop.menu.held";
    public static final String SHOP_MENU_SELL = "nusacore.shop.menu.sell";
    public static final String SHOP_MENU_SHOWING = "nusacore.shop.menu.showing";
    public static final String SHOP_MENU_ALL_ITEMS = "nusacore.shop.menu.all_items";
    public static final String SHOP_MENU_LOADING = "nusacore.shop.menu.loading";
    public static final String SHOP_MENU_NOT_CONFIGURED_SHORT = "nusacore.shop.menu.not_configured.short";
    public static final String SHOP_MENU_UNAVAILABLE = "nusacore.shop.menu.unavailable";
    public static final String SHOP_MENU_PRICE = "nusacore.shop.menu.price";
    public static final String SHOP_MENU_PRICE_PENALTY = "nusacore.shop.menu.price.penalty";

    // --- Playtime -------------------------------------------------------------
    public static final String PLAYTIME_SELF = "nusacore.playtime.self";
    public static final String PLAYTIME_OTHER = "nusacore.playtime.other";
    public static final String PLAYTIME_TARGET_OFFLINE = "nusacore.playtime.target.offline";

    // --- Economy monitoring ---------------------------------------------------
    public static final String ECONOMY_SUPPLY = "nusacore.economy.supply";
    public static final String ECONOMY_FLOW = "nusacore.economy.flow";
    public static final String ECONOMY_TOP = "nusacore.economy.top";
    public static final String ECONOMY_EMPTY = "nusacore.economy.empty";
    public static final String ECONOMY_PROGRESS = "nusacore.economy.progress";
    public static final String ECONOMY_PROGRESS_EMPTY = "nusacore.economy.progress.empty";

    // --- Revival --------------------------------------------------------------
    public static final String REVIVAL_NO_SCRIP = "nusacore.revival.no_scrip";
    public static final String REVIVAL_CHARGED = "nusacore.revival.charged";

    // --- Horse cap ------------------------------------------------------------
    public static final String HORSE_CAP_FULL = "nusacore.horse.cap_full";

    // --- Guild: views -----------------------------------------------------------------------------------------
    public static final String GUILD_INFO_HEADER = "nusacore.guild.info.header";
    public static final String GUILD_INFO_OWNER = "nusacore.guild.info.owner";
    public static final String GUILD_INFO_DESCRIPTION = "nusacore.guild.info.description";
    public static final String GUILD_INFO_MEMBERS = "nusacore.guild.info.members";
    public static final String GUILD_INFO_INVITES = "nusacore.guild.info.invites";
    public static final String GUILD_LIST_ENTRY = "nusacore.guild.list.entry";
    public static final String GUILD_LIST_EMPTY = "nusacore.guild.list.empty";
    public static final String GUILD_INVITE_HINT = "nusacore.guild.invite.hint";
    public static final String GUILD_CONFIRM_DISBAND = "nusacore.guild.confirm.disband";
    public static final String GUILD_CONFIRM_TRANSFER = "nusacore.guild.confirm.transfer";

    /** Number of seconds in one lobby countdown, the unit the countdown messages are formatted with. */
    public static final int LOBBY_COUNTDOWN_SECONDS = 5;

    private Messages() {
    }

    /** Failure message used by the permission gate when the node is denied. */
    public static Component noPermission() {
        return MessageText.component(NO_PERMISSION);
    }

    /** Failure message for a source that is not a player, such as console or a command block. */
    public static Component playersOnly() {
        return MessageText.component(PLAYERS_ONLY);
    }

    /** The Overworld is missing or unusable, so nothing was teleported. */
    public static Component lobbyNoOverworld() {
        return MessageText.component(LOBBY_NO_OVERWORLD);
    }

    /** No safe standing position was found close to the world spawn. */
    public static Component lobbyNoSafeDestination() {
        return MessageText.component(LOBBY_NO_SAFE_DESTINATION);
    }

    /** The player now stands at the Overworld world spawn. */
    public static Component lobbySuccess() {
        return MessageText.component(LOBBY_SUCCESS);
    }

    /** The countdown has started and the {@code seconds}-digit number arrives one second at a time. */
    public static Component lobbyCountdownStarted(int seconds) {
        return MessageText.component(LOBBY_COUNTDOWN_STARTED, seconds);
    }

    /** One second of the countdown, {@code seconds} remaining. */
    public static Component lobbyCountdownTick(int seconds) {
        return MessageText.component(LOBBY_COUNTDOWN_TICK, seconds);
    }

    /** A lobby request is already running, so this one does nothing. */
    public static Component lobbyAlreadyPending() {
        return MessageText.component(LOBBY_ALREADY_PENDING);
    }

    /** The player moved during the countdown, so the teleport was cancelled. */
    public static Component lobbyCountdownCancelledMoved() {
        return MessageText.component(LOBBY_COUNTDOWN_CANCELLED_MOVED);
    }

    /** The player died during the countdown, so the teleport was cancelled. */
    public static Component lobbyCountdownCancelledDied() {
        return MessageText.component(LOBBY_COUNTDOWN_CANCELLED_DIED);
    }

    /** The player changed dimension during the countdown, so the teleport was cancelled. */
    public static Component lobbyCountdownCancelledDimension() {
        return MessageText.component(LOBBY_COUNTDOWN_CANCELLED_DIMENSION);
    }

    /** The permission node was gone when the countdown finished, so the teleport was cancelled. */
    public static Component lobbyCountdownCancelledDenied() {
        return MessageText.component(LOBBY_COUNTDOWN_CANCELLED_DENIED);
    }

    /** The player disconnected, which ended the countdown. Never delivered. */
    public static Component lobbyCountdownCancelledDisconnected() {
        return MessageText.component(LOBBY_COUNTDOWN_CANCELLED_DISCONNECTED);
    }

    /** The server is stopping, which ended the countdown. Sent while the player can still receive it. */
    public static Component lobbyCountdownServerStopping() {
        return MessageText.component(LOBBY_COUNTDOWN_SERVER_STOPPING);
    }

    /** The last second passed but the server refused the move, so the player stayed where they were. */
    public static Component lobbyTeleportFailed() {
        return MessageText.component(LOBBY_TELEPORT_FAILED);
    }

    /** The player is no longer connected, so no countdown can start or continue. */
    public static Component lobbyNotAvailable() {
        return MessageText.component(LOBBY_NOT_AVAILABLE);
    }

    public static Component setLobbyNotOverworld() {
        return MessageText.component(SET_LOBBY_NOT_OVERWORLD);
    }

    public static Component setLobbyOutOfBounds() {
        return MessageText.component(SET_LOBBY_OUT_OF_BOUNDS);
    }

    public static Component setLobbySuccess(int x, int y, int z, float yaw) {
        return MessageText.component(SET_LOBBY_SUCCESS, x, y, z, yaw);
    }

    /** The current chunk is now the player's one free claim. */
    public static Component claimCreated() {
        return MessageText.component(CLAIM_CREATED);
    }

    /** The player already owns a free claim, so no second one was created. */
    public static Component claimAlreadyOwned() {
        return MessageText.component(CLAIM_ALREADY_OWNED);
    }

    /** Another claim already covers the current chunk. */
    public static Component claimChunkTaken() {
        return MessageText.component(CLAIM_CHUNK_TAKEN);
    }

    /** There is no claim at the current chunk. */
    public static Component claimNotClaimed() {
        return MessageText.component(CLAIM_NOT_CLAIMED);
    }

    /** The claim exists, but the player is not its owner. */
    public static Component claimNotOwner() {
        return MessageText.component(CLAIM_NOT_OWNER);
    }

    /** The player's own claim was removed. */
    public static Component claimRemoved() {
        return MessageText.component(CLAIM_REMOVED);
    }

    /** An administrator claim was created at the current chunk. */
    public static Component claimAdminCreated() {
        return MessageText.component(CLAIM_ADMIN_CREATED);
    }

    /** An administrator removed the claim at the current chunk. */
    public static Component claimAdminRemoved() {
        return MessageText.component(CLAIM_ADMIN_REMOVED);
    }

    /** Claim storage is not open for this server session. */
    public static Component claimStorageUnavailable() {
        return MessageText.component(CLAIM_STORAGE_UNAVAILABLE);
    }

    /** Claim storage is still loading, so the request was not decided. */
    public static Component claimStorageNotReady() {
        return MessageText.component(CLAIM_STORAGE_NOT_READY);
    }

    /** The durable write failed, so nothing was changed. */
    public static Component claimStorageError() {
        return MessageText.component(CLAIM_STORAGE_ERROR);
    }

    /** A player was added to the claim's trusted list. */
    public static Component claimTrustAdded() {
        return MessageText.component(CLAIM_TRUST_ADDED);
    }

    /** The player already had every requested permission. */
    public static Component claimTrustAlready() {
        return MessageText.component(CLAIM_TRUST_ALREADY);
    }

    /** A player was removed from the claim's trusted list. */
    public static Component claimTrustRemoved() {
        return MessageText.component(CLAIM_TRUST_REMOVED);
    }

    /** The player was not trusted on this claim. */
    public static Component claimTrustNotFound() {
        return MessageText.component(CLAIM_TRUST_NOT_FOUND);
    }

    /** A claim owner cannot trust themselves. */
    public static Component claimTrustSelf() {
        return MessageText.component(CLAIM_TRUST_SELF);
    }

    /** The trust scope argument is not one of the supported scopes. */
    public static Component claimTrustScope() {
        return MessageText.component(CLAIM_TRUST_SCOPE);
    }

    /** A player name or UUID could not be resolved. */
    public static Component claimPlayerNotFound(String input) {
        return MessageText.component(CLAIM_PLAYER_NOT_FOUND, input);
    }

    // --- Readiness, kept separate from "this chunk is unclaimed" on purpose ------------------------------------

    /** The claim view has not finished loading, so nothing is known about any chunk yet. */
    public static Component claimReadyLoading() {
        return MessageText.component(CLAIM_READY_LOADING);
    }

    /** Claim storage is unavailable for this session; a chunk's state is unknown, not wilderness. */
    public static Component claimReadyUnavailable() {
        return MessageText.component(CLAIM_READY_UNAVAILABLE);
    }

    /** The claim view is loaded, so an unclaimed chunk really is unclaimed. */
    public static Component claimReadyReady() {
        return MessageText.component(CLAIM_READY_READY);
    }

    /** The chunk is a player's claim. */
    public static Component claimOwned(String owner) {
        return MessageText.component(CLAIM_OWNED, owner);
    }

    /** The chunk is an administrator claim. */
    public static Component claimOwnedAdmin() {
        return MessageText.component(CLAIM_OWNED_ADMIN);
    }

    /** The claim's trusted list, as one line. */
    public static Component claimOwnedTrusted(String trusted) {
        return MessageText.component(CLAIM_OWNED_TRUSTED, trusted);
    }

    /** The chunk is genuinely unclaimed in a loaded claim view. */
    public static Component claimOwnedNone() {
        return MessageText.component(CLAIM_OWNED_NONE);
    }

    /** A quest list entry: title, objective, target, and scope. */
    public static Component questListEntry(String title, String objective, long target, String scope) {
        return MessageText.component(QUEST_LIST_ENTRY, title, objective, target, scope);
    }

    /** One line on the contract board: title, objective, target, and the escrow it pays. */
    public static Component questBoardEntry(String title, String objective, long target, long escrow) {
        return MessageText.component(QUEST_BOARD_ENTRY, title, objective, target, escrow);
    }

    /** A quest's about page header. */
    public static Component questInfoHeader(String title, String scope) {
        return MessageText.component(QUEST_INFO_HEADER, title, scope);
    }

    /** A quest's objective line. */
    public static Component questInfoObjective(String objective, long target) {
        return MessageText.component(QUEST_INFO_OBJECTIVE, objective, target);
    }

    /** A quest's progress line. */
    public static Component questInfoProgress(long progress, long target) {
        return MessageText.component(QUEST_INFO_PROGRESS, progress, target);
    }

    /** A quest's reward line. */
    public static Component questInfoReward(String summary) {
        return MessageText.component(QUEST_INFO_REWARD, summary);
    }

    /** A guild quest cannot count for a player who has no guild. */
    public static Component questInfoNoGuild() {
        return MessageText.component(QUEST_INFO_NO_GUILD);
    }

    /** A completed quest and what it paid. */
    public static Component questCompleted(String title, String reward) {
        return MessageText.component(QUEST_COMPLETED_REWARD, title, reward);
    }

    /** The transient progress line shown in the action bar. */
    public static Component questProgress(String title, long progress, long target) {
        return MessageText.component(QUEST_PROGRESS_ACTION, title, progress, target);
    }

    /** A player's personal points and their guild's points. */
    public static Component questInfoPoints(long playerPoints, long guildPoints) {
        return MessageText.component(QUEST_INFO_POINTS, playerPoints, guildPoints);
    }

    /** The objective fragment for a block-break quest with no subject. */
    public static String questObjectiveBreakAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_BREAK_ANY);
    }

    /** The objective fragment for a block-break quest on one block. */
    public static String questObjectiveBreak(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_BREAK, subject);
    }

    /** The objective fragment for an entity-kill quest with no subject. */
    public static String questObjectiveKillAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_KILL_ANY);
    }

    /** The objective fragment for an entity-kill quest on one entity. */
    public static String questObjectiveKill(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_KILL, subject);
    }

    /** The objective fragment for an administrator-counted quest. */
    public static String questObjectiveAdmin() {
        return MessageText.resolve(QUEST_OBJECTIVE_ADMIN);
    }

    public static String questObjectivePlaceAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_PLACE_ANY);
    }

    public static String questObjectivePlace(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_PLACE, subject);
    }

    public static String questObjectiveCraftAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_CRAFT_ANY);
    }

    public static String questObjectiveCraft(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_CRAFT, subject);
    }

    public static String questObjectivePickupAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_PICKUP_ANY);
    }

    public static String questObjectivePickup(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_PICKUP, subject);
    }

    public static String questObjectiveConsumeAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_CONSUME_ANY);
    }

    public static String questObjectiveConsume(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_CONSUME, subject);
    }

    public static String questObjectiveBreedAny() {
        return MessageText.resolve(QUEST_OBJECTIVE_BREED_ANY);
    }

    public static String questObjectiveBreed(String subject) {
        return MessageText.resolve(QUEST_OBJECTIVE_BREED, subject);
    }

    /** One personal-point figure in a reward summary. */
    public static String questRewardPp(long points) {
        return MessageText.resolve(QUEST_REWARD_PP, points);
    }

    /** One guild-point figure in a reward summary. */
    public static String questRewardGp(long points) {
        return MessageText.resolve(QUEST_REWARD_GP, points);
    }

    /** One Scrip figure a personal quest pays. */
    public static String questRewardScrip(long scrip) {
        return MessageText.resolve(QUEST_REWARD_SCRIP, scrip);
    }

    /** One Scrip total a guild quest divides among eligible contributors. */
    public static String questRewardScripShared(long scrip) {
        return MessageText.resolve(QUEST_REWARD_SCRIP_SHARED, scrip);
    }

    /** One item entry a personal quest pays, or a guild quest gives in full to each contributor. */
    public static String questRewardItem(long count, String itemId) {
        return MessageText.resolve(QUEST_REWARD_ITEM, count, itemId);
    }

    /** One item entry a guild quest divides among eligible contributors. */
    public static String questRewardItemShared(long count, String itemId) {
        return MessageText.resolve(QUEST_REWARD_ITEM_SHARED, count, itemId);
    }

    /** One item entry a guild quest gives in full to every eligible contributor. */
    public static String questRewardItemEach(long count, String itemId) {
        return MessageText.resolve(QUEST_REWARD_ITEM_EACH, count, itemId);
    }

    /** A reward summary for a quest that pays nothing, which validation refuses to store. */
    public static String questRewardNothing() {
        return MessageText.resolve(QUEST_REWARD_NOTHING);
    }

    /** The separator between two parts of a reward summary. */
    public static String questRewardSeparator() {
        return MessageText.resolve(QUEST_REWARD_SEPARATOR);
    }
}
