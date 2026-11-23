package com.dave.nusacore.server.transport;

import com.dave.nusacore.core.transport.TransportConfig;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the transport licence settings once, when the server starts.
 *
 * <p>The file is optional. When it is absent or unreadable the server still starts and {@code /transport register}
 * refuses with "not configured"; nothing is guessed. That is the same rule the guild and tax configs follow, and for the
 * same reason: GQ-066 fixes the amount as a fixed price but not the number.
 */
public final class TransportConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-transport.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private TransportConfigLoader() {
    }

    /** Loads the config, or an unconfigured one with a log line explaining why. */
    public static TransportConfig load(MinecraftServer server) {
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("Transport licences are disabled: {} does not exist. It needs licensePrice, and may set"
                    + " maxPerPlayer.", FILE_NAME);
            return TransportConfig.unconfigured();
        }
        try {
            TransportConfig config = TransportConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!config.complete()) {
                LOGGER.warn("Transport licences are disabled: {} is missing {}", FILE_NAME, config.firstMissingKey());
            }
            return config;
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Transport config {} could not be read, so licences are disabled", FILE_NAME, failure);
            return TransportConfig.unconfigured();
        }
    }
}
