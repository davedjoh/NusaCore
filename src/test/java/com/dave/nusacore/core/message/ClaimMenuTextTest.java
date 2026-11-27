package com.dave.nusacore.core.message;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClaimMenuTextTest {
    /** Every key ClaimService and ClaimMenuActions can return to the menu, plus the readiness reasons. */
    private static final List<String> MENU_RESULTS = List.of(
            Messages.NO_PERMISSION, Messages.CLAIM_CREATED, Messages.CLAIM_ALREADY_OWNED, Messages.CLAIM_CHUNK_TAKEN,
            Messages.CLAIM_NOT_CLAIMED, Messages.CLAIM_NOT_OWNER, Messages.CLAIM_REMOVED, Messages.CLAIM_ADMIN_REMOVED,
            Messages.CLAIM_UNCLAIM_ARREARS, Messages.CLAIM_SUSPENDED,
            Messages.CLAIM_STORAGE_UNAVAILABLE, Messages.CLAIM_STORAGE_NOT_READY, Messages.CLAIM_STORAGE_ERROR,
            Messages.CLAIM_TRUST_ADDED, Messages.CLAIM_TRUST_ALREADY, Messages.CLAIM_TRUST_REMOVED,
            Messages.CLAIM_TRUST_NOT_FOUND, Messages.CLAIM_TRUST_SELF, Messages.CLAIM_TRUST_SCOPE,
            Messages.CLAIM_PLAYER_NOT_FOUND, Messages.CLAIM_READY_LOADING, Messages.CLAIM_READY_UNAVAILABLE);

    @Test
    void everyMenuResultHasMenuText() {
        for (String key : MENU_RESULTS) {
            String text = ClaimMenuText.result(key, "Steve").orElseThrow(() -> new AssertionError("no menu text for " + key));
            assertFalse(text.isBlank(), key);
            assertFalse(text.contains("\u2014"), "menu text must not use em dashes: " + key);
            assertNotEquals(MessageText.resolve(key, "Steve"), text, "menu text should not reuse chat English: " + key);
        }
    }

    @Test
    void fillsPlayerName() {
        assertEquals("Pemain bernama Alex tidak ditemukan.",
                ClaimMenuText.result(Messages.CLAIM_PLAYER_NOT_FOUND, "Alex").orElseThrow());
    }

    @Test
    void unknownKeyHasNoText() {
        assertTrue(ClaimMenuText.result("nusacore.unknown").isEmpty());
    }

    @Test
    void dimensionDropsSharedNamespace() {
        assertEquals("overworld", ClaimMenuText.dimension("minecraft:overworld"));
        assertEquals("custom:sky", ClaimMenuText.dimension("custom:sky"));
    }
}
