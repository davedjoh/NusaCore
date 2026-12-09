package com.dave.nusacore.core.panel;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDirectoryTest {
    private static final UUID VIEWER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static PickerEntry entry(String name, String uuid, boolean online) {
        return new PickerEntry(name, "", UUID.fromString(uuid), online);
    }

    @Test
    void theViewerIsNotOffered() {
        List<PickerEntry> merged = PlayerDirectory.merge(
                List.of(entry("Dave", "00000000-0000-0000-0000-000000000001", true),
                        entry("Budi", "00000000-0000-0000-0000-000000000002", true)),
                List.of(), VIEWER, 24);

        assertEquals(List.of("Budi"), merged.stream().map(PickerEntry::name).toList());
    }

    @Test
    void anAccountIsOfferedOnceByItsIdOrByItsName() {
        List<PickerEntry> merged = PlayerDirectory.merge(
                List.of(entry("Budi", "00000000-0000-0000-0000-000000000002", true)),
                List.of(entry("Budi", "00000000-0000-0000-0000-000000000003", false),
                        entry("budi", "00000000-0000-0000-0000-000000000004", false),
                        entry("Sari", "00000000-0000-0000-0000-000000000005", false)),
                VIEWER, 24);

        assertEquals(List.of("Budi", "Sari"), merged.stream().map(PickerEntry::name).toList());
    }

    @Test
    void onlinePlayersComeBeforeTheRecentlySeen() {
        List<PickerEntry> merged = PlayerDirectory.merge(
                List.of(entry("Andi", "00000000-0000-0000-0000-000000000002", true)),
                List.of(entry("Bella", "00000000-0000-0000-0000-000000000003", false)),
                VIEWER, 24);

        assertEquals(List.of("Andi", "Bella"), merged.stream().map(PickerEntry::name).toList());
        assertTrue(merged.get(0).online());
        assertFalse(merged.get(1).online());
    }

    @Test
    void theCapAppliesAfterDuplicatesAreDropped() {
        List<PickerEntry> merged = PlayerDirectory.merge(
                List.of(entry("Andi", "00000000-0000-0000-0000-000000000002", true),
                        entry("Andi", "00000000-0000-0000-0000-000000000003", true),
                        entry("Bella", "00000000-0000-0000-0000-000000000004", true)),
                List.of(entry("Cici", "00000000-0000-0000-0000-000000000005", false)),
                VIEWER, 2);

        assertEquals(List.of("Andi", "Bella"), merged.stream().map(PickerEntry::name).toList());
    }

    @Test
    void anEmptyDirectoryStaysEmpty() {
        assertTrue(PlayerDirectory.merge(List.of(), List.of(), VIEWER, 24).isEmpty());
    }

    @Test
    void aCapOutsideThePacketBudgetIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> PlayerDirectory.merge(List.of(), List.of(), VIEWER, 0));
        assertThrows(IllegalArgumentException.class, () -> PlayerDirectory.merge(List.of(), List.of(), VIEWER, 25));
    }

    @Test
    void aNullListIsARefusedCallNotAnEmptyOne() {
        assertThrows(NullPointerException.class, () -> PlayerDirectory.merge(null, List.of(), VIEWER, 24));
    }
}