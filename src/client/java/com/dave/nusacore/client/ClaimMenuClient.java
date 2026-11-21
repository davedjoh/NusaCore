package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimMenuInbound;
import com.dave.nusacore.core.claim.ClaimMenuState;
import com.dave.nusacore.network.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;

final class ClaimMenuClient {
    private static final ClaimMenuState ORDER = new ClaimMenuState();
    private static final AtomicLong EPOCH = new AtomicLong();
    /** One warning per connection, so a mismatched client does not fill the log. */
    private static boolean protocolWarned;
    private ClaimMenuClient() { }

    static void install() {
        ClaimMenuProtocol.register();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() != handler) return;
            EPOCH.incrementAndGet();
            protocolWarned = false;
            ORDER.reset();
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            long disconnectedEpoch = EPOCH.incrementAndGet();
            // Fabric may fire disconnect on Netty; only invalidate the epoch there, never touch screens or view state.
            client.execute(() -> {
                if (EPOCH.get() != disconnectedEpoch
                        || client.getConnection() != null && client.getConnection() != handler) return;
                protocolWarned = false;
                if (client.screen instanceof ClaimMenuScreen) client.setScreen(null);
                ORDER.reset();
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ClaimMenuPayload.TYPE, (payload, context) -> {
            var client = context.client();
            var connection = client.getConnection();
            long receivedEpoch = EPOCH.get();
            // Check the connection again on the client thread so late work cannot affect a new menu.
            client.execute(() -> {
                boolean sameSession = EPOCH.get() == receivedEpoch && connection != null
                        && client.getConnection() == connection && connection.getConnection().isConnected();
                // The ordering gate is only consulted once the session and the protocol version have been accepted, so
                // a foreign or stale snapshot can never move it.
                boolean ordered = sameSession && payload.isCurrentProtocol()
                        && ORDER.accept(payload.menuId(), payload.open());
                var decision = ClaimMenuInbound.decide(sameSession, payload.isCurrentProtocol(), ordered,
                        payload.open());
                switch (decision) {
                    case IGNORE_STALE_SESSION -> { }
                    case IGNORE_PROTOCOL -> {
                        if (!protocolWarned) {
                            protocolWarned = true;
                            LoggerFactory.getLogger("nusacore").warn(
                                    "Ignoring claim menu snapshot with protocol {} (this build speaks {}); the menu"
                                            + " stays unavailable", payload.protocolVersion(),
                                    ClaimMenuProtocol.PROTOCOL_VERSION);
                        }
                    }
                    case IGNORE_ORDER -> { }
                    case OPEN -> {
                        if (client.screen instanceof ClaimMenuScreen screen && screen.menuId() == payload.menuId()) {
                            screen.update(payload);
                        } else client.setScreen(new ClaimMenuScreen(payload));
                    }
                    case UPDATE -> {
                        if (client.screen instanceof ClaimMenuScreen screen
                                && screen.menuId() == payload.menuId()) screen.update(payload);
                    }
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(MenuActionResultPayload.TYPE, (payload, context) -> {
            var client = context.client();
            var connection = client.getConnection();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (EPOCH.get() != receivedEpoch || connection == null || client.getConnection() != connection
                        || !connection.getConnection().isConnected()
                        || !payload.isCurrentProtocol()) return;
                if (client.screen instanceof ClaimMenuScreen screen && screen.menuId() == payload.menuId()) {
                    screen.acceptResult(payload);
                }
            });
        });
    }

    private static boolean connected() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.getConnection().isConnected();
    }

    static boolean canSendActions() { return connected() && ClientPlayNetworking.canSend(MenuActionRequest.TYPE); }

    static boolean send(MenuActionRequest request) {
        if (!canSendActions() || !request.valid()) return false;
        ClientPlayNetworking.send(request);
        return true;
    }

    static void close(long menuId) {
        ORDER.close(menuId);
        if (connected() && ClientPlayNetworking.canSend(CloseClaimMenuPayload.TYPE)) {
            ClientPlayNetworking.send(new CloseClaimMenuPayload(menuId));
        }
    }
}

