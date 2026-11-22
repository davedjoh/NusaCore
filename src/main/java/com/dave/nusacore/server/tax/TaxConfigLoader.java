package com.dave.nusacore.server.tax;

import com.dave.nusacore.core.tax.TaxConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the tax tariffs once, when the server starts.
 *
 * <p>The file is optional. When it is absent or unreadable the server still starts and no invoice is ever issued;
 * nothing is guessed. That is the same rule the guild config follows, and for the same reason: the decision log leaves
 * every price open, and an open parameter must not be filled in silently.
 *
 * <p>The read happens on the server-starting thread, before any world is loaded, so it never runs inside a tick.
 */
public final class TaxConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-tax.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private TaxConfigLoader() {
    }

    /** Loads the config, or an unconfigured one with a log line explaining why. */
    public static TaxConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("Tax collection is disabled: {} does not exist. It needs assetTaxCorePrice,"
                    + " assetTaxBeltPrice, assetTaxFrontierPrice, assetTaxFrontierKm (2 or 3), and clanTaxPrice.",
                    FILE_NAME);
            return TaxConfig.unconfigured();
        }
        try {
            TaxConfig config = TaxConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.complete()) {
                LOGGER.warn("Tax collection is disabled: {} is missing {}", FILE_NAME, config.firstMissingKey());
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Tax config {} could not be read, so tax collection is disabled", FILE_NAME, failure);
            return TaxConfig.unconfigured();
        }
    }
}
