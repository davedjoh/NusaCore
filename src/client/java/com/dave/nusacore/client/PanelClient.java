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
 * <p>One session at a time, because one screen is open at a time. The page's menu id and revision are kept here rather
 * than in the screen, so a page can be re-requested after a resize without the screen having to remember protocol
 * details.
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
                } else {
                    // A page that arrived for a screen that is gone: drop it rather than open a second window.
                    snapshot = null;
                }
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(PanelActionResultPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (EPOCH.get() != receivedEpoch) return;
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

    /** Asks for a page. A page already open is refreshed rather than reopened, so the revision keeps climbing. */
    static void open(PanelPage requested) {
        if (!supported()) return;
        if (page != requested) {
            page = requested;
            revision = 0;
            snapshot = null;
        }
        ClientPlayNetworking.send(new PanelRequest(PanelProtocol.PROTOCOL_VERSION, menuId, revision,
                (byte) requested.ordinal()));
    }

    static void accept(PanelPayload payload) {
        menuId = payload.menuId();
        revision = payload.revision();
        page = payload.pageKind();
        snapshot = payload;
    }

    /** The last snapshot for a page, or null when the page has not answered yet. */
    static PanelPayload snapshot(PanelPage requested) {
        return snapshot != null && page == requested ? snapshot : null;
    }

    static long revision() {
        return revision;
    }

    static void send(PanelAction action, String target) {
        if (!supported() || menuId < 1) return;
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
