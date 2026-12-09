package com.dave.nusacore.core.panel;

import java.util.Objects;
import java.util.UUID;

/**
 * One player the picker may offer: a name to fill in, the id that name belongs to, and whether they are on now.
 *
 * <p>The name is what a guild invite or a trust entry is keyed by today, so it is the field a picker writes. The
 * NusaID may be empty when a join's identity has not landed yet; the picker shows that honestly rather than inventing
 * an id.
 *
 * <p>This lives in {@code core} without a single Minecraft import so the ordering rules below can be tested as rules,
 * not through a menu.
 */
public record PickerEntry(String name, String nusaId, UUID playerId, boolean online) {
    public static final int MAX_NAME = 32;
    public static final int MAX_NUSAID = 32;

    public PickerEntry {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(nusaId, "nusaId");
        Objects.requireNonNull(playerId, "playerId");
        if (name.isEmpty() || name.length() > MAX_NAME) throw new IllegalArgumentException("Bad picker name");
        if (nusaId.length() > MAX_NUSAID) throw new IllegalArgumentException("Bad picker NusaID");
    }
}