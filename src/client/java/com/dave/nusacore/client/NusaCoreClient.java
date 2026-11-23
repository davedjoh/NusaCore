package com.dave.nusacore.client;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;

/** Client lifecycle boundary: the claim menu screen, NusaCore sidebar, and their payload receivers. */
public final class NusaCoreClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClaimMenuClient.install();
        NusaSidebarRenderer.install();
        MenuKeybind.install();
        LoggerFactory.getLogger("nusacore").info("NusaCore client bootstrap initialized");
    }
}
