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
    private long nextMenuId = 1;
    private long revision = 1;
    private int ticks;
    private boolean fileChanged;
    private CompletableFuture<Write> writing;

    private enum Write { SAVED, FILE_CHANGED, ERROR }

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
