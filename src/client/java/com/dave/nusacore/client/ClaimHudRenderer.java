package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimHudState;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.network.ClaimHudPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.atomic.AtomicLong;

import static com.dave.nusacore.client.MenuPalette.*;

/** Two factual lines, hidden until the player toggles O. */
final class ClaimHudRenderer {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("nusacore", "land_chip");
    private static final ClaimHudState STATE = new ClaimHudState();
    private static KeyMapping toggle;
    private static boolean visible;
    private static final AtomicLong EPOCH = new AtomicLong();

    private ClaimHudRenderer() { }

    static void install() {
        toggle = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nusacore.land_chip", GLFW.GLFW_KEY_O,
                new KeyMapping.Category(Identifier.fromNamespaceAndPath("nusacore", "main"))));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) {
                if (client.player != null && client.screen == null) visible = !visible;
            }
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() != handler) return;
            EPOCH.incrementAndGet();
            visible = false;
            STATE.reset();
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            long disconnectedEpoch = EPOCH.incrementAndGet();
            client.execute(() -> {
                if (EPOCH.get() != disconnectedEpoch
                        || client.getConnection() != null && client.getConnection() != handler) return;
                visible = false;
                STATE.reset();
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ClaimHudPayload.TYPE, (payload, context) -> {
            if (!payload.isCurrentProtocol()) return;
            var client = context.client();
            var connection = client.getConnection();
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (receivedEpoch != EPOCH.get() || connection == null || client.getConnection() != connection
                        || !connection.getConnection().isConnected()) return;
                STATE.accept(payload.dimension(), payload.chunkX(), payload.chunkZ(), payload.status(),
                        payload.detail(), payload.ownedClaimCount());
            });
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, ID, ClaimHudRenderer::render);
    }

    private static void render(GuiGraphics g, DeltaTracker tracker) {
        var client = Minecraft.getInstance();
        if (!visible || client.player == null || client.level == null || client.options.hideGui || client.screen != null
                || !STATE.hasAnswer()) return;
        var key = ClaimKeys.at(client.player);
        if (!STATE.describes(ClaimKeys.dimensionOf(client.level), key.chunkX(), key.chunkZ())) return;
        var font = client.font;
        int available = client.getWindow().getGuiScaledWidth() - 24;
        String line1 = font.plainSubstrByWidth(ClaimMenuText.status(STATE.status()), available);
        String line2 = font.plainSubstrByWidth(STATE.detail(), available);
        int width = Math.max(font.width(line1), font.width(line2)) + 12;
        g.fill(4, 4, 4 + width, 32, PANEL);
        g.fill(4, 4, 4 + width, 5, HIGHLIGHT);
        g.fill(4, 31, 4 + width, 32, BORDER);
        g.drawString(font, line1, 10, 9, INK, false);
        g.drawString(font, line2, 10, 20, SECONDARY, false);
    }
}
