package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.*;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.network.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/** Server-thread menu sessions. The runtime and tests drive this same validation and service path. */
final class ClaimMenuActions {
    static final long ACTION_INTERVAL_TICKS = 10;

    interface Player extends ClaimMenuView.NameResolver {
        UUID id();
        Object connection();
        boolean connected();
        boolean supportsActions();
        ClaimKey key();
        boolean permits(String node);
        void send(CustomPacketPayload payload);
        CompletableFuture<Optional<UUID>> resolve(String input);
        /** Must enqueue onto the server thread, including when a lookup or storage failure completes on a worker. */
        void execute(Runnable task);
    }

    private static final class Session {
        final Object connection;
        Subscription subscription;
        Pending pending;
        long lastAttempt = Long.MIN_VALUE;
        long lastRateReply = Long.MIN_VALUE;

        Session(Object connection) { this.connection = connection; }
    }

    private static final class Subscription {
        ClaimMenuPayload last;
        Claim claim;
        ClaimService service;
        long lastRequest;
    }

    private record Pending(Subscription subscription, MenuActionRequest request, ClaimService service) { }

    private final Supplier<ClaimService> services;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private long sequence;
    private boolean running = true;

    ClaimMenuActions(Supplier<ClaimService> services) {
        this.services = Objects.requireNonNull(services, "services");
    }

    boolean open(Player player) {
        if (!running || !player.connected() || !player.permits(PermissionNodes.MENU_OPEN)) return false;
        Session session = sessions.compute(player.id(), (id, current) ->
                current != null && current.connection == player.connection() ? current : new Session(player.connection()));
        Subscription subscription = new Subscription();
        session.subscription = subscription;
        subscription.service = services.get();
        ClaimKey key = player.key();
        subscription.claim = claimAt(subscription.service, key);
        subscription.last = snapshot(player, subscription.service, subscription.claim, key, ++sequence, 1, true);
        com.dave.nusacore.server.panel.PanelRuntime.openFor(player.id(), subscription.last.menuId());
        player.send(subscription.last);
        return true;
    }

    void close(Player player, long menuId) {
        Session session = session(player);
        if (session == null) return;
        if (session.subscription != null && session.subscription.last.menuId() == menuId) {
            session.subscription = null;
        }
        // The subscription may already be gone because the player's menu permission was removed.
        com.dave.nusacore.server.panel.PanelRuntime.closeFor(player.id(), menuId);
    }

    void disconnect(UUID id) { sessions.remove(id); }
    void stop() { running = false; sessions.clear(); }
    void start() { running = true; }

    Set<UUID> subscribers() {
        Set<UUID> subscribed = new java.util.HashSet<>();
        sessions.forEach((id, session) -> { if (session.subscription != null) subscribed.add(id); });
        return subscribed;
    }

    void refresh(Player player) {
        Session session = session(player);
        if (session != null && session.subscription != null) refresh(player, session, false);
    }

    void receive(Player player, MenuActionRequest request, long tick) {
        Session session = session(player);
        if (session == null) return;
        Subscription subscription = session.subscription;
        if (subscription != null && request.menuId() == subscription.last.menuId()) {
            // A replay must not replace the original request's eventual durable outcome in the client.
            if (request.requestId() > 0 && request.requestId() <= subscription.lastRequest) return;
            if (request.requestId() > 0) subscription.lastRequest = request.requestId();
        }
        if (session.lastAttempt != Long.MIN_VALUE && tick - session.lastAttempt < ACTION_INTERVAL_TICKS) {
            if (session.lastRateReply == Long.MIN_VALUE || tick - session.lastRateReply >= ACTION_INTERVAL_TICKS) {
                session.lastRateReply = tick;
                reject(player, request, MenuActionResultPayload.RATE_LIMITED);
            }
            return;
        }
        session.lastAttempt = tick;
        if (subscription == null || request.menuId() != subscription.last.menuId()) {
            reject(player, request, MenuActionResultPayload.STALE_MENU);
            return;
        }
        if (!request.valid()) {
            reject(player, request, MenuActionResultPayload.INVALID_REQUEST);
            return;
        }
        if (session.pending != null) {
            reject(player, request, MenuActionResultPayload.PENDING);
            return;
        }
        String refusal = validate(player, session, subscription, request);
        if (refusal != null) {
            reject(player, request, refusal);
            return;
        }
        Pending pending = new Pending(subscription, request, subscription.service);
        session.pending = pending;
        if (request.action() == MenuAction.TRUST && request.targetUuid() == null) {
            try {
                player.resolve(request.target()).whenComplete((target, failure) -> dispatch(player, () -> {
                    if (!pending(player, session, pending)) return;
                    String denied = validate(player, session, subscription, request);
                    if (denied != null) {
                        finish(player, session, pending, ClaimResult.failure(denied));
                    } else if (failure != null || target == null || target.isEmpty()) {
                        finish(player, session, pending,
                                ClaimResult.failure(Messages.CLAIM_PLAYER_NOT_FOUND, request.target()));
                    } else {
                        mutate(player, session, pending, target.get());
                    }
                }));
            } catch (RuntimeException lookupFailure) {
                finish(player, session, pending, ClaimResult.failure(Messages.CLAIM_PLAYER_NOT_FOUND, request.target()));
            }
        } else {
            mutate(player, session, pending, request.targetUuid());
        }
    }

    private void mutate(Player player, Session session, Pending pending, UUID target) {
        MenuActionRequest request = pending.request();
        ClaimService service = pending.service();
        try {
            CompletableFuture<ClaimResult> result = switch (request.action()) {
                case CLAIM -> service.claimPlayer(player.id(), request.key());
                case UNCLAIM -> service.unclaimPlayer(player.id(), request.key());
                case REMOVE_ADMIN -> service.removeAdmin(request.key());
                case TRUST -> service.trust(player.id(), request.key(), target, scopes(request.scopeMask()));
                case UNTRUST -> request.scopeMask() == 0
                        ? service.untrust(player.id(), request.key(), target)
                        : service.untrust(player.id(), request.key(), target, scopes(request.scopeMask()));
            };
            result.whenComplete((outcome, failure) -> dispatch(player, () -> finish(player, session, pending,
                    failure != null || outcome == null ? ClaimResult.failure(Messages.CLAIM_STORAGE_ERROR) : outcome)));
        } catch (RuntimeException failure) {
            finish(player, session, pending, ClaimResult.failure(Messages.CLAIM_STORAGE_ERROR));
        }
    }

    private String validate(Player player, Session session, Subscription subscription, MenuActionRequest request) {
        if (!player.permits(PermissionNodes.MENU_OPEN)) {
            refresh(player, session, false);
            return Messages.NO_PERMISSION;
        }
        refresh(player, session, false);
        if (session.subscription != subscription || request.revision() != subscription.last.revision()
                || !request.key().equals(player.key())) return MenuActionResultPayload.STALE_MENU;
        if (!player.supportsActions()) return MenuActionResultPayload.INVALID_REQUEST;
        if (subscription.service == null || !subscription.service.ready()) return Messages.CLAIM_STORAGE_NOT_READY;
        // The capabilities were just rebuilt from current nodes, committed ownership and readiness.
        if (!subscription.last.view().allowedActions().contains(request.action())) return Messages.NO_PERMISSION;
        return null;
    }

    private boolean pending(Player player, Session session, Pending pending) {
        if (session(player) != session || session.pending != pending) return false;
        if (session.subscription != pending.subscription()) {
            session.pending = null;
            return false;
        }
        return true;
    }

    private void finish(Player player, Session session, Pending pending, ClaimResult result) {
        if (session(player) != session || session.pending != pending) return;
        session.pending = null;
        if (session.subscription != pending.subscription()) {
            if (session.subscription != null) refresh(player, session, true);
            return;
        }
        player.send(new MenuActionResultPayload(ClaimMenuProtocol.ACTION_VERSION, pending.request().menuId(),
                pending.request().requestId(), result.ok(), result.messageKey(),
                Arrays.stream(result.arguments()).map(String::valueOf).toList()));
        refresh(player, session, true);
    }

    private static void dispatch(Player player, Runnable task) {
        try {
            player.execute(task);
        } catch (RejectedExecutionException stopped) {
            // No game access or fallback execution is allowed on the lookup/storage worker during shutdown.
        }
    }

    private Session session(Player player) {
        if (!running || !player.connected()) return null;
        Session session = sessions.get(player.id());
        return session != null && session.connection == player.connection() ? session : null;
    }

    private void refresh(Player player, Session session, boolean force) {
        Subscription subscription = session.subscription;
        if (subscription == null) return;
        ClaimKey key = player.key();
        ClaimService service = services.get();
        Claim claim = claimAt(service, key);
        ClaimMenuPayload last = subscription.last;
        ClaimMenuPayload next = snapshot(player, service, claim, key, last.menuId(), last.revision() + 1, false);
        if (force || service != subscription.service || !Objects.equals(claim, subscription.claim)
                || !next.dimension().equals(last.dimension()) || next.chunkX() != last.chunkX()
                || next.chunkZ() != last.chunkZ() || !next.view().equals(last.view())) {
            subscription.last = next;
            subscription.service = service;
            subscription.claim = claim;
            player.send(next);
        }
        if (!player.permits(PermissionNodes.MENU_OPEN)) session.subscription = null;
    }

    private static Claim claimAt(ClaimService service, ClaimKey key) {
        return service != null && service.ready() ? service.claimAt(key).orElse(null) : null;
    }

    private static ClaimMenuPayload snapshot(Player player, ClaimService service, Claim claim, ClaimKey key,
            long menuId, long revision, boolean open) {
        String reason = !player.permits(PermissionNodes.MENU_OPEN) ? Messages.NO_PERMISSION
                : service == null || service.store().unavailable() ? Messages.CLAIM_READY_UNAVAILABLE
                : !service.ready() ? Messages.CLAIM_READY_LOADING : "";
        ClaimMenuView view;
        if (!reason.isEmpty()) {
            view = ClaimMenuView.unknown(key.chunkX(), key.chunkZ(), reason);
        } else {
            ClaimMenuView.Status status = claim == null ? ClaimMenuView.Status.WILDERNESS
                    : claim.owner() instanceof ClaimOwner.Player owner
                            ? owner.uuid().equals(player.id()) ? ClaimMenuView.Status.OWN : ClaimMenuView.Status.OTHER
                            : ClaimMenuView.Status.ADMIN;
            Set<MenuAction> actions = allowedActions(player, service, claim, key);
            String owner = claim != null && claim.owner() instanceof ClaimOwner.Player owned
                    ? player.nameOf(owned.uuid()) : "";
            if (owner.length() > ClaimMenuPayload.MAX_OWNER) owner = ((ClaimOwner.Player) claim.owner()).uuid().toString();
            view = new ClaimMenuView(status, owner, key.chunkX(), key.chunkZ(),
                    claim == null ? 0 : claim.createdAt().getEpochSecond(),
                    claim == null || claim.expiresAt() == null ? null : claim.expiresAt().getEpochSecond(),
                    ClaimMenuView.trustedFor(claim, status, player.id(), player, actions.contains(MenuAction.REMOVE_ADMIN)),
                    ClaimMenuView.scopesOf(claim, player.id()), service.ownsAnyClaim(player.id()) ? 1 : 0,
                    actions.stream().anyMatch(action -> action != MenuAction.CLAIM), actions, "");
        }
        return new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, menuId, open, key.dimension(),
                key.chunkX(), key.chunkZ(), view, revision);
    }

    private static Set<MenuAction> allowedActions(Player player, ClaimService service, Claim claim, ClaimKey key) {
        Set<MenuAction> actions = EnumSet.noneOf(MenuAction.class);
        if (!player.supportsActions()) return actions;
        if (claim == null) {
            if (player.permits(PermissionNodes.CLAIM_CREATE) && !service.ownsAnyClaim(player.id())) actions.add(MenuAction.CLAIM);
        } else {
            if (player.permits(PermissionNodes.CLAIM_ADMIN)) actions.add(MenuAction.REMOVE_ADMIN);
            if (claim.owner() instanceof ClaimOwner.Player owner && owner.uuid().equals(player.id())) {
                if (player.permits(PermissionNodes.CLAIM_UNCLAIM)) actions.add(MenuAction.UNCLAIM);
                // A suspended claim refuses trust changes at the service, so the menu must not offer them either.
                if (player.permits(PermissionNodes.CLAIM_TRUST) && !service.suspended(key)) {
                    actions.add(MenuAction.TRUST);
                    actions.add(MenuAction.UNTRUST);
                }
            }
        }
        return actions;
    }

    private static Set<TrustedPermission> scopes(int mask) {
        Set<TrustedPermission> scopes = EnumSet.noneOf(TrustedPermission.class);
        for (TrustedPermission permission : TrustedPermission.values()) {
            if ((mask & (1 << permission.ordinal())) != 0) scopes.add(permission);
        }
        return scopes;
    }

    private static void reject(Player player, MenuActionRequest request, String message) {
        if (request.menuId() < 1 || request.requestId() < 1 || !player.supportsActions()) return;
        player.send(new MenuActionResultPayload(ClaimMenuProtocol.ACTION_VERSION, request.menuId(), request.requestId(),
                false, message, List.of()));
    }
}
