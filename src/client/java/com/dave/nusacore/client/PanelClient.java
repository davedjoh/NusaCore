package com.dave.nusacore.client;

import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.network.PanelActionRequest;
import com.dave.nusacore.network.PanelActionResultPayload;
import com.dave.nusacore.network.PanelPayload;
import com.dave.nusacore.network.PanelProtocol;
import com.dave.nusacore.network.PanelRequest;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Client half of the /menu pages: asks for a page, keeps the last snapshot, and sends panel actions.
 *
 * <p>Pages share the id of the open book. The current page and revision live here so a redraw or resize does not
 * start another session.
 */
final class PanelClient {
    private static final AtomicLong EPOCH = new AtomicLong();
    private static long requestCounter;

    private static long menuId;
    private static long revision;
    private static PanelPage page;
    private static PanelPayload snapshot;

    private PanelClient() { }

    static void install() {
        PanelProtocol.register();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() != handler) return;
            EPOCH.incrementAndGet();
            requestCounter = 0;
            menuId = 0;
            revision = 0;
            page = null;
            snapshot = null;
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            long disconnectedEpoch = EPOCH.incrementAndGet();
            client.execute(() -> {
                if (EPOCH.get() != disconnectedEpoch) return;
                menuId = 0;
                revision = 0;
                page = null;
                snapshot = null;
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(PanelPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            var connection = client.getConnection();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (EPOCH.get() != receivedEpoch || connection == null || client.getConnection() != connection) return;
                if (!payload.isCurrentProtocol()) return;
                if (client.screen instanceof ClaimMenuScreen screen && screen.menuId() == payload.menuId()) {
                    screen.acceptPanel(payload);
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(PanelActionResultPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            var connection = client.getConnection();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (EPOCH.get() != receivedEpoch || connection == null || client.getConnection() != connection) return;
                if (!payload.isCurrentProtocol()) return;
                if (client.screen instanceof ClaimMenuScreen screen && screen.menuId() == payload.menuId()) {
                    screen.acceptPanelResult(payload);
                }
            });
        });
    }

    /** True when the server registered both halves of the panel channel. */
    static boolean supported() {
        return Minecraft.getInstance().getConnection() != null
                && ClientPlayNetworking.canSend(PanelRequest.TYPE)
                && ClientPlayNetworking.canSend(PanelActionRequest.TYPE);
    }

    /** Requests a page in the current book; redraws and resizes do not open another session. */
    static void open(long bookId, PanelPage requested) {
        if (!supported() || (menuId == bookId && page == requested)) return;
        if (menuId != bookId) revision = 0;
        menuId = bookId;
        page = requested;
        snapshot = null;
        ClientPlayNetworking.send(new PanelRequest(PanelProtocol.PROTOCOL_VERSION, menuId, (byte) requested.ordinal()));
    }

    static boolean accept(PanelPayload payload) {
        // After a page switch, a packet for the previously drawn revision may still be queued.
        if (payload.menuId() != menuId || payload.pageKind() != page || payload.revision() < revision
                || (snapshot == null && payload.revision() == revision)) return false;
        revision = payload.revision();
        snapshot = payload;
        return true;
    }

    /** The last snapshot for a page, or null when the page has not answered yet. */
    static PanelPayload snapshot(PanelPage requested) {
        return snapshot != null && page == requested ? snapshot : null;
    }

    static void send(PanelAction action, String target) {
        if (snapshot == null || !snapshot.ready() || !supported()) return;
        ClientPlayNetworking.send(new PanelActionRequest(PanelProtocol.ACTION_VERSION, menuId, revision,
                ++requestCounter, (byte) action.ordinal(), target == null ? "" : target));
    }

    /** Forgets the session, called when the screen closes. */
    static void close() {
        menuId = 0;
        revision = 0;
        page = null;
        snapshot = null;
    }
}
