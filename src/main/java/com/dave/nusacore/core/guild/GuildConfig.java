package com.dave.nusacore.core.guild;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * The guild economy settings a server owner has to supply.
 *
 * <p>Every value here is an open product parameter in the guild/quest decision log. GQ-025 fixes the <em>shape</em> of
 * the creation price — one global price, paid by the owner, recorded for the refund — but not the number. GQ-024 fixes
 * that the member cap comes from the server, also without a number. The decision log says an open parameter "must not
 * be filled in silently", so this record has no default value: a missing setting stays empty and the guild commands
 * that need it refuse with a clear message instead of inventing a number.
 *
 * <p>Fields:
 * <ul>
 *   <li>{@code creationPrice} — Scrip charged once to the owner, recorded on the guild (GQ-025).</li>
 *   <li>{@code renamePrice} — Scrip charged for changing the guild name (GQ-013).</li>
 *   <li>{@code descriptionPrice} — Scrip charged for changing the guild description (GQ-013).</li>
 *   <li>{@code disbandRefundPercent} — the share of the recorded purchase price returned on disband, 0-99 so a
 *       disband is always cheaper than the purchase (GQ-014).</li>
 *   <li>{@code memberCap} — the one fixed member limit every guild shares (GQ-024).</li>
 * </ul>
 *
 * <p>A guild can only be created when both the creation price and the member cap are set; the other three only gate
 * their own command. That split is deliberate: a server can start with paid creation and no paid renaming.
 */
public record GuildConfig(
        OptionalLong creationPrice,
        OptionalLong renamePrice,
        OptionalLong descriptionPrice,
        OptionalInt disbandRefundPercent,
        OptionalInt memberCap) {

    /** The largest price accepted, so a config typo cannot overflow a wallet. */
    public static final long MAX_PRICE = 1_000_000_000L;

    /** The largest member cap accepted. A guild list is read by a human, so this stays small. */
    public static final int MAX_MEMBER_CAP = 512;

    /** The smallest member cap that still means a guild: an owner and at least one other player. */
    public static final int MIN_MEMBER_CAP = 2;

    public GuildConfig {
        Objects.requireNonNull(creationPrice, "creationPrice");
        Objects.requireNonNull(renamePrice, "renamePrice");
        Objects.requireNonNull(descriptionPrice, "descriptionPrice");
        Objects.requireNonNull(disbandRefundPercent, "disbandRefundPercent");
        Objects.requireNonNull(memberCap, "memberCap");
        creationPrice.ifPresent(price -> requirePrice(price, "creationPrice"));
        renamePrice.ifPresent(price -> requirePrice(price, "renamePrice"));
        descriptionPrice.ifPresent(price -> requirePrice(price, "descriptionPrice"));
        disbandRefundPercent.ifPresent(percent -> {
            if (percent < 0 || percent > 99) {
                throw new IllegalArgumentException("disbandRefundPercent must be between 0 and 99, got " + percent);
            }
        });
        memberCap.ifPresent(cap -> {
            if (cap < MIN_MEMBER_CAP || cap > MAX_MEMBER_CAP) {
                throw new IllegalArgumentException(
                        "memberCap must be between " + MIN_MEMBER_CAP + " and " + MAX_MEMBER_CAP + ", got " + cap);
            }
        });
    }

    /** Nothing configured: every guild command that needs a setting refuses. */
    public static GuildConfig unconfigured() {
        return new GuildConfig(OptionalLong.empty(), OptionalLong.empty(), OptionalLong.empty(),
                OptionalInt.empty(), OptionalInt.empty());
    }

    /** True when creation is possible: the price and the member cap are both set. */
    public boolean createEnabled() {
        return creationPrice.isPresent() && memberCap.isPresent();
    }

    /** True when a rename can be charged. */
    public boolean renameEnabled() {
        return renamePrice.isPresent();
    }

    /** True when a description change can be charged. */
    public boolean describeEnabled() {
        return descriptionPrice.isPresent();
    }

    /** True when a disband can compute a refund. */
    public boolean disbandEnabled() {
        return disbandRefundPercent.isPresent();
    }

    /**
     * The refund for a guild that was bought for {@code purchasePrice}.
     *
     * <p>Rounded down, so a refund can never exceed the recorded price and can never round up to it.
     */
    public long refundFor(long purchasePrice) {
        int percent = disbandRefundPercent.orElseThrow(
                () -> new IllegalStateException("disband refund percent is not configured"));
        return purchasePrice / 100L * percent + purchasePrice % 100L * percent / 100L;
    }

    /** The configured member cap. */
    public int memberCapOrThrow() {
        return memberCap.orElseThrow(() -> new IllegalStateException("member cap is not configured"));
    }

    /**
     * Reads a config document.
     *
     * <p>A missing or {@code null} field stays empty. A present field must be a non-negative integer within bounds,
     * otherwise the whole document is rejected, because a half-applied config is worse than none.
     *
     * @throws IllegalArgumentException when the text is not a JSON object or a field is out of range
     */
    public static GuildConfig parse(String json) {
        Objects.requireNonNull(json, "json");
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("guild config must be a JSON object");
        }
        JsonObject object = parsed.getAsJsonObject();
        return new GuildConfig(
                optionalLong(object, "creationPrice"),
                optionalLong(object, "renamePrice"),
                optionalLong(object, "descriptionPrice"),
                optionalInt(object, "disbandRefundPercent"),
                optionalInt(object, "memberCap"));
    }

    /** The same document in the shape {@link #parse} reads. */
    public String toJson() {
        JsonObject object = new JsonObject();
        creationPrice.ifPresent(value -> object.addProperty("creationPrice", value));
        renamePrice.ifPresent(value -> object.addProperty("renamePrice", value));
        descriptionPrice.ifPresent(value -> object.addProperty("descriptionPrice", value));
        disbandRefundPercent.ifPresent(value -> object.addProperty("disbandRefundPercent", value));
        memberCap.ifPresent(value -> object.addProperty("memberCap", value));
        return object.toString();
    }

    private static OptionalLong optionalLong(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return OptionalLong.empty();
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(name + " must be a whole number");
        }
        double raw = element.getAsDouble();
        if (raw != Math.rint(raw)) {
            throw new IllegalArgumentException(name + " must be a whole number");
        }
        return OptionalLong.of(element.getAsLong());
    }

    private static OptionalInt optionalInt(JsonObject object, String name) {
        OptionalLong value = optionalLong(object, name);
        if (value.isEmpty()) {
            return OptionalInt.empty();
        }
        long raw = value.getAsLong();
        if (raw < Integer.MIN_VALUE || raw > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(name + " is out of range");
        }
        return OptionalInt.of((int) raw);
    }

    private static void requirePrice(long price, String name) {
        if (price < 0 || price > MAX_PRICE) {
            throw new IllegalArgumentException(name + " must be between 0 and " + MAX_PRICE + ", got " + price);
        }
    }
}
