package com.dave.nusacore.client;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;

/** Client lifecycle boundary: the claim menu screen, the land chip, and the payload receivers they need. */
public final class NusaCoreClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClaimMenuClient.install();
        ClaimHudRenderer.install();
        LoggerFactory.getLogger("nusacore").info("NusaCore client bootstrap initialized");
    }
}