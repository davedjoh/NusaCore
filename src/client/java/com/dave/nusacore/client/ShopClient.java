package com.dave.nusacore.client;

import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.network.ShopActionRequest;
import com.dave.nusacore.network.ShopActionResultPayload;
import com.dave.nusacore.network.ShopClosePayload;
import com.dave.nusacore.network.ShopPayload;
import com.dave.nusacore.network.ShopPreviewPayload;
import com.dave.nusacore.network.ShopPreviewRequest;
import com.dave.nusacore.network.ShopProtocol;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Client half of the shop: receives snapshots and previews, keeps one screen, and sends the staging box.
 *
 * <p>The screen never prices anything. It sends the types and amounts the player staged, plus the revision it was last
 * shown, and the server answers with what the box would pay. A stale revision is refused rather than silently
 * accepted, so a click made against a price that has already moved cannot take a different amount.
 */
final class ShopClient {
    private static final AtomicLong EPOCH = new AtomicLong();
    private static long requestCounter;
    private static long closedMenu;
    private static boolean protocolWarned;

    private ShopClient() { }

    static void install() {
        ShopProtocol.register();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() != handler) return;
            EPOCH.incrementAndGet();
            requestCounter = 0;
            closedMenu = 0;
            protocolWarned = false;
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            long disconnectedEpoch = EPOCH.incrementAndGet();
            client.execute(() -> {
                if (EPOCH.get() != disconnectedEpoch) return;
                if (client.screen instanceof ShopScreen screen) {
                    // The server is already gone, so closing must not try to tell it.
                    screen.detach();
                    client.setScreen(null);
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ShopPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            var connection = client.getConnection();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                boolean sameSession = EPOCH.get() == receivedEpoch && connection != null
                        && client.getConnection() == connection && connection.getConnection().isConnected();
                if (!sameSession || payload.menuId() <= closedMenu) return;
                if (!payload.isCurrentProtocol()) {
                    if (!protocolWarned) {
                        protocolWarned = true;
                        LoggerFactory.getLogger("nusacore").warn(
                                "Ignoring shop snapshot with protocol {} (this build speaks {})",
                                payload.protocolVersion(), ShopProtocol.PROTOCOL_VERSION);
                    }
                    return;
                }
                if (client.screen instanceof ShopScreen screen && screen.menuId() == payload.menuId()) {
                    screen.update(payload);
                } else {
                    client.setScreen(new ShopScreen(payload));
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ShopPreviewPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (EPOCH.get() != receivedEpoch) return;
                if (!payload.isCurrentProtocol()) return;
                if (!(client.screen instanceof ShopScreen screen) || screen.menuId() != payload.menuId()) return;
                screen.acceptPreview(payload);
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ShopActionResultPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (EPOCH.get() != receivedEpoch) return;
                if (!payload.isCurrentProtocol()) return;
                if (!(client.screen instanceof ShopScreen screen) || screen.menuId() != payload.menuId()) return;
                screen.acceptResult(payload);
            });
        });
    }

    /** Sends one sale: every staged type and its amount. The server decides what that pays. */
    static long sell(long menuId, long revision, List<ShopLine> lines) {
        if (Minecraft.getInstance().getConnection() == null || lines.isEmpty()
                || !ClientPlayNetworking.canSend(ShopActionRequest.TYPE)) return 0;
        long requestId = ++requestCounter;
        ClientPlayNetworking.send(new ShopActionRequest(ShopProtocol.ACTION_VERSION, menuId, revision, requestId,
                lines));
        return requestId;
    }

    /** Asks what the staged box would pay. Writes nothing, so it cannot make a sale stale. */
    static boolean preview(long menuId, long revision, long requestId, List<ShopLine> lines) {
        if (Minecraft.getInstance().getConnection() == null || lines.isEmpty()
                || !ClientPlayNetworking.canSend(ShopPreviewRequest.TYPE)) return false;
        ClientPlayNetworking.send(new ShopPreviewRequest(ShopProtocol.PREVIEW_VERSION, menuId, revision, requestId,
                lines));
        return true;
    }

    /** Tells the server the screen closed, so its session does not outlive the screen. */
    static void close(long menuId) {
        closedMenu = Math.max(closedMenu, menuId);
        if (Minecraft.getInstance().getConnection() == null || !ClientPlayNetworking.canSend(ShopClosePayload.TYPE)) return;
        ClientPlayNetworking.send(new ShopClosePayload(menuId));
    }
}
