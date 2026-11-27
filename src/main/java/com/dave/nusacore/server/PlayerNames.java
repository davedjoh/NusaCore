package com.dave.nusacore.server;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * The name a player is known by, resolved without touching the disk or the network.
 *
 * <p>Order: the online player, then the server's in-memory profile cache, then the raw id. A missing name is therefore
 * never a reason to block the server thread, and a UUID is shown only when nothing better is cached — the same rule the
 * menu follows.
 */
public final class PlayerNames {
    private PlayerNames() { }

    public static String of(MinecraftServer server, UUID id) {
        if (id == null) return "";
        if (server == null) return id.toString();
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getName().getString();
        var cache = server.getProfileCache();
        return cache == null ? id.toString() : cache.get(id).map(profile -> profile.getName()).orElse(id.toString());
    }
}
