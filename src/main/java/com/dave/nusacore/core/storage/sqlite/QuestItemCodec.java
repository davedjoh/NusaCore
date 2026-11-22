package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.quest.QuestItemReward;

import java.util.ArrayList;
import java.util.List;

/**
 * Encodes a quest's item list into one text column and back.
 *
 * <p>The form is {@code id=count,id=count}. A resource location cannot contain {@code =} or {@code ,}, so the encoding
 * is unambiguous without escaping. A single text column keeps the definition readable in one row and avoids a join for
 * something that is only ever read whole.
 */
final class QuestItemCodec {
    private static final String ENTRY = "=";
    private static final String SEPARATOR = ",";

    private QuestItemCodec() {
    }

    /** Encodes a list; an empty list becomes the empty string. */
    static String encode(List<QuestItemReward> items) {
        if (items.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (QuestItemReward item : items) {
            if (text.length() > 0) {
                text.append(SEPARATOR);
            }
            text.append(item.itemId()).append(ENTRY).append(item.count());
        }
        return text.toString();
    }

    /**
     * Decodes a stored list.
     *
     * @throws IllegalArgumentException when the text is malformed, so a corrupt row is reported rather than guessed at
     */
    static List<QuestItemReward> decode(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<QuestItemReward> items = new ArrayList<>();
        for (String entry : text.split(SEPARATOR, -1)) {
            int separator = entry.indexOf(ENTRY);
            if (separator < 1 || separator == entry.length() - 1) {
                throw new IllegalArgumentException("malformed quest item entry: " + entry);
            }
            String itemId = entry.substring(0, separator);
            int count;
            try {
                count = Integer.parseInt(entry.substring(separator + 1));
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException("malformed quest item count: " + entry);
            }
            items.add(new QuestItemReward(itemId, count));
        }
        return List.copyOf(items);
    }
}