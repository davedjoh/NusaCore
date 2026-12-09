package com.dave.nusacore.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/**
 * Registration for the /menu panel channel: claims, guild, quests, contracts, tax, and profile pages.
 *
 * <p>Kept apart from the claim channel because a page describes something other than one chunk, and apart from the
 * shop because a shop screen is opened by a keeper rather than by the menu.
 */
public final class PanelProtocol {
    /** Snapshot layout version carried inside every {@link PanelPayload}. Bumped when a quest row gained its hint. */
    public static final int PROTOCOL_VERSION = 5;
    /** Action layout version carried inside every {@link PanelActionRequest}. */
    public static final int ACTION_VERSION = 1;

    private PanelProtocol() { }

    private static boolean registered;

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.playS2C().register(PanelPayload.TYPE, PanelPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PanelActionResultPayload.TYPE, PanelActionResultPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(PanelRequest.TYPE, PanelRequest.CODEC);
        PayloadTypeRegistry.playC2S().register(PanelActionRequest.TYPE, PanelActionRequest.CODEC);
    }
}
