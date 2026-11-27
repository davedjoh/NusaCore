package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the claim allowance once, when the server starts.
 *
 * <p>The direction here is the opposite of the revival fee's. A missing horse fee falls back to free, because a player
 * must never lose a horse to a config mistake. A missing claim price refuses claiming, because falling back to free
 * would hand out unlimited land for nothing.
 */
public final class ClaimConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-claim.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private ClaimConfigLoader() {
    }

    /** Loads the config, or an unconfigured one with a log line explaining why. */
    public static ClaimConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.info("Claiming is disabled: {} does not exist, so no player may claim land.", FILE_NAME);
            return ClaimConfig.unconfigured();
        }
        try {
            ClaimConfig config = ClaimConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.complete()) {
                LOGGER.info("Claiming is disabled: {} must set both freeBlocks and pricePerBlock.", FILE_NAME);
            } else {
                var allowance = config.allowance().orElseThrow();
                LOGGER.info("Claim allowance is active: {} free block(s) per player, {} Scrip per block after that.",
                        allowance.freeBlocks(), allowance.pricePerBlock());
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Claim config {} could not be read, so no player may claim land", FILE_NAME, failure);
            return ClaimConfig.unconfigured();
        }
    }
}
