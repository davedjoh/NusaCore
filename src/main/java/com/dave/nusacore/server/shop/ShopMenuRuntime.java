package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.shop.BulkPricing;
import com.dave.nusacore.core.shop.SaleQuote;
import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.core.shop.ShopResult;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.network.ShopActionRequest;
import com.dave.nusacore.network.ShopActionResultPayload;
import com.dave.nusacore.network.ShopClosePayload;
import com.dave.nusacore.network.ShopPayload;
import com.dave.nusacore.network.ShopPreviewPayload;
import com.dave.nusacore.network.ShopPreviewRequest;
import com.dave.nusacore.network.ShopProtocol;
import com.dave.nusacore.server.storage.CurrencyStorageLifecycle;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The server half of the shop: the screen's snapshots, the sale action, the price preview, and the keeper's right
 * click.
 *
 * <p>Every decision happens here. The client is sent prices it may display and nothing else; it cannot ask for a
 * different price, and it cannot sell an item the server does not see in the player's inventory. A request carries the
 * staging box's lines — a type and an amount each — and the server clamps every amount to what it can see before
 * pricing anything.
 *
 * <p>A sale is taken in this order, per line: remove the items, ask the shop to record the sale, and put the items back
 * if the answer is a definite failure. An unknown answer keeps the items where they are and says so, because the Scrip
 * may already have been paid. That ordering is the only one where a crash can cost a player items they can get back,
 * never Scrip they cannot.
 *
 * <p>The preview and sale use the same pricing function. The sale accepts a preview only while its quoted catalog
 * prices still apply; an already accepted batch keeps those catalog prices until all its lines finish.
 *
 * <p>The screen is refreshed every second while it is open, which is what makes the price a player sees the price they
 * will be paid: a sale by anyone in the same guild, or the hourly recovery, changes the number on the row.
 *
 * <p>There is one way in: a right click on a keeper. How close the player has to stand is vanilla's own reach, so the
 * mod does not add a radius of its own; and a sale is only accepted from a live menu session, which nothing but a
 * right click can create. Chat cannot open the shop and cannot sell.
 */
public final class ShopMenuRuntime {
    /** How often an open screen is refreshed. A price changes on a sale or on the hour, so once a second is plenty. */
    private static final int REFRESH_INTERVAL_TICKS = 20;
    /** The name a keeper carries, so a player can tell what it is before clicking. */
    public static final String KEEPER_NAME = "Penjual";

    private static ShopMenuRuntime instance;

    private final Map<UUID, Session> sessions = new HashMap<>();
    private long nextMenuId = 1;
    private long ticks;

    private static final class Session {
        private final long menuId;
        private long revision = 1;
        private long lastRequestId;
        private boolean pending;
        private QuoteBasis preview;

        private Session(long menuId) {
            this.menuId = menuId;
        }
    }

    record QuoteBasis(ShopCatalog catalog, List<ShopLine> lines) {
        boolean matches(ShopCatalog current, List<ShopLine> requested) {
            return current != null && lines.equals(requested)
                    && lines.stream().allMatch(line -> catalog.price(line.itemId()).equals(current.price(line.itemId())));
        }
    }

    public static void install() {
        ShopProtocol.register();
        ShopMenuRuntime runtime = new ShopMenuRuntime();
        instance = runtime;
        runtime.register();
    }

    /** The runtime for this session, or empty before the server installed it. */
    public static Optional<ShopMenuRuntime> current() {
        return Optional.ofNullable(instance);
    }

    private void register() {
        ServerPlayNetworking.registerGlobalReceiver(ShopActionRequest.TYPE,
                (payload, context) -> sell(context.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(ShopPreviewRequest.TYPE,
                (payload, context) -> preview(context.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(ShopClosePayload.TYPE,
                (payload, context) -> close(context.player().getUUID(), payload.menuId()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> sessions.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> sessions.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % REFRESH_INTERVAL_TICKS != 0) return;
            for (UUID id : List.copyOf(sessions.keySet())) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player == null || !ServerPlayNetworking.canSend(player, ShopPayload.TYPE)) {
                    sessions.remove(id);
                } else {
                    refresh(player);
                }
            }
        });
        // The keeper answers a right click before vanilla builds its trade screen. Returning a consuming result from
        // here stops the villager from opening one at all, which is what keeps Scrip the only currency in the shop.
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (!(player instanceof ServerPlayer serverPlayer) || world.isClientSide()) return InteractionResult.PASS;
            if (!ShopNpc.isKeeper(entity)) return InteractionResult.PASS;
            if (!PermissionNodes.check(serverPlayer, PermissionNodes.SHOP_SELL)) {
                serverPlayer.sendSystemMessage(Messages.noPermission());
                return InteractionResult.FAIL;
            }
            open(serverPlayer);
            return InteractionResult.SUCCESS;
        });
    }

    /**
     * Opens the shop for a player, or answers why it cannot open.
     *
     * @return true when a snapshot was sent
     */
    public boolean open(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, ShopPayload.TYPE)) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_CLIENT_REQUIRED));
            return false;
        }
        ShopService service = ShopStorageLifecycle.service().orElse(null);
        if (service == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE));
            return false;
        }
        Session session = sessions.get(player.getUUID());
        if (session == null) {
            session = new Session(nextMenuId++);
            sessions.put(player.getUUID(), session);
        }
        ServerPlayNetworking.send(player, snapshot(player, service, session));
        return true;
    }

    private void refresh(ServerPlayer player) {
        Session session = sessions.get(player.getUUID());
        ShopService service = ShopStorageLifecycle.service().orElse(null);
        if (session == null || service == null) return;
        ServerPlayNetworking.send(player, snapshot(player, service, session));
    }

    /** Give a changed catalog a new snapshot revision before processing further sale requests. */
    void catalogChanged(MinecraftServer server) {
        for (UUID id : List.copyOf(sessions.keySet())) {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null && ServerPlayNetworking.canSend(player, ShopPayload.TYPE)) refresh(player);
        }
    }

    private void close(UUID playerId, long menuId) {
        Session session = sessions.get(playerId);
        if (session != null && session.menuId == menuId) sessions.remove(playerId);
    }

    /** Builds the payload a client may display. Prices are per viewer, so this is never shared between players. */
    private ShopPayload snapshot(ServerPlayer player, ShopService service, Session session) {
        session.revision++;
        byte readiness;
        if (!service.configured()) {
            readiness = ShopPayload.NOT_CONFIGURED;
        } else if (service.unavailable()) {
            readiness = ShopPayload.UNAVAILABLE;
        } else if (!service.ready()) {
            readiness = ShopPayload.LOADING;
        } else {
            readiness = ShopPayload.READY;
        }
        BulkPricing pricing = service.pricing().orElse(null);
        int threshold = pricing == null ? 0 : pricing.threshold();
        int dropPercent = pricing == null ? 0 : pricing.dropPercentPerUnit();
        int recovery = pricing == null ? 0 : pricing.recoveryPercentPerHour();
        ShopCatalog catalog = service.catalog().orElse(null);
        Map<Item, Integer> carried = ShopInventory.counts(player);
        List<ShopPayload.Entry> entries = new ArrayList<>();
        int total = 0;
        if (catalog != null) {
            total = catalog.size();
            for (Map.Entry<String, Long> priced : catalog.prices().entrySet()) {
                if (entries.size() >= ShopPayload.MAX_ENTRIES) break;
                Optional<Item> item = ShopInventory.itemOf(priced.getKey());
                int held = item.map(value -> carried.getOrDefault(value, 0)).orElse(0);
                int penalty = service.penaltyOf(player.getUUID(), priced.getKey(), service.now());
                entries.add(new ShopPayload.Entry(priced.getKey(), priced.getValue(), penalty, held));
            }
        }
        return new ShopPayload(ShopProtocol.PROTOCOL_VERSION, session.menuId, session.revision, readiness,
                balanceOf(player.getUUID()), threshold, dropPercent, recovery,
                catalog == null ? 0L : catalog.defaultPrice(), entries, total);
    }

    private static long balanceOf(UUID playerId) {
        CurrencyService currency = CurrencyStorageLifecycle.service().orElse(null);
        if (currency == null || !currency.ready()) return 0L;
        return currency.balance(playerId).orElse(0L);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Preview
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Prices the staging box without selling anything.
     *
     * <p>Keep the quote's catalog and selection in the session, without touching inventory or storage. A request
     * against an old snapshot cannot replace that quote.
     */
    void preview(ServerPlayer player, ShopPreviewRequest request) {
        if (request.protocolVersion() != ShopProtocol.PREVIEW_VERSION || request.requestId() < 1
                || !ServerPlayNetworking.canSend(player, ShopPreviewPayload.TYPE)) return;
        Session session = sessions.get(player.getUUID());
        ShopService service = ShopStorageLifecycle.service().orElse(null);
        if (session == null || service == null || request.menuId() != session.menuId
                || request.revision() != session.revision) {
            long menu = session == null ? 0L : session.menuId;
            ServerPlayNetworking.send(player, new ShopPreviewPayload(ShopProtocol.PREVIEW_VERSION, menu,
                    Math.max(1L, request.requestId()), false, List.of(), 0L));
            return;
        }
        List<ShopLine> lines = ShopLine.clamp(request.lines(), carriedIds(player));
        List<ShopPreviewPayload.Quote> quotes = new ArrayList<>(lines.size());
        var catalog = service.catalog().orElse(null);
        Instant at = service.now();
        long total = 0;
        for (ShopLine line : lines) {
            var quote = service.quote(catalog, player.getUUID(), line.itemId(), line.count(), at);
            if (quote.isEmpty()) continue;
            SaleQuote priced = quote.get();
            quotes.add(new ShopPreviewPayload.Quote(line.itemId(), line.count(), priced.total(),
                    priced.effectivePercent()));
            total += priced.total();
        }
        session.preview = total > 0 && lines.equals(request.lines()) && quotes.size() == lines.size()
                ? new QuoteBasis(catalog, lines) : null;
        ServerPlayNetworking.send(player, new ShopPreviewPayload(ShopProtocol.PREVIEW_VERSION, session.menuId,
                request.requestId(), true, quotes, total));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Selling
    // ---------------------------------------------------------------------------------------------------------

    /** The sale itself: one path, taken by the screen's Jual button and by nothing else. */
    void sell(ServerPlayer player, ShopActionRequest request) {
        if (request.requestId() < 1 || !ServerPlayNetworking.canSend(player, ShopActionResultPayload.TYPE)) return;
        Session session = sessions.get(player.getUUID());
        if (session == null || session.menuId != request.menuId()) {
            send(player, ShopActionResultPayload.STALE_MENU, request.requestId(), false, true, "");
            return;
        }
        if (!request.valid()) {
            send(player, ShopActionResultPayload.INVALID_REQUEST, request.requestId(), false, true, "");
            return;
        }
        if (request.revision() != session.revision) {
            send(player, ShopActionResultPayload.STALE_MENU, request.requestId(), false, true, "");
            refresh(player);
            return;
        }
        if (session.pending) {
            send(player, ShopActionResultPayload.PENDING, request.requestId(), false, true, "");
            return;
        }
        if (request.requestId() <= session.lastRequestId) {
            send(player, ShopActionResultPayload.INVALID_REQUEST, request.requestId(), false, true, "");
            return;
        }
        session.lastRequestId = request.requestId();

        ShopService service = ShopStorageLifecycle.service().orElse(null);
        if (service == null) {
            send(player, Messages.SHOP_STORAGE_UNAVAILABLE, request.requestId(), false, true);
            return;
        }
        if (!PermissionNodes.check(player, PermissionNodes.SHOP_SELL)) {
            send(player, Messages.NO_PERMISSION, request.requestId(), false, true, "");
            return;
        }
        var catalog = service.catalog().orElse(null);
        if (session.preview == null || !session.preview.matches(catalog, request.lines())) {
            send(player, ShopActionResultPayload.STALE_MENU, request.requestId(), false, true, "");
            refresh(player);
            return;
        }

        List<ShopLine> lines = ShopLine.clamp(request.lines(), carriedIds(player));
        if (lines.isEmpty()) {
            send(player, Messages.SHOP_NOTHING_TO_SELL, request.requestId(), false, true, "?");
            return;
        }
        session.pending = true;
        session.preview = null;
        long requestId = request.requestId();
        sellLines(player, service, catalog, service.now(), lines, 0, new SaleTally(), tally -> {
            session.pending = false;
            if (sessions.get(player.getUUID()) != session) return;
            ShopResult answer = tally.answer(balanceOf(player.getUUID()));
            send(player, answer.messageKey(), requestId, answer.ok(), answer.definite(), argumentsOf(answer));
            refresh(player);
        });
    }

    /**
     * Takes the lines one at a time, in the order the screen sent them.
     *
     * <p>Sequential on purpose: two lines of the same type cannot be priced against each other's penalty, and a line
     * that fails leaves the later ones untouched rather than dragging them down with it.
     */
    private void sellLines(ServerPlayer player, ShopService service, ShopCatalog catalog, Instant at, List<ShopLine> lines,
            int index, SaleTally tally, Consumer<SaleTally> done) {
        if (index >= lines.size()) {
            done.accept(tally);
            return;
        }
        ShopLine line = lines.get(index);
        Optional<Item> item = ShopInventory.itemOf(line.itemId());
        Optional<SaleQuote> quoted = item.isEmpty() ? Optional.empty()
                : service.quote(catalog, player.getUUID(), line.itemId(), line.count(), at);
        if (quoted.isEmpty()) {
            tally.failed(Messages.SHOP_ITEM_NOT_BUYABLE, line.itemId());
            sellLines(player, service, catalog, at, lines, index + 1, tally, done);
            return;
        }
        List<ItemStack> taken = ShopInventory.remove(player, item.get(), line.count());
        if (taken.stream().mapToInt(ItemStack::getCount).sum() != line.count()) {
            // Inventory may have changed while an earlier line of the batch was committing.
            ShopInventory.giveBack(player, taken);
            tally.failed(Messages.SHOP_NOTHING_TO_SELL, line.itemId());
            sellLines(player, service, catalog, at, lines, index + 1, tally, done);
            return;
        }
        SaleQuote quote = quoted.get();
        MinecraftServer server = player.getServer();
        service.sell(catalog, player.getUUID(), line.itemId(), line.count(), at).whenComplete((result, failure) -> {
            if (server == null) return;
            server.execute(() -> {
                if (failure != null || result == null) {
                    ShopInventory.giveBack(player, taken);
                    tally.unknown();
                } else {
                    if (!result.ok() && result.definite()) ShopInventory.giveBack(player, taken);
                    if (result.ok()) tally.sold(quote);
                    else if (result.definite()) tally.failed(result.messageKey(), line.itemId());
                    else tally.unknown();
                }
                sellLines(player, service, catalog, at, lines, index + 1, tally, done);
            });
        });
    }

    /** Running totals for one batch sale, so the player gets one sentence rather than one per type. */
    private static final class SaleTally {
        private int soldTypes;
        private int soldUnits;
        private long paid;
        private int failedTypes;
        private String firstFailure = Messages.SHOP_NOTHING_TO_SELL;
        private String firstFailureArgument = "?";
        private boolean unknown;

        private void sold(SaleQuote quote) {
            soldTypes++;
            soldUnits += quote.count();
            paid += quote.total();
        }

        private void failed(String key, String argument) {
            if (failedTypes == 0) {
                firstFailure = key;
                firstFailureArgument = argument;
            }
            failedTypes++;
        }

        private void unknown() {
            unknown = true;
        }

        private ShopResult answer(long balance) {
            if (unknown) return ShopResult.unknown(Messages.SHOP_SALE_UNKNOWN);
            if (soldTypes == 0) return ShopResult.failure(firstFailure, firstFailureArgument);
            if (failedTypes == 0) {
                return ShopResult.success(Messages.SHOP_SOLD_BATCH, soldTypes, soldUnits, paid, balance);
            }
            return ShopResult.failure(Messages.SHOP_SOLD_BATCH_PARTIAL, soldTypes, paid, failedTypes);
        }
    }

    /** What the player carries, keyed by registry id, which is what a line is named by. */
    private static Map<String, Integer> carriedIds(ServerPlayer player) {
        Map<String, Integer> carried = new HashMap<>();
        for (Map.Entry<Item, Integer> entry : ShopInventory.counts(player).entrySet()) {
            ShopInventory.idOf(new ItemStack(entry.getKey())).ifPresent(id -> carried.put(id, entry.getValue()));
        }
        return carried;
    }

    private static String[] argumentsOf(ShopResult result) {
        Object[] arguments = result.arguments();
        String[] rendered = new String[arguments.length];
        for (int index = 0; index < arguments.length; index++) {
            rendered[index] = String.valueOf(arguments[index]);
        }
        return rendered;
    }

    private void send(ServerPlayer player, String messageKey, long requestId, boolean success, boolean definite,
            String... arguments) {
        Session session = sessions.get(player.getUUID());
        if (session == null) return;
        ServerPlayNetworking.send(player, new ShopActionResultPayload(ShopProtocol.ACTION_VERSION, session.menuId,
                requestId, success, definite, messageKey, List.of(arguments)));
    }
}
