package com.dave.nusacore.server.quest;

import com.dave.nusacore.core.quest.QuestConfig;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestService;

import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Reads {@code config/nusacore-quests.json} once per server start and applies the definitions it names.
 *
 * <p>The file is optional. When it is absent the server still starts and ships no quests from it; the log names the
 * file. That is the same rule the guild, tax, and shop loaders follow: an open parameter is never filled in silently.
 *
 * <p>The file is authoritative over the entries it names, and only those. Every valid entry is applied through
 * {@link QuestRequest.Create}, whose write is an upsert keyed by the id derived from the entry's {@code key}, so a
 * restart updates the same row instead of adding another one. The loader never deletes: a quest created with
 * {@code /quest create} is untouched, and a quest removed from the file stays in the database. To retire a file quest,
 * remove its entry and then run {@code /quest delete <title>}.
 *
 * <p>An entry that cannot be parsed or validated is disabled on its own with a log line naming it. The remaining
 * entries still load.
 *
 * <p>The read runs after the quest storage load completes, on the quest storage worker rather than the server tick
 * thread, because the first apply needs a ready service.
 */
public final class QuestConfigLoader {
    /** Path relative to the server directory. */
    public static final String FILE_NAME = "config/nusacore-quests.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    /**
     * The actor recorded for a file-authored definition.
     *
     * <p>A create needs an actor but no player is present at startup, and the repository does not use the actor when
     * storing a definition. A fixed name-based id keeps the value honest and reproducible.
     */
    private static final UUID CONFIG_ACTOR = UUID.nameUUIDFromBytes(
            "nusacore-quest-config".getBytes(StandardCharsets.UTF_8));

    private QuestConfigLoader() {
    }

    /** Loads and applies the config, or explains why nothing was applied. */
    public static void load(MinecraftServer server, QuestService service) {
        if (service == null || !service.ready()) {
            LOGGER.warn("Quest config {} was not read because quest storage is not ready", FILE_NAME);
            return;
        }
        Path file = server.getFile(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("No quests are shipped: {} does not exist. Create it with a quests array to add quests.",
                    FILE_NAME);
            return;
        }

        QuestConfig config;
        try {
            config = QuestConfig.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Quest config {} could not be read, so no quests are shipped from it", FILE_NAME, failure);
            return;
        }
        for (String rejected : config.rejected()) {
            LOGGER.warn("Quest config {} disabled {}", FILE_NAME, rejected);
        }
        if (config.quests().isEmpty()) {
            LOGGER.warn("Quest config {} defines no usable quests", FILE_NAME);
            return;
        }

        apply(service, config.quests()).thenAccept(applied ->
                LOGGER.info("Quest config {} applied {} of {} quest(s)", FILE_NAME, applied,
                        config.quests().size()));
    }

    /**
     * Applies every definition and reports how many the repository accepted.
     *
     * <p>Exposed so a test can drive the same path without a {@link MinecraftServer}. A refusal is logged per entry
     * and does not stop the others.
     */
    static CompletableFuture<Integer> apply(QuestService service, List<QuestDefinition> definitions) {
        List<CompletableFuture<Boolean>> applied = new ArrayList<>();
        for (QuestDefinition definition : definitions) {
            applied.add(service.apply(new QuestRequest.Create(CONFIG_ACTOR, definition))
                    .handle((result, failure) -> {
                        if (failure != null || result == null) {
                            LOGGER.warn("Quest config entry '{}' could not be applied", definition.title(), failure);
                            return false;
                        }
                        if (result.status() != QuestResult.Status.DEFINED) {
                            LOGGER.warn("Quest config entry '{}' was not applied: {}",
                                    definition.title(), result.status());
                            return false;
                        }
                        return true;
                    }));
        }
        return CompletableFuture.allOf(applied.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> {
                    int count = 0;
                    for (CompletableFuture<Boolean> result : applied) {
                        if (Boolean.TRUE.equals(result.join())) {
                            count++;
                        }
                    }
                    return count;
                });
    }
}
