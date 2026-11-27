package com.dave.nusacore.core.message;

import com.dave.nusacore.network.ShopActionResultPayload;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shop screen's own copy: every sentence it can show exists, and none of them leaves a placeholder unfilled.
 *
 * <p>The screen is Indonesian while the chat catalog is English, so a result key that the panel cannot render would
 * fall back to printing a raw key at a player. This test is what stops that.
 */
class ShopMenuTextTest {
    private static final List<String> SALE_RESULTS = List.of(
            Messages.SHOP_SOLD,
            Messages.SHOP_SOLD_BATCH,
            Messages.SHOP_SOLD_BATCH_PARTIAL,
            Messages.SHOP_NOTHING_TO_SELL,
            Messages.SHOP_ITEM_NOT_BUYABLE,
            Messages.SHOP_NOT_CONFIGURED,
            Messages.SHOP_NOT_READY,
            Messages.SHOP_STORAGE_ERROR,
            Messages.SHOP_STORAGE_LOADING,
            Messages.SHOP_STORAGE_UNAVAILABLE,
            Messages.SHOP_SALE_UNKNOWN,
            Messages.SHOP_LIMIT,
            Messages.NO_PERMISSION,
            ShopActionResultPayload.INVALID_REQUEST,
            ShopActionResultPayload.STALE_MENU,
            ShopActionResultPayload.PENDING);

    @Test
    void everyResultTheShopCanProduceHasASentence() {
        for (String key : SALE_RESULTS) {
            assertTrue(ShopMenuText.resultKeys().contains(key), "no screen text for " + key);
        }
    }

    @Test
    void aBatchSaleReadsAsOneSentence() {
        String text = ShopMenuText.result(Messages.SHOP_SOLD_BATCH, 3, 108, 142, 1284).orElseThrow();
        assertTrue(text.contains("3"), text);
        assertTrue(text.contains("108"), text);
        assertTrue(text.contains("142"), text);
        assertTrue(text.contains("1284"), text);
        assertFalse(text.contains("%s"), text);
    }

    @Test
    void aPartialSaleNamesBothHalves() {
        String text = ShopMenuText.result(Messages.SHOP_SOLD_BATCH_PARTIAL, 2, 90, 1).orElseThrow();
        assertFalse(text.contains("%s"), text);
        assertTrue(text.contains("2") && text.contains("90") && text.contains("1"), text);
    }

    @Test
    void anUnknownOutcomeTellsThePlayerToCheckTheBalance() {
        String text = ShopMenuText.result(Messages.SHOP_SALE_UNKNOWN).orElseThrow();
        assertTrue(text.contains("/scrip"), text);
    }

    @Test
    void theBulkRuleIsStatedFromTheServersNumbersOrNotAtAll() {
        String stated = ShopMenuText.rule(2, 16, 1);
        assertTrue(stated.contains("2") && stated.contains("16") && stated.contains("1"), stated);
        assertEquals(ShopMenuText.RULE_UNKNOWN, ShopMenuText.rule(0, 0, 0),
                "a shop without pricing must not invent a rule");
    }

    @Test
    void aKeyThePanelDoesNotKnowIsReportedAsMissingRatherThanRenderedRaw() {
        assertTrue(ShopMenuText.result("nusacore.shop.not.a.key").isEmpty());
    }
}
