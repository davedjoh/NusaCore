package com.dave.nusacore.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/**
 * Registration for the shop channels.
 *
 * <p>A separate channel from the claim menu on purpose: the shop payload describes a list of priced items and one
 * seller's balance, while the claim payload describes one chunk. Merging them would make every chunk change carry
 * prices and every price change carry chunk data, and would force a claim protocol bump for a shop feature.
 */
public final class ShopProtocol {
    /**
     * Snapshot layout version carried inside every {@link ShopPayload}.
     *
     * <p>2 added the bulk-pricing numbers, so the screen can state the rule it is applying instead of hard-coding one.
     */
    public static final int PROTOCOL_VERSION = 3;
    /**
     * Action layout version carried inside every {@link ShopActionRequest}.
     *
     * <p>2 replaced "one item id" with the staging box's list of type-and-amount lines.
     */
    public static final int ACTION_VERSION = 2;
    /** Preview layout version carried inside every {@link ShopPreviewPayload}. */
    public static final int PREVIEW_VERSION = 1;

    private ShopProtocol() { }

    private static boolean registered;

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.playS2C().register(ShopPayload.TYPE, ShopPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ShopActionResultPayload.TYPE, ShopActionResultPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ShopPreviewPayload.TYPE, ShopPreviewPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ShopAdminPayload.TYPE, ShopAdminPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ShopActionRequest.TYPE, ShopActionRequest.CODEC);
        PayloadTypeRegistry.playC2S().register(ShopPreviewRequest.TYPE, ShopPreviewRequest.CODEC);
        PayloadTypeRegistry.playC2S().register(ShopClosePayload.TYPE, ShopClosePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ShopAdminRequest.TYPE, ShopAdminRequest.CODEC);
    }
}
