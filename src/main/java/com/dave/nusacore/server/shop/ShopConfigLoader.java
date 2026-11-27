package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.shop.ShopConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the shop prices and bulk parameters once, when the server starts.
 *
 * <p>The file is optional. When it is absent or unreadable the server still starts and the shop buys nothing; no price
 * is guessed. That is the same rule the tax and guild configs follow, and for the same reason: GQ-074 settles one set
 * of values but leaves the item prices to the server owner, and an open parameter must not be filled in silently.
 *
 * <p>The read happens on the server-starting thread, before any world is loaded, so it never runs inside a tick.
 */
public final class ShopConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-shop.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private ShopConfigLoader() {
    }

    /** Loads the config, or an unconfigured one with a log line explaining why. */
    public static ShopConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("The shop is disabled: {} does not exist. It needs bulkThreshold, bulkDropPercentPerUnit,"
                    + " bulkFloorPercent, bulkRecoveryPercentPerHour, and a prices object.",
                    FILE_NAME);
            return ShopConfig.unconfigured();
        }
        try {
            ShopConfig config = ShopConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.complete()) {
                LOGGER.warn("The shop is disabled: {} is missing {}", FILE_NAME, config.firstMissingKey());
            } else {
                var catalog = config.catalog().get();
                if (catalog.buysEverything()) {
                    LOGGER.info("Shop is active: {} item(s) priced by name, and everything else at {} Scrip;"
                                    + " bulk threshold {} units",
                            catalog.size(), catalog.defaultPrice(), config.pricing().get().threshold());
                } else {
                    LOGGER.info("Shop is active: {} item(s) priced, bulk threshold {} units",
                            catalog.size(), config.pricing().get().threshold());
                }
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Shop config {} could not be read, so the shop is disabled", FILE_NAME, failure);
            return ShopConfig.unconfigured();
        }
    }
}
