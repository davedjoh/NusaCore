package com.dave.nusacore.client;

import com.dave.nusacore.item.ClaimWandData;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The wand's live read-out: corner one, the rectangle the player is aiming at, and what it would cost.
 *
 * <p>The numbers come from the wand's own snapshot, so this is a preview and never a quote. The server recomputes the
 * price when the claim is created, which is the only number that decides anything.
 */
final class ClaimWandHud {
    private static final int WIDTH = 196;
    private static final int HEIGHT = 44;

    private ClaimWandHud() {
    }

    static void install() {
        HudRenderCallback.EVENT.register(ClaimWandHud::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.screen != null || client.options.hideGui) return;
        ItemStack held = client.player.getMainHandItem();
        if (!ClaimWandData.isWand(held)) return;

        int x = (g.guiWidth() - WIDTH) / 2;
        int y = g.guiHeight() - 74;
        g.fill(x, y, x + WIDTH, y + HEIGHT, 0xF0D0D1C9);
        border(g, x, y, WIDTH, HEIGHT, MenuPalette.BORDER);
        g.drawString(client.font, "Tongkat Klaim", x + 6, y + 5, MenuPalette.INK, false);

        var selection = ClaimWandData.selection(held).orElse(null);
        if (selection == null) {
            g.drawString(client.font, "Klik kanan blok untuk titik 1", x + 6, y + 18, MenuPalette.SECONDARY, false);
            g.drawString(client.font, "Shift + klik kanan untuk batal", x + 6, y + 30, MenuPalette.SECONDARY, false);
            return;
        }

        g.drawString(client.font, "Titik 1: " + selection.corner().getX() + ", " + selection.corner().getZ(),
                x + 6, y + 17, MenuPalette.SECONDARY, false);

        if (!(client.hitResult instanceof BlockHitResult hit)) {
            g.drawString(client.font, "Arahkan ke blok untuk titik 2", x + 6, y + 29, MenuPalette.SECONDARY, false);
            return;
        }
        int width = Math.abs(hit.getBlockPos().getX() - selection.corner().getX()) + 1;
        int depth = Math.abs(hit.getBlockPos().getZ() - selection.corner().getZ()) + 1;
        long area = (long) width * depth;
        long chargeable = Math.max(0L, area - Math.max(0L, selection.free()));
        long price = chargeable * Math.max(0L, selection.price());
        String size = width + "×" + depth + " = " + area + " blok";
        String cost = price == 0 ? "gratis" : price + " Scrip";
        int costWidth = client.font.width(cost);
        g.drawString(client.font, size, x + 6, y + 29, MenuPalette.INK, false);
        g.drawString(client.font, cost, x + WIDTH - 6 - costWidth, y + 29,
                price == 0 ? MenuPalette.ACCENT : MenuPalette.DANGER, false);
    }

    private static void border(GuiGraphics g, int x, int y, int width, int height, int colour) {
        g.fill(x, y, x + width, y + 1, colour);
        g.fill(x, y + height - 1, x + width, y + height, colour);
        g.fill(x, y, x + 1, y + height, colour);
        g.fill(x + width - 1, y, x + width, y + height, colour);
    }
}
