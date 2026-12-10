package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopCatalogEdit;
import com.dave.nusacore.core.shop.ShopCatalogFile;
import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.network.ShopAdminPayload;
import com.dave.nusacore.network.ShopAdminPayload.Result;
import com.dave.nusacore.network.ShopAdminPayload.State;
import com.dave.nusacore.network.ShopAdminRequest;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** A server-thread session per editor, with one in-flight write to the shared catalog. */
public final class ShopAdminRuntime {
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");
    private static ShopAdminRuntime runtime;

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Executor io;
    /** The catalog change this server run may undo: the last committed one, and only while no newer edit lands. */
    private Commit lastEdit;
    private final Map<UUID, Pending> pendingUndo = new HashMap<>();
    private long nextMenuId = 1;
    private long revision = 1;
    private int ticks;
    private boolean fileChanged;
    private CompletableFuture<Write> writing;

    private enum Write { SAVED, FILE_CHANGED, ERROR }

    /** One committed catalog change, kept so the inverse can be planned from the prices it replaced. */
    private record Commit(UUID actor, ShopCatalogEdit.Action action, String itemId, long before, long after,
            long revision) { }

    /** A preview one admin asked for; the confirmation is bound to them, that exact commit, and that revision. */
    private record Pending(Commit commit, long revision) { }

    private static final class Session {
        private final ServerPlayer player;
        private final long id;
        private long lastRequest;
        private State lastState;

        private Session(ServerPlayer player, long id) {
            this.player = player;
            this.id = id;
        }
    }

    ShopAdminRuntime(Executor io) { this.io = io; }

    public static void install() {
        var instance = new ShopAdminRuntime(Util.ioPool());
        runtime = instance;
        ServerPlayNetworking.registerGlobalReceiver(ShopAdminRequest.TYPE,
                (payload, context) -> instance.handle(context.server(), context.player(), payload));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> instance.disconnect(handler.getPlayer()));
        ServerTickEvents.END_SERVER_TICK.register(instance::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> instance.stop());
    }

    static boolean open(ServerPlayer player) {
        if (runtime == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE));
            return false;
        }
        return runtime.openEditor(player);
    }

    boolean openEditor(ServerPlayer player) {
        if (!allowed(player)) {
            player.sendSystemMessage(Messages.noPermission());
            return false;
        }
        if (!ServerPlayNetworking.canSend(player, ShopAdminPayload.TYPE)) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_ADMIN_CLIENT_REQUIRED));
            return false;
        }
        var session = new Session(player, nextMenuId++);
        sessions.put(player.getUUID(), session);
        send(session, 0, Result.OPEN);
        return true;
    }

    private static boolean allowed(ServerPlayer player) {
        return PermissionNodes.check(player, PermissionNodes.SHOP_CATALOG);
    }

    private void disconnect(ServerPlayer player) {
        Session session = sessions.get(player.getUUID());
        if (session != null && session.player == player) sessions.remove(player.getUUID());
    }

    private void stop() {
        sessions.clear();
        pendingUndo.clear();
        lastEdit = null;
        // A file write already accepted can finish even if the client closed or the server shuts down.
        if (writing != null) writing.join();
        writing = null;
        revision = 1;
        fileChanged = false;
    }

    private void tick(MinecraftServer server) {
        if (++ticks % 20 != 0 || sessions.isEmpty()) return;
        for (Session session : List.copyOf(sessions.values())) {
            var player = session.player;
            if (server.getPlayerList().getPlayer(player.getUUID()) != player
                    || !ServerPlayNetworking.canSend(player, ShopAdminPayload.TYPE)) {
                disconnect(player);
                continue;
            }
            if (state(player, service()) != session.lastState) send(session, 0, Result.SYNC);
        }
    }

    void handle(MinecraftServer server, ServerPlayer player, ShopAdminRequest request) {
        Session session = sessions.get(player.getUUID());
        if (session == null || session.player != player || session.id != request.menuId() || !request.valid()) return;
        if (request.operation() == ShopAdminRequest.Operation.CLOSE) {
            disconnect(player);
            return;
        }
        if (!allowed(player)) {
            send(session, request.requestId(), Result.SYNC);
            return;
        }
        if (request.requestId() <= session.lastRequest) return;
        session.lastRequest = request.requestId();
        ShopService service = service();
        if (state(player, service) != State.READY) {
            send(session, request.requestId(), Result.SYNC);
            return;
        }
        if (request.revision() != revision) {
            send(session, request.requestId(), Result.STALE);
            return;
        }
        if (writing != null) {
            send(session, request.requestId(), Result.BUSY);
            return;
        }
        var current = service.catalog().orElseThrow();
        var plan = ShopCatalogEdit.plan(current, request.operation().edit(), request.itemId(), request.price(),
                ShopAdminRuntime::registered, ShopInventory.handId(player).orElse(null));
        Result result = switch (plan.status()) {
            case CHANGE -> null;
            case UNCHANGED -> Result.UNCHANGED;
            case INVALID, WILDCARD -> Result.INVALID;
            case NOT_APPROVED -> Result.NOT_APPROVED;
            case ALREADY_PRICED -> Result.ALREADY_PRICED;
            case NOT_PRICED -> Result.NOT_PRICED;
        };
        if (result != null) {
            send(session, request.requestId(), result);
            return;
        }
        var file = ShopStorageLifecycle.catalogFile().orElseThrow();
        CompletableFuture<Write> write;
        try {
            write = CompletableFuture.supplyAsync(() -> persist(file, plan.catalog()), io);
        } catch (RejectedExecutionException rejected) {
            send(session, request.requestId(), Result.WRITE_FAILED);
            return;
        }
        writing = write;
        write.thenAccept(outcome -> server.execute(() -> {
            if (writing != write) return;
            writing = null;
            if (outcome == Write.SAVED) {
                service.publishCatalog(plan.catalog());
                revision++;
                lastEdit = new Commit(player.getUUID(), request.operation().edit(), request.itemId(),
                        current.prices().getOrDefault(request.itemId(), 0L),
                        plan.catalog().prices().getOrDefault(request.itemId(), 0L), revision);
                // A pending preview is left in place; its confirmation compares the commit and revision and is
                // refused as stale, which tells the admin why it cannot run instead of silently forgetting it.
                LOGGER.info("Shop catalog: {} changed {} from {} to {}", player.getUUID(), request.itemId(),
                        current.prices().get(request.itemId()), plan.catalog().prices().get(request.itemId()));
                ShopMenuRuntime.current().ifPresent(buyerMenus -> buyerMenus.catalogChanged(server));
            } else if (outcome == Write.FILE_CHANGED) {
                fileChanged = true;
                LOGGER.warn("Shop config changed outside the catalog editor. Restart before editing again.");
            }
            var active = sessions.get(player.getUUID());
            if (active == session) {
                send(session, request.requestId(), outcome == Write.SAVED ? Result.SAVED : Result.WRITE_FAILED);
            }
            if (outcome != Write.ERROR) {
                for (var other : List.copyOf(sessions.values())) {
                    if (other != session) send(other, 0, Result.SYNC);
                }
            }
        }));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Undo of the last catalog change, through chat
    // ---------------------------------------------------------------------------------------------------------

    static boolean undoPreview(ServerPlayer player) {
        if (runtime == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE));
            return false;
        }
        return runtime.previewUndo(player);
    }

    static boolean undoConfirm(ServerPlayer player) {
        if (runtime == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE));
            return false;
        }
        return runtime.confirmUndo(player);
    }

    /**
     * Shows what the newest committed change was and what its inverse would do. The preview is kept per admin, so only
     * the player who read it can confirm it, and only against the same commit at the same revision.
     */
    boolean previewUndo(ServerPlayer player) {
        ShopService service = service();
        Component refusal = undoRefusal(player, service);
        if (refusal != null) {
            player.sendSystemMessage(refusal);
            return false;
        }
        Commit commit = lastEdit;
        if (commit == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_UNDO_NONE));
            return false;
        }
        pendingUndo.put(player.getUUID(), new Pending(commit, revision));
        String name = ShopInventory.displayName(commit.itemId());
        player.sendSystemMessage(switch (commit.action()) {
            case ADD -> MessageText.component(Messages.SHOP_UNDO_PREVIEW_REMOVE, name, commit.after());
            case UPDATE -> MessageText.component(Messages.SHOP_UNDO_PREVIEW_UPDATE, name, commit.before(),
                    commit.after(), commit.before());
            case REMOVE -> MessageText.component(Messages.SHOP_UNDO_PREVIEW_RESTORE, name, commit.before());
        });
        return true;
    }

    /**
     * Applies the inverse of the previewed change through the same file and publish path as an editor write. A delayed
     * confirmation is refused once any newer commit lands, and the slot is consumed only after the file is saved.
     */
    boolean confirmUndo(ServerPlayer player) {
        Pending pending = pendingUndo.get(player.getUUID());
        if (pending == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_UNDO_NO_PENDING));
            return false;
        }
        ShopService service = service();
        Component refusal = undoRefusal(player, service);
        if (refusal != null) {
            if (state(player, service) == State.DENIED) pendingUndo.remove(player.getUUID());
            player.sendSystemMessage(refusal);
            return false;
        }
        Commit commit = pending.commit();
        if (lastEdit != commit || revision != pending.revision() || commit.revision() != revision) {
            pendingUndo.remove(player.getUUID());
            player.sendSystemMessage(MessageText.component(Messages.SHOP_UNDO_STALE));
            return false;
        }
        ShopCatalog current = service.catalog().orElseThrow();
        ShopCatalogEdit.Plan plan = inverse(current, commit);
        if (plan.status() != ShopCatalogEdit.Status.CHANGE) {
            pendingUndo.remove(player.getUUID());
            player.sendSystemMessage(planRefusal(commit, plan.status()));
            return false;
        }
        ShopCatalogFile file = ShopStorageLifecycle.catalogFile().orElse(null);
        MinecraftServer server = player.getServer();
        if (file == null || server == null) {
            player.sendSystemMessage(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE));
            return false;
        }
        long resulting = plan.catalog().prices().getOrDefault(commit.itemId(), 0L);
        CompletableFuture<Write> write;
        try {
            write = CompletableFuture.supplyAsync(() -> persist(file, plan.catalog()), io);
        } catch (RejectedExecutionException rejected) {
            pendingUndo.remove(player.getUUID());
            player.sendSystemMessage(MessageText.component(Messages.SHOP_UNDO_FAILED));
            return false;
        }
        writing = write;
        write.thenAccept(outcome -> server.execute(() -> {
            if (writing != write) return;
            writing = null;
            if (outcome == Write.SAVED) {
                service.publishCatalog(plan.catalog());
                revision++;
                lastEdit = null;
                pendingUndo.clear();
                LOGGER.info("Shop catalog: undo of {} {} by {} left price {}", commit.action(), commit.itemId(),
                        player.getUUID(), resulting);
                ShopMenuRuntime.current().ifPresent(buyerMenus -> buyerMenus.catalogChanged(server));
                player.sendSystemMessage(resulting == 0
                        ? MessageText.component(Messages.SHOP_UNDO_DONE_REMOVED,
                                ShopInventory.displayName(commit.itemId()))
                        : MessageText.component(Messages.SHOP_UNDO_DONE_PRICE,
                                ShopInventory.displayName(commit.itemId()), resulting));
                for (Session other : List.copyOf(sessions.values())) send(other, 0, Result.SYNC);
            } else if (outcome == Write.FILE_CHANGED) {
                fileChanged = true;
                LOGGER.warn("Shop config changed outside the catalog editor. Restart before editing again.");
                player.sendSystemMessage(MessageText.component(Messages.SHOP_UNDO_FILE_CHANGED));
            } else {
                player.sendSystemMessage(MessageText.component(Messages.SHOP_UNDO_FAILED));
            }
        }));
        return true;
    }

    private Component undoRefusal(ServerPlayer player, ShopService service) {
        State state = state(player, service);
        return switch (state) {
            case READY -> writing == null ? null : MessageText.component(Messages.SHOP_UNDO_BUSY);
            case DENIED -> Messages.noPermission();
            case FILE_CHANGED -> MessageText.component(Messages.SHOP_UNDO_FILE_CHANGED);
            case UNAVAILABLE -> MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE);
            case NOT_CONFIGURED -> MessageText.component(Messages.SHOP_NOT_CONFIGURED);
            case UNSUPPORTED_CONFIG -> MessageText.component(Messages.SHOP_UNDO_UNSUPPORTED);
            case LOADING -> MessageText.component(Messages.SHOP_STORAGE_LOADING);
        };
    }

    /** The plan that puts the catalog back the way it was before this commit. */
    private static ShopCatalogEdit.Plan inverse(ShopCatalog current, Commit commit) {
        return switch (commit.action()) {
            case ADD -> ShopCatalogEdit.plan(current, ShopCatalogEdit.Action.REMOVE, commit.itemId(), 0,
                    ShopAdminRuntime::registered, null);
            case UPDATE -> ShopCatalogEdit.plan(current, ShopCatalogEdit.Action.UPDATE, commit.itemId(),
                    commit.before(), ShopAdminRuntime::registered, null);
            // Adding with no held item keeps an unapproved legacy entry from coming back.
            case REMOVE -> ShopCatalogEdit.plan(current, ShopCatalogEdit.Action.ADD, commit.itemId(),
                    commit.before(), ShopAdminRuntime::registered, null);
        };
    }

    private static Component planRefusal(Commit commit, ShopCatalogEdit.Status status) {
        return switch (status) {
            case UNCHANGED -> MessageText.component(Messages.SHOP_UNDO_UNCHANGED);
            case NOT_APPROVED -> MessageText.component(Messages.SHOP_UNDO_LEGACY,
                    ShopInventory.displayName(commit.itemId()));
            case NOT_PRICED, ALREADY_PRICED -> MessageText.component(Messages.SHOP_UNDO_STALE);
            case INVALID, WILDCARD -> MessageText.component(Messages.SHOP_UNDO_UNSUPPORTED);
            case CHANGE -> throw new IllegalStateException("a change is not a refusal");
        };
    }

    private static Write persist(ShopCatalogFile file, ShopCatalog catalog) {
        try {
            return file.save(catalog) ? Write.SAVED : Write.FILE_CHANGED;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Shop catalog could not be saved", failure);
            return Write.ERROR;
        }
    }

    private static ShopService service() { return ShopStorageLifecycle.service().orElse(null); }

    private State state(ServerPlayer player, ShopService service) {
        if (!allowed(player)) return State.DENIED;
        if (fileChanged) return State.FILE_CHANGED;
        if (service == null || service.unavailable()) return State.UNAVAILABLE;
        var catalog = service.catalog().orElse(null);
        if (catalog == null) return State.NOT_CONFIGURED;
        if (catalog.buysEverything() || catalog.prices().keySet().stream().anyMatch(id -> !ShopLine.validId(id))) {
            return State.UNSUPPORTED_CONFIG;
        }
        return service.ready() ? State.READY : State.LOADING;
    }

    private void send(Session session, long requestId, Result result) {
        var player = session.player;
        if (!ServerPlayNetworking.canSend(player, ShopAdminPayload.TYPE)) {
            disconnect(player);
            return;
        }
        var service = service();
        State state = state(player, service);
        session.lastState = state;
        List<ShopAdminPayload.Entry> entries = state == State.READY
                ? entries(service.catalog().orElseThrow()) : List.of();
        ServerPlayNetworking.send(player, new ShopAdminPayload(session.id, revision, requestId, state, result, entries));
        if (state == State.DENIED) disconnect(player);
    }

    private static List<ShopAdminPayload.Entry> entries(ShopCatalog catalog) {
        var entries = new ArrayList<ShopAdminPayload.Entry>();
        catalog.prices().forEach((id, price) -> entries.add(new ShopAdminPayload.Entry(id, price,
                ShopCatalogEdit.canPrice(id, ShopAdminRuntime::registered))));
        for (String id : ShopCatalogEdit.addable(catalog, ShopAdminRuntime::registered)) {
            entries.add(new ShopAdminPayload.Entry(id, 0, true));
        }
        return entries;
    }

    private static boolean registered(String id) { return ShopInventory.itemOf(id).isPresent(); }
}
