package com.dave.nusacore.server.horse;

import com.dave.nusacore.core.horse.HorseCapConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the horse cap once, when the server starts.
 *
 * <p>The file is optional. When it is absent or unreadable the server still starts and no cap is enforced, which is the
 * safe direction: a missing config must never stop a player from taming a horse.
 */
public final class HorseCapConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-horses.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private HorseCapConfigLoader() {
    }

    /** Loads the config, or an uncapped one with a log line explaining why. */
    public static HorseCapConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.info("Horse cap is not configured: {} does not exist, so a player may own any number of horses.",
                    FILE_NAME);
            return HorseCapConfig.unconfigured();
        }
        try {
            HorseCapConfig config = HorseCapConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.complete()) {
                LOGGER.info("Horse cap is not configured: {} has no maxHorses, so no cap is enforced.", FILE_NAME);
            } else {
                LOGGER.info("Horse cap is active: {} horse(s) per player.", config.maxHorses().orElse(0));
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Horse cap config {} could not be read, so no cap is enforced", FILE_NAME, failure);
            return HorseCapConfig.unconfigured();
        }
    }
}
