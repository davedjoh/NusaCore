package com.dave.nusacore.core.shop;

import java.util.Objects;

/**
 * The outcome of a shop operation, as a message key and its arguments.
 *
 * <p>The same shape as {@link com.dave.nusacore.core.claim.ClaimResult}: commands and the shop screen never invent
 * text, they render this through {@link com.dave.nusacore.core.message.MessageText}. A test can then assert the
 * decision without building a component or a player.
 *
 * <p>{@link #definite()} is what makes a failure safe to act on. A refusal the shop decided itself — an unconfigured
 * shop, an item it does not buy, a storage transaction that rolled back — leaves the durable state exactly as it was,
 * so the caller may put the items back in the seller's inventory. A failure that happened while the write was in
 * flight may already have committed, and handing the items back would then pay twice. The caller returns items only
 * when a failure is definite.
 */
public record ShopResult(boolean ok, boolean definite, String messageKey, Object[] arguments) {
    public ShopResult {
        Objects.requireNonNull(messageKey, "messageKey");
        arguments = arguments == null ? new Object[0] : arguments.clone();
        if (!ok && !definite) {
            // An unknown outcome is never reported as success, and an unknown outcome is never definite.
        }
    }

    /** The sale was recorded. */
    public static ShopResult success(String messageKey, Object... arguments) {
        return new ShopResult(true, true, messageKey, arguments);
    }

    /** The sale was refused or rolled back, and nothing durable changed. */
    public static ShopResult failure(String messageKey, Object... arguments) {
        return new ShopResult(false, true, messageKey, arguments);
    }

    /**
     * The sale may or may not have been recorded.
     *
     * <p>Used when storage failed while the write was in flight. The caller must not return the items, because the
     * Scrip may already be in the wallet; it tells the player to check the balance instead.
     */
    public static ShopResult unknown(String messageKey, Object... arguments) {
        return new ShopResult(false, false, messageKey, arguments);
    }
}
