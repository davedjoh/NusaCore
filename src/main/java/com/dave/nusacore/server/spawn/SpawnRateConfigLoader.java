package com.dave.nusacore.server.spawn;

import com.dave.nusacore.core.spawn.SpawnRateConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the spawn rate once, when the server starts.
 *
 * <p>The file is optional and fail-open: a missing, unreadable, or malformed file means vanilla spawning. That is the
 * safe direction for a survival server — a typo in a tuning file must not empty the world of mobs, which would be a
 * silent change to food, drops, and every spawn-dependent farm.
 */
public final class SpawnRateConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-spawn.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private SpawnRateConfigLoader() {
    }

    /** Loads the config, or vanilla with a log line explaining why. */
    public static SpawnRateConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.info("Spawn rate is not configured: {} does not exist, so natural spawning is vanilla.",
                    FILE_NAME);
            return SpawnRateConfig.vanilla();
        }
        try {
            SpawnRateConfig config = SpawnRateConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (config.inert()) {
                LOGGER.info("Spawn rate is vanilla: {} sets nothing that changes spawning.", FILE_NAME);
            } else {
                LOGGER.info("Spawn rate is active: global chance {}, per-chunk caps {}.",
                        config.globalChance(), config.maxPerChunk());
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Spawn rate config {} could not be read, so natural spawning is vanilla", FILE_NAME, failure);
            return SpawnRateConfig.vanilla();
        }
    }
}
