package com.dave.nusacore.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/**
 * Registration for the claim menu channels.
 *
 * <p>A breaking snapshot layout gets a new channel as well as a version. Unsupported channels are not sent;
 * version mismatches within a known layout are ignored without adding a disconnect policy.
 */
public final class ClaimMenuProtocol {
    /**
     * The command that opens the menu.
     *
     * <p>It lives here, in the shared network package, because both sides need it: the server registers it, and the
     * client keybind runs it. The keybind deliberately goes through this command rather than a new packet — a new
     * channel would need a protocol bump, and a bump disables the menu for every client that has not updated yet, which
     * is a worse trade than reusing the gate that already exists.
     */
    public static final String MENU_COMMAND = "menu";

    /** Snapshot layout version carried inside every {@link ClaimMenuPayload}. */
    public static final int PROTOCOL_VERSION = 3;
    public static final int ACTION_VERSION = 1;
    /** Sidebar layout version. This changed when Scrip became part of the sidebar snapshot. */
    public static final int SIDEBAR_PROTOCOL_VERSION = 2;

    private ClaimMenuProtocol() { }

    private static boolean registered;

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.playS2C().register(ClaimMenuPayload.TYPE, ClaimMenuPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ClaimHudPayload.TYPE, ClaimHudPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(CloseClaimMenuPayload.TYPE, CloseClaimMenuPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(MenuActionRequest.TYPE, MenuActionRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(MenuActionResultPayload.TYPE, MenuActionResultPayload.CODEC);
    }
}
