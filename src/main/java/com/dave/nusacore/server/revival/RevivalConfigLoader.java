package com.dave.nusacore.server.revival;

import com.dave.nusacore.core.revival.RevivalConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the revival fee once, when the server starts.
 *
 * <p>The file is optional. When it is absent or unreadable the server still starts and revival stays free, which is the
 * safe direction: a missing config must never make a player's horse unrecoverable.
 */
public final class RevivalConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-revival.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private RevivalConfigLoader() {
    }

    /** Loads the config, or a free one with a log line explaining why. */
    public static RevivalConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.info("Revival fee is not configured: {} does not exist, so reviving a horse is free.",
                    FILE_NAME);
            return RevivalConfig.unconfigured();
        }
        try {
            RevivalConfig config = RevivalConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.complete()) {
                LOGGER.info("Revival fee is not configured: {} has no revivalPrice, so reviving is free.",
                        FILE_NAME);
            } else {
                LOGGER.info("Revival fee is active: {} Scrip per horse.", config.revivalPrice().orElse(0L));
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Revival config {} could not be read, so reviving is free", FILE_NAME, failure);
            return RevivalConfig.unconfigured();
        }
    }
}
