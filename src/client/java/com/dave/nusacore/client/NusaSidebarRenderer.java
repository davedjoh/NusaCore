package com.dave.nusacore.client;

import com.dave.nusacore.core.claim.ClaimHudState;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.network.ClaimHudPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.atomic.AtomicLong;

import static com.dave.nusacore.client.MenuPalette.*;

/**
 * The NusaCore sidebar: a compact, factual HUD surface for data the server already knows.
 *
 * <p>The sidebar deliberately does not invent profile level, rank, guild, or quest values. The wallet and land values
 * come from the server snapshot. The O key is a local visibility toggle; it never changes server state.
 */
final class NusaSidebarRenderer {
    private static final ClaimHudState STATE = new ClaimHudState();
    private static KeyMapping toggle;
    private static boolean visible = true;
    private static final AtomicLong EPOCH = new AtomicLong();

    private NusaSidebarRenderer() { }

    static void install() {
        toggle = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nusacore.sidebar", GLFW.GLFW_KEY_O,
                "key.categories.nusacore.main"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) {
                if (client.player != null && client.screen == null) visible = !visible;
            }
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (client.getConnection() != handler) return;
            EPOCH.incrementAndGet();
            visible = true;
            STATE.reset();
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            long disconnectedEpoch = EPOCH.incrementAndGet();
            client.execute(() -> {
                if (EPOCH.get() != disconnectedEpoch
                        || client.getConnection() != null && client.getConnection() != handler) return;
                visible = true;
                STATE.reset();
            });
        });
        ClientPlayNetworking.registerGlobalReceiver(ClaimHudPayload.TYPE, (payload, context) -> {
            if (!payload.isCurrentProtocol()) return;
            var client = context.client();
            var connection = context.player().connection;
            long receivedEpoch = EPOCH.get();
            client.execute(() -> {
                if (receivedEpoch != EPOCH.get() || connection == null || client.getConnection() != connection
                        || !connection.getConnection().isConnected()) return;
                if (payload.isCleared()) {
                    STATE.reset();
                    return;
                }
                STATE.accept(payload.dimension(), payload.chunkX(), payload.chunkZ(), payload.status(),
                        payload.detail(), payload.ownedClaimCount(), payload.currencyState(), payload.scripBalance());
            });
        });
        HudRenderCallback.EVENT.register(NusaSidebarRenderer::render);
    }

    private static void render(GuiGraphics g, net.minecraft.client.DeltaTracker ignored) {
        var client = Minecraft.getInstance();
        if (!visible || client.player == null || client.level == null || client.options.hideGui || client.screen != null
                || !STATE.hasAnswer()
                || STATE.status() == ClaimMenuView.Status.UNKNOWN && STATE.detail().isEmpty()) return;
        var key = ClaimKeys.at(client.player);
        boolean currentChunk = STATE.describes(ClaimKeys.dimensionOf(client.level), key.chunkX(), key.chunkZ());
        Font font = client.font;
        int screenWidth = g.guiWidth();
        int screenHeight = g.guiHeight();
        int width = Math.min(182, Math.max(136, screenWidth / 3));
        int margin = 5;
        if (screenWidth < width + margin * 2) return;
        int x = screenWidth - width - margin;
        int y = margin;
        boolean showCurrency = STATE.currencyState() != CurrencyHudState.HIDDEN;
        int fullHeight = showCurrency ? 172 : 126;
        int compactHeight = showCurrency ? 156 : 116;
        boolean compact = screenHeight < fullHeight + margin * 2;
        int height = compact ? compactHeight : fullHeight;
        if (screenHeight < height + margin * 2) return;
        int innerLeft = x + 4;
        int innerWidth = width - 8;

        // Solid pixel surfaces match the Vanilla+ menu and keep the sidebar readable over any world background.
        g.fill(x, y, x + width, y + height, BORDER);
        g.fill(x + 2, y + 2, x + width - 2, y + height - 2, PANEL);
        g.fill(innerLeft, y + 4, innerLeft + innerWidth, y + 21, ACCENT);
        g.fill(innerLeft, y + 21, innerLeft + innerWidth, y + 22, HIGHLIGHT);
        g.drawString(font, fit(font, ClaimMenuText.TITLE, innerWidth - 12), innerLeft + 6, y + 8, ACCENT_TEXT, false);

        int profileY = y + (compact ? 23 : 26);
        int playerY = y + (compact ? 39 : 45);
        section(g, font, innerLeft, profileY, innerWidth, ClaimMenuText.SIDEBAR_PROFILE);
        field(g, font, innerLeft + 6, playerY, innerWidth - 12, ClaimMenuText.SIDEBAR_PLAYER,
                client.player.getName().getString(), INK);
        int landY;
        if (showCurrency) {
            currencyRow(g, font, innerLeft + 6, y + (compact ? 53 : 61), innerWidth - 12);
            landY = y + (compact ? 81 : 95);
        } else {
            landY = y + (compact ? 57 : 63);
        }

        section(g, font, innerLeft, landY, innerWidth, ClaimMenuText.SIDEBAR_LAND);
        if (!currentChunk) {
            field(g, font, innerLeft + 6, landY + 19, innerWidth - 12, ClaimMenuText.SIDEBAR_STATUS,
                    ClaimMenuText.HUD_WAITING, SECONDARY);
            field(g, font, innerLeft + 6, landY + 35, innerWidth - 12, ClaimMenuText.SIDEBAR_DETAIL,
                    ClaimMenuText.SIDEBAR_WAITING, SECONDARY);
        } else {
            String status = ClaimMenuText.status(STATE.status());
            int statusColor = statusColor(STATE.status());
            field(g, font, innerLeft + 6, landY + 19, innerWidth - 12, ClaimMenuText.SIDEBAR_STATUS, status, statusColor);
            field(g, font, innerLeft + 6, landY + 35, innerWidth - 12, ClaimMenuText.SIDEBAR_DETAIL,
                    STATE.detail(), SECONDARY);
        }
        boolean landReady = currentChunk && STATE.status() != ClaimMenuView.Status.UNKNOWN;
        if (landReady) {
            field(g, font, innerLeft + 6, landY + 51, innerWidth - 12, ClaimMenuText.SIDEBAR_CLAIMS,
                    ClaimMenuText.claimSlot(STATE.ownedClaimCount(), 1), INK);
        }
    }

    private static void currencyRow(GuiGraphics g, Font font, int x, int y, int width) {
        g.drawString(font, fit(font, ClaimMenuText.SIDEBAR_BALANCE, width), x, y, SECONDARY, false);
        String balance = switch (STATE.currencyState()) {
            case READY -> Long.toString(STATE.scripBalance());
            case LOADING -> ClaimMenuText.SIDEBAR_CURRENCY_LOADING;
            case UNAVAILABLE -> ClaimMenuText.SIDEBAR_CURRENCY_UNAVAILABLE;
            case HIDDEN -> "";
        };
        int available = Math.max(1, width);
        String drawn = font.width(balance) <= available ? balance : ClaimMenuText.SIDEBAR_CURRENCY_TOO_WIDE;
        g.drawString(font, fit(font, drawn, available), x, y + font.lineHeight + 1,
                STATE.currencyState() == CurrencyHudState.READY && drawn.equals(balance) ? INK : SECONDARY, false);
    }

    private static void section(GuiGraphics g, Font font, int x, int y, int width, String text) {
        g.fill(x, y, x + width, y + 14, INSET);
        g.fill(x, y, x + width, y + 2, HIGHLIGHT);
        g.drawString(font, fit(font, text, width - 8), x + 4, y + 4, INK, false);
    }

    private static void field(GuiGraphics g, Font font, int x, int y, int width, String label, String value,
            int valueColor) {
        String prefix = label + ": ";
        g.drawString(font, fit(font, prefix, width), x, y, SECONDARY, false);
        int prefixWidth = Math.min(font.width(prefix), width);
        if (prefixWidth < width) {
            g.drawString(font, fit(font, value == null ? "" : value, width - prefixWidth), x + prefixWidth, y,
                    valueColor, false);
        }
    }

    private static String fit(Font font, String text, int width) {
        return font.plainSubstrByWidth(text == null ? "" : text, Math.max(1, width));
    }

    private static int statusColor(ClaimMenuView.Status status) {
        return switch (status) {
            case OWN -> INK;
            case OTHER -> DANGER;
            case ADMIN -> INK;
            case UNKNOWN, WILDERNESS -> SECONDARY;
        };
    }
}
