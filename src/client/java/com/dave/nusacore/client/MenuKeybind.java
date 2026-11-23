package com.dave.nusacore.client;

import com.dave.nusacore.network.ClaimMenuProtocol;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;

import org.lwjgl.glfw.GLFW;

/**
 * Opens the claim menu with a key instead of a typed command.
 *
 * <p>It runs {@code /menu} rather than sending a new packet, and that is deliberate. The menu already has one entry
 * point with the permission gate, the reopen throttle, and the "client can receive snapshots" check behind it; a second
 * entry point would have to repeat all three and could drift from the first. A new packet would also need a protocol
 * bump, and a bump disables the menu for every client that has not updated yet.
 *
 * <p>The key is ignored while a screen is open, so it cannot fire from chat or from the menu itself, and it does nothing
 * when the server has not registered the menu channels — that check is what stops a player on a server without NusaCore
 * from getting an "unknown command" line in chat for pressing a key.
 */
final class MenuKeybind {
    private static KeyMapping open;

    private MenuKeybind() {
    }

    static void install() {
        open = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nusacore.menu", GLFW.GLFW_KEY_K,
                "key.categories.nusacore.main"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.consumeClick()) {
                if (client.player == null || client.screen != null) {
                    continue;
                }
                if (!ClaimMenuClient.canSendActions()) {
                    continue;
                }
                client.player.connection.sendCommand(ClaimMenuProtocol.MENU_COMMAND);
            }
        });
    }
}
