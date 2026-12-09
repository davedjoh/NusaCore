package com.dave.nusacore.core.panel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The player list a picker shows: who is online now, then who was seen most recently.
 *
 * <p>The server decides this order and the client only filters it by what the player types. Keeping the decision here
 * means the two halves cannot disagree: the menu never sorts, and a name that appears twice does so only if this class
 * let it.
 *
 * <p>Online entries come in the order the caller gives them (the caller sorts by name), recent entries keep the
 * storage order (most recent first). An entry is dropped when it is the viewer, or when a previous entry already used
 * its UUID or its name, so a renamed account is not offered twice under two names.
 */
public final class PlayerDirectory {
    /** The most entries the picker may carry. The panel packet is shared with every other page. */
    public static final int MAX_ENTRIES = 24;

    private PlayerDirectory() {
    }

    public static List<PickerEntry> merge(List<PickerEntry> online, List<PickerEntry> recent, UUID viewer, int cap) {
        Objects.requireNonNull(online, "online");
        Objects.requireNonNull(recent, "recent");
        if (cap < 1 || cap > MAX_ENTRIES) throw new IllegalArgumentException("picker cap must be 1.." + MAX_ENTRIES);

        List<PickerEntry> merged = new ArrayList<>(Math.min(cap, online.size() + recent.size()));
        Set<UUID> seenIds = new HashSet<>();
        Set<String> seenNames = new HashSet<>();
        add(online, viewer, cap, merged, seenIds, seenNames);
        add(recent, viewer, cap, merged, seenIds, seenNames);
        return List.copyOf(merged);
    }

    private static void add(List<PickerEntry> source, UUID viewer, int cap, List<PickerEntry> merged,
            Set<UUID> seenIds, Set<String> seenNames) {
        for (PickerEntry entry : source) {
            if (merged.size() >= cap) return;
            if (entry.playerId().equals(viewer)) continue;
            if (!seenIds.add(entry.playerId())) continue;
            if (!seenNames.add(entry.name().toLowerCase(Locale.ROOT))) continue;
            merged.add(entry);
        }
    }
}