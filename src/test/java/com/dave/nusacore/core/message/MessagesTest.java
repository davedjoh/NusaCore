package com.dave.nusacore.core.message;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MessagesTest {
    @Test
    void everyDeclaredKeyHasText() {
        for (String key : MessageText.keys()) {
            assertNotEquals(key, MessageText.resolve(key), "missing text for " + key);
        }
        assertTrue(MessageText.keys().contains(Messages.LOBBY_SUCCESS));
        assertTrue(MessageText.keys().contains(Messages.NO_PERMISSION));
    }

    @Test
    void everyMessageConstantIsMapped() throws Exception {
        for (java.lang.reflect.Field field : Messages.class.getDeclaredFields()) {
            if (field.getType() != String.class) {
                continue;
            }
            String key = (String) field.get(null);
            assertNotEquals(key, MessageText.resolve(key),
                    "Messages." + field.getName() + " has no text in MessageText");
        }
    }

    @Test
    void claimTextUsesThePlaceholdersTheServiceSupplies() {
        assertEquals("This chunk is claimed by " + "abc.",
                MessageText.resolve(Messages.CLAIM_OWNED, "abc"));
        assertEquals("Could not find a player named Notch.",
                MessageText.resolve(Messages.CLAIM_PLAYER_NOT_FOUND, "Notch"));
        assertEquals("Trusted here: a, b", MessageText.resolve(Messages.CLAIM_OWNED_TRUSTED, "a, b"));

        for (String key : new String[] {Messages.CLAIM_CREATED, Messages.CLAIM_ALREADY_OWNED,
                Messages.CLAIM_CHUNK_TAKEN, Messages.CLAIM_NOT_CLAIMED, Messages.CLAIM_NOT_OWNER,
                Messages.CLAIM_REMOVED, Messages.CLAIM_ADMIN_CREATED, Messages.CLAIM_ADMIN_REMOVED,
                Messages.CLAIM_TRUST_ADDED, Messages.CLAIM_TRUST_ALREADY, Messages.CLAIM_TRUST_REMOVED,
                Messages.CLAIM_TRUST_NOT_FOUND, Messages.CLAIM_TRUST_SELF, Messages.CLAIM_TRUST_SCOPE,
                Messages.CLAIM_STORAGE_UNAVAILABLE, Messages.CLAIM_STORAGE_NOT_READY,
                Messages.CLAIM_STORAGE_ERROR, Messages.CLAIM_READY_LOADING, Messages.CLAIM_READY_UNAVAILABLE,
                Messages.CLAIM_READY_READY, Messages.CLAIM_OWNED_NONE}) {
            String text = MessageText.resolve(key);
            assertFalse(text.contains("%s"), "no placeholder is supplied for " + key + ": " + text);
        }
    }

    @Test
    void lobbyTextIsPlayerFacingAndAsciiOnly() {
        String success = MessageText.resolve(Messages.LOBBY_SUCCESS);
        String noOverworld = MessageText.resolve(Messages.LOBBY_NO_OVERWORLD);
        String noSafe = MessageText.resolve(Messages.LOBBY_NO_SAFE_DESTINATION);
        String denied = MessageText.resolve(Messages.NO_PERMISSION);

        for (String text : new String[] {success, noOverworld, noSafe, denied}) {
            assertFalse(text.contains("\u2014"), "messages must not use em dashes");
            assertTrue(text.chars().allMatch(c -> c < 128), "messages stay plain ASCII so every client renders them");
            assertFalse(text.isBlank());
        }
        assertTrue(noOverworld.contains("not teleported"));
        assertTrue(noSafe.contains("not teleported"));
    }

    @Test
    void componentsCarryTheSameTextAsTheMapping() {
        assertEquals(MessageText.resolve(Messages.LOBBY_SUCCESS), Messages.lobbySuccess().getString());
        assertEquals(MessageText.resolve(Messages.LOBBY_NO_OVERWORLD), Messages.lobbyNoOverworld().getString());
        assertEquals(MessageText.resolve(Messages.LOBBY_NO_SAFE_DESTINATION), Messages.lobbyNoSafeDestination().getString());
        assertEquals(MessageText.resolve(Messages.NO_PERMISSION), Messages.noPermission().getString());
        assertEquals(MessageText.resolve(Messages.PLAYERS_ONLY), Messages.playersOnly().getString());
    }
}
