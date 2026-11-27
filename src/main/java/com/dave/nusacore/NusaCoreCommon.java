package com.dave.nusacore;

import com.dave.nusacore.item.ModItems;

import net.fabricmc.api.ModInitializer;

/**
 * Runs on both sides before anything else.
 *
 * <p>Only registration belongs here. A server-only entrypoint would leave the claim wand unregistered on a client, and
 * an item id the client does not know is a broken stack in the inventory rather than a missing texture.
 */
public final class NusaCoreCommon implements ModInitializer {
    @Override
    public void onInitialize() {
        ModItems.install();
        com.dave.nusacore.server.claim.ClaimWandRuntime.install();
    }
}
