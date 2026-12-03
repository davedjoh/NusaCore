package com.dave.nusacore.core.identity;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shape and ambiguity of a NusaID.
 *
 * <p>These assertions matter because an id is read aloud and typed by hand. An alphabet with {@code O} and {@code 0}
 * both in it produces ids that a player cannot reproduce, and the symptom is "my id does not work" with no clue why.
 */
class NusaIdsTest {

    @Test
    void aGeneratedIdHasTheCanonicalShape() {
        String id = NusaIds.generate();
        assertEquals(NusaIds.PRINTED_LENGTH, id.length(), "prefix, two dashes, and twelve symbols");
        assertTrue(id.startsWith("NUSA-"), id);
        assertTrue(NusaIds.isValid(id), id);
    }

    @Test
    void theAlphabetHasNoVisuallyAmbiguousSymbols() {
        String alphabet = NusaIds.ALPHABET;
        assertEquals(32, alphabet.length(), "five bits per symbol");
        for (char forbidden : new char[] {'O', 'I', 'L', 'U'}) {
            assertFalse(alphabet.indexOf(forbidden) >= 0, forbidden + " is ambiguous and must not be a symbol");
        }
        assertEquals(alphabet.length(), new HashSet<>(alphabet.chars().boxed().toList()).size(),
                "every symbol appears once");
    }

    @Test
    void typedIdsAreAcceptedInAnyCaseAndWithoutDashes() {
        String id = NusaIds.generate();
        String bare = NusaIds.normalise(id);
        assertEquals(id, NusaIds.canonical(id));
        assertEquals(id, NusaIds.canonical(id.toLowerCase(java.util.Locale.ROOT)));
        assertEquals(id, NusaIds.canonical(bare));
        assertEquals(id, NusaIds.canonical(" " + id.replace("-", " ") + " "));
    }

    @Test
    void anAmbiguousCharacterIsRefusedRatherThanGuessed() {
        // A typed O must not silently become a 0: that would make two different ids collide.
        assertFalse(NusaIds.isValid("NUSA-OOOO-OOOO"));
        assertFalse(NusaIds.isValid("NUSA-IIII-IIII"));
        assertFalse(NusaIds.isValid("NUSA-LLLL-LLLL"));
    }

    @Test
    void theWrongLengthIsRefused() {
        assertFalse(NusaIds.isValid("NUSA-AAAA-AAA"));
        assertFalse(NusaIds.isValid("NUSA-AAAA-AAAA-AAAA"));
        assertFalse(NusaIds.isValid(""));
        assertFalse(NusaIds.isValid(null));
    }

    @Test
    void generatedIdsDoNotRepeatInAReasonableSample() {
        // Eight symbols is 40 bits: a 20,000-draw collision would mean the generator is not drawing independently.
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < 20_000; index++) {
            String id = NusaIds.generate();
            assertTrue(seen.add(id), "collision after " + index + " draws: " + id);
        }
    }

    @Test
    void formattingRejectsTheWrongNumberOfSymbols() {
        assertThrows(IllegalArgumentException.class, () -> NusaIds.format("ABCD"));
        assertThrows(IllegalArgumentException.class, () -> NusaIds.format("ABCDEFGHIJKLMN"));
    }
}
