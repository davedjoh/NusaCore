package com.dave.nusacore.client;

import com.dave.nusacore.network.ShopAdminPayload;
import com.dave.nusacore.network.ShopAdminRequest;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

final class ShopAdminClient {
    private ShopAdminClient() { }

    static void install() {
        ClientPlayNetworking.registerGlobalReceiver(ShopAdminPayload.TYPE, (payload, context) -> {
            var game = context.client();
            var connection = game.getConnection();
            game.execute(() -> {
                if (connection == null || game.getConnection() != connection || !connection.getConnection().isConnected()) {
                    return;
                }
                if (payload.result() == ShopAdminPayload.Result.OPEN) {
                    game.setScreen(new ShopAdminScreen(payload));
                } else if (game.screen instanceof ShopAdminScreen screen && screen.menuId() == payload.menuId()) {
                    screen.accept(payload);
                }
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, game) -> game.execute(() -> {
            if (game.screen instanceof ShopAdminScreen screen && screen.sameConnection(handler)) screen.onClose();
        }));
    }

    static boolean send(ShopAdminRequest request) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null || !connection.getConnection().isConnected()
                || !ClientPlayNetworking.canSend(ShopAdminRequest.TYPE)) {
            return false;
        }
        ClientPlayNetworking.send(request);
        return true;
    }
}
