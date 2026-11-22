package com.dave.nusacore.server.guild;

import com.dave.nusacore.core.guild.GuildConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the guild economy settings once, when the server starts.
 *
 * <p>The file is optional. When it is absent or unreadable the server still starts and every guild command that needs
 * a setting refuses with "not configured"; nothing is guessed. That is deliberate: the guild/quest decision log leaves
 * the price, the refund share, and the member cap open, and an open parameter must not be filled in silently.
 *
 * <p>The read happens on the server-starting thread, before any world is loaded, so it never runs inside a tick.
 */
public final class GuildConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-guild.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private GuildConfigLoader() {
    }

    /** Loads the config, or an unconfigured one with a log line explaining why. */
    public static GuildConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("Guild features are disabled: {} does not exist. Create it with creationPrice and memberCap"
                    + " to enable /guild create. Optional keys: renamePrice, descriptionPrice,"
                    + " disbandRefundPercent.", FILE_NAME);
            return GuildConfig.unconfigured();
        }
        try {
            GuildConfig config = GuildConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.createEnabled()) {
                LOGGER.warn("Guild creation is disabled: {} needs creationPrice and memberCap", FILE_NAME);
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Guild config {} could not be read, so guild features are disabled", FILE_NAME, failure);
            return GuildConfig.unconfigured();
        }
    }
}
