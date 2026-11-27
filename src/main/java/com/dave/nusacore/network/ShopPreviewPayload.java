package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What the staging box would pay, as the server priced it.
 *
 * <p>Every line here came from {@code ShopService.quote}, the same call the sale makes, so the number under the box and
 * the number the sale pays cannot disagree. A type the shop does not buy is simply absent: the screen shows it as
 * unbuyable rather than as a zero.
 *
 * <p>{@code fresh} is false when the request was answered against a menu the server no longer recognises. The screen
 * then waits for the next snapshot instead of showing a total that belongs to an older state.
 */
public record ShopPreviewPayload(int protocolVersion, long menuId, long requestId, boolean fresh, List<Quote> quotes,
        long total) implements CustomPacketPayload {

    /** Most quoted lines one reply carries, matching the staging box. */
    public static final int MAX_QUOTES = 18;
    public static final int MAX_ID = 96;

    public static final Type<ShopPreviewPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_preview_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShopPreviewPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.requestId());
                buf.writeBoolean(value.fresh());
                buf.writeLong(value.total());
                buf.writeByte(value.quotes().size());
                for (Quote quote : value.quotes()) {
                    buf.writeUtf(quote.itemId(), MAX_ID);
                    buf.writeVarInt(quote.count());
                    buf.writeLong(quote.paid());
                    buf.writeVarInt(quote.effectivePercent());
                }
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                long request = buf.readLong();
                boolean fresh = buf.readBoolean();
                long total = buf.readLong();
                int count = buf.readUnsignedByte();
                if (count > MAX_QUOTES) throw new IllegalArgumentException("Too many preview quotes");
                List<Quote> quotes = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    quotes.add(new Quote(buf.readUtf(MAX_ID), buf.readVarInt(), buf.readLong(), buf.readVarInt()));
                }
                return new ShopPreviewPayload(version, menu, request, fresh, quotes, total);
            });

    public ShopPreviewPayload {
        Objects.requireNonNull(quotes, "quotes");
        quotes = List.copyOf(quotes);
        if (quotes.size() > MAX_QUOTES) throw new IllegalArgumentException("Too many preview quotes");
        if (total < 0) throw new IllegalArgumentException("A preview cannot total a negative amount");
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == ShopProtocol.PREVIEW_VERSION;
    }

    @Override public Type<ShopPreviewPayload> type() { return TYPE; }

    /** One staged type: what the server would take, and what it would pay. */
    public record Quote(String itemId, int count, long paid, int effectivePercent) {
        public Quote {
            Objects.requireNonNull(itemId, "itemId");
            if (itemId.isEmpty() || itemId.length() > MAX_ID) throw new IllegalArgumentException("Bad item id");
            if (count < 1) throw new IllegalArgumentException("A quote needs at least one unit");
            if (paid < 0) throw new IllegalArgumentException("A quote cannot pay a negative amount");
            if (effectivePercent < 0 || effectivePercent > 100) {
                throw new IllegalArgumentException("effectivePercent must be between 0 and 100");
            }
        }
    }
}
