package com.dave.nusacore.network;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The wire contract of the shop screen's readiness byte, and the one sentence that sends a player to the keeper.
 *
 * <p>The screen decides from this one number whether a row may be sold, so two states that share a value would let a
 * player sell while the screen says they may not, or the reverse. Nothing else checks that, because the values are
 * plain bytes and the codec copies them without looking.
 */
class ShopPayloadTest {
    @Test
    void everyReadinessStateHasItsOwnByte() throws Exception {
        Map<Byte, String> seen = new LinkedHashMap<>();
        for (Field field : ShopPayload.class.getDeclaredFields()) {
            if (field.getType() != byte.class || !Modifier.isStatic(field.getModifiers())) continue;
            byte value = field.getByte(null);
            String previous = seen.put(value, field.getName());
            assertNull(previous, field.getName() + " reuses " + value + " from " + previous);
        }
        assertTrue(seen.containsValue("READY"));
        assertTrue(seen.containsValue("NOT_CONFIGURED"));
    }

    @Test
    void theOnlyWayToTheShopIsTheKeeper() {
        String chat = MessageText.resolve(Messages.SHOP_USE_KEEPER);
        assertTrue(chat.contains("right-click"), chat);
        assertTrue(chat.contains("Penjual"), chat);
        assertFalse(chat.contains("%s"), "no arguments to fill: " + chat);

        // The mod adds no radius of its own, so no message may quote one.
        assertFalse(MessageText.resolve(Messages.SHOP_CLIENT_REQUIRED).contains("/shop sell"),
                "there is no /shop sell to fall back on");
    }
}
