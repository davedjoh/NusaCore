package com.dave.nusacore.core.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The quest definitions a server ships with, read from {@code config/nusacore-quests.json}.
 *
 * <p>This is a second way to author a quest, not a second kind of quest. GQ-005 keeps quest creation with the
 * administrator; a file the administrator edits is still administrator-authored data, and it needs no rebuild.
 *
 * <p>Each entry carries a {@code key}. The key, not the title, is the entry's identity: the quest id is derived from it,
 * so editing a title, target, or reward updates the stored quest while its progress survives, and a restart cannot
 * create a duplicate. Changing the key is a new quest.
 *
 * <p>An entry that cannot be read is disabled on its own and reported in {@link #rejected()}. One bad entry never
 * prevents the rest from loading, and never stops the server.
 *
 * @param quests the entries that parsed and validated
 * @param rejected one line per entry that was disabled, naming the entry and the reason
 */
public record QuestConfig(List<QuestDefinition> quests, List<String> rejected) {

    /** The longest key accepted, enough for a readable slug. */
    public static final int MAX_KEY = 64;

    /** The prefix mixed into a key to produce a stable quest id. */
    private static final String ID_PREFIX = "nusacore-quest-definition:";

    public QuestConfig {
        quests = List.copyOf(quests);
        rejected = List.copyOf(rejected);
    }

    /** Nothing defined and nothing rejected. */
    public static QuestConfig empty() {
        return new QuestConfig(List.of(), List.of());
    }

    /**
     * The stable quest id for one config key.
     *
     * <p>A name-based UUID is used instead of a random one so the same entry always addresses the same stored quest.
     * That is what makes applying the file on every start an update rather than a duplicate.
     */
    public static UUID definitionId(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("a quest config key is required");
        }
        return UUID.nameUUIDFromBytes((ID_PREFIX + key).getBytes(StandardCharsets.UTF_8));
    }

    /** Parses a config body, timestamping every accepted definition with the current instant. */
    public static QuestConfig parse(String json) {
        return parse(json, Instant.now());
    }

    /** Parses a config body with a fixed creation instant, which is what a test needs to compare definitions. */
    public static QuestConfig parse(String json, Instant createdAt) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException invalid) {
            return new QuestConfig(List.of(), List.of("the file is not valid JSON: " + message(invalid)));
        }
        if (!root.isJsonObject()) {
            return new QuestConfig(List.of(), List.of("the file must contain a JSON object"));
        }
        JsonElement entries = root.getAsJsonObject().get("quests");
        if (entries == null || !entries.isJsonArray()) {
            return new QuestConfig(List.of(), List.of("the file has no quests array"));
        }

        List<QuestDefinition> quests = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        JsonArray array = entries.getAsJsonArray();
        for (int index = 0; index < array.size(); index++) {
            JsonElement element = array.get(index);
            String label = label(index, element);
            try {
                quests.add(parseEntry(element, keys, createdAt));
            } catch (RuntimeException invalid) {
                rejected.add(label + ": " + message(invalid));
            }
        }
        return new QuestConfig(quests, rejected);
    }

    private static QuestDefinition parseEntry(JsonElement element, Set<String> keys, Instant createdAt) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("an entry must be a JSON object");
        }
        JsonObject entry = element.getAsJsonObject();
        String key = requiredString(entry, "key");
        if (key.length() > MAX_KEY || !key.matches("[a-z0-9][a-z0-9_-]*")) {
            throw new IllegalArgumentException("key must be 1 to " + MAX_KEY
                    + " lower-case letters, digits, underscores, or dashes");
        }
        if (keys.contains(key)) {
            throw new IllegalArgumentException("duplicate key " + key);
        }

        QuestScope scope = enumValue(QuestScope.class, requiredString(entry, "scope"));
        String title = requiredString(entry, "title");
        JsonObject objectiveObject = requiredObject(entry, "objective");
        QuestObjectiveKind kind = enumValue(QuestObjectiveKind.class, requiredString(objectiveObject, "kind"));
        String subject = optionalString(objectiveObject, "subject", "");
        QuestObjective objective = subject.isEmpty()
                ? QuestObjective.any(kind)
                : new QuestObjective(kind, subject);
        long target = requiredLong(entry, "target");
        QuestReward reward = reward(entry.get("reward"));
        long minContribution = optionalLong(entry, "minContribution", 0);
        boolean active = optionalBoolean(entry, "active", true);
        boolean daily = optionalBoolean(entry, "daily", false);

        QuestDefinition definition = new QuestDefinition(definitionId(key), scope, title, objective, target, reward,
                minContribution, active, daily, createdAt);
        QuestRules.validate(definition);
        keys.add(key);
        return definition;
    }

    private static QuestReward reward(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return QuestReward.none();
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("reward must be a JSON object");
        }
        JsonObject object = element.getAsJsonObject();
        long points = optionalLong(object, "points", 0);
        long scrip = optionalLong(object, "scrip", 0);
        boolean shareItems = optionalBoolean(object, "shareItems", false);
        return new QuestReward(points, scrip, items(object.get("items")), shareItems);
    }

    private static List<QuestItemReward> items(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return List.of();
        }
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException("reward.items must be an array");
        }
        List<QuestItemReward> items = new ArrayList<>();
        for (JsonElement itemElement : element.getAsJsonArray()) {
            if (!itemElement.isJsonObject()) {
                throw new IllegalArgumentException("each reward item must be an object");
            }
            JsonObject item = itemElement.getAsJsonObject();
            String itemId = requiredString(item, "item");
            long count = requiredLong(item, "count");
            if (count < 1 || count > QuestItemReward.MAX_COUNT) {
                throw new IllegalArgumentException("item count must be between 1 and "
                        + QuestItemReward.MAX_COUNT);
            }
            items.add(new QuestItemReward(itemId, (int) count));
        }
        return items;
    }

    private static JsonObject requiredObject(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("missing object field " + name);
        }
        return element.getAsJsonObject();
    }

    private static String requiredString(JsonObject object, String name) {
        String value = optionalString(object, name, null);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("missing text field " + name);
        }
        return value;
    }

    private static String optionalString(JsonObject object, String name, String fallback) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("field " + name + " must be text");
        }
        return element.getAsString().trim();
    }

    private static long requiredLong(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing number field " + name);
        }
        return wholeNumber(element, name);
    }

    private static long optionalLong(JsonObject object, String name, long fallback) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        return wholeNumber(element, name);
    }

    private static long wholeNumber(JsonElement element, String name) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("field " + name + " must be a whole number");
        }
        try {
            return Long.parseLong(element.getAsString());
        } catch (NumberFormatException notWhole) {
            throw new IllegalArgumentException("field " + name + " must be a whole number");
        }
    }

    private static boolean optionalBoolean(JsonObject object, String name, boolean fallback) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("field " + name + " must be true or false");
        }
        return element.getAsBoolean();
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String text) {
        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("unknown " + type.getSimpleName() + " " + text);
        }
    }

    private static String label(int index, JsonElement element) {
        String position = "entry " + (index + 1);
        if (element != null && element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            String key = primitiveText(object.get("key"));
            if (key != null && !key.isBlank()) {
                return position + " key '" + key.trim() + "'";
            }
            String title = primitiveText(object.get("title"));
            if (title != null && !title.isBlank()) {
                return position + " title '" + title.trim() + "'";
            }
        }
        return position;
    }

    private static String primitiveText(JsonElement element) {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return null;
        }
        try {
            return element.getAsString();
        } catch (RuntimeException notText) {
            return null;
        }
    }

    private static String message(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }
}
