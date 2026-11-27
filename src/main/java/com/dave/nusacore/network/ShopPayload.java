package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The shop as the server sees it: what it buys, at what price, what the viewer carries, and the rule behind the price.
 *
 * <p>The client renders this and nothing else. It never prices an item, never decides whether a sale may happen, and
 * never keeps a copy of the price between snapshots — the whole point of GQ-064 is that the price depends on the
 * seller, so a client-side copy would go stale the moment the seller sold something.
 *
 * <p>Every field is bounded. The entry list is capped at {@link #MAX_ENTRIES}, so a shop that prices more items than
 * the staging box can show still sends a valid payload and reports the remainder through {@link #totalPriced()}.
 *
 * <p>The three pricing numbers travel with the snapshot so the screen can state the rule it is showing ("2% per unit
 * above 16") instead of hard-coding a sentence that the config could contradict.
 */
public record ShopPayload(
        int protocolVersion,
        long menuId,
        long revision,
        byte readiness,
        long balance,
        int threshold,
        int dropPercent,
        int recoveryPercent,
        long defaultPrice,
        List<Entry> entries,
        int totalPriced) implements CustomPacketPayload {

    /** Ready to sell. */
    public static final byte READY = 0;
    /** Storage is still loading. */
    public static final byte LOADING = 1;
    /** Storage failed for this session. */
    public static final byte UNAVAILABLE = 2;
    /** No shop is configured on this server. */
    public static final byte NOT_CONFIGURED = 3;

    /** Most entries one payload carries. */
    public static final int MAX_ENTRIES = 64;
    /** Longest registry id, matching the shop schema. */
    public static final int MAX_ITEM_ID = 96;

    public static final Type<ShopPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShopPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.revision());
                buf.writeByte(value.readiness());
                buf.writeLong(value.balance());
                buf.writeVarInt(value.threshold());
                buf.writeVarInt(value.dropPercent());
                buf.writeVarInt(value.recoveryPercent());
                buf.writeVarLong(value.defaultPrice());
                buf.writeVarInt(value.totalPriced());
                buf.writeByte(value.entries().size());
                for (Entry entry : value.entries()) {
                    buf.writeUtf(entry.itemId(), MAX_ITEM_ID);
                    buf.writeLong(entry.unitPrice());
                    buf.writeVarInt(entry.penaltyPercent());
                    buf.writeVarInt(entry.held());
                }
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                long revision = buf.readLong();
                byte readiness = buf.readByte();
                long balance = buf.readLong();
                int threshold = buf.readVarInt();
                int dropPercent = buf.readVarInt();
                int recoveryPercent = buf.readVarInt();
                long defaultPrice = buf.readVarLong();
                int totalPriced = buf.readVarInt();
                int count = buf.readUnsignedByte();
                if (count > MAX_ENTRIES) throw new IllegalArgumentException("Too many shop entries");
                List<Entry> entries = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    entries.add(new Entry(buf.readUtf(MAX_ITEM_ID), buf.readLong(), buf.readVarInt(), buf.readVarInt()));
                }
                return new ShopPayload(version, menu, revision, readiness, balance, threshold, dropPercent,
                        recoveryPercent, defaultPrice, entries, totalPriced);
            });

    public ShopPayload {
        Objects.requireNonNull(entries, "entries");
        entries = List.copyOf(entries);
        if (entries.size() > MAX_ENTRIES) throw new IllegalArgumentException("Too many shop entries");
        if (balance < 0) throw new IllegalArgumentException("balance cannot be negative");
        if (threshold < 0 || dropPercent < 0 || recoveryPercent < 0) {
            throw new IllegalArgumentException("pricing numbers cannot be negative");
        }
        if (defaultPrice < 0) throw new IllegalArgumentException("defaultPrice cannot be negative");
    }

    /** True when the shop buys every item, not only the ones the server listed. */
    public boolean buysEverything() {
        return defaultPrice > 0;
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == ShopProtocol.PROTOCOL_VERSION;
    }

    /** True when the server sent a rule the screen may state. */
    public boolean hasPricing() {
        return threshold > 0 && dropPercent > 0;
    }

    @Override public Type<ShopPayload> type() { return TYPE; }

    /**
     * One priced item.
     *
     * @param itemId registry id, resolved to a stack on the client for its icon and name
     * @param unitPrice the shop's normal price, before this seller's penalty
     * @param penaltyPercent how far this seller's price has fallen, in percentage points
     * @param held how many the viewer is carrying, capped by the server so a huge inventory cannot bloat the payload
     */
    public record Entry(String itemId, long unitPrice, int penaltyPercent, int held) {
        public Entry {
            Objects.requireNonNull(itemId, "itemId");
            if (itemId.isEmpty() || itemId.length() > MAX_ITEM_ID) throw new IllegalArgumentException("Bad item id");
            if (unitPrice < 1) throw new IllegalArgumentException("unitPrice must be positive");
            if (penaltyPercent < 0 || penaltyPercent > 100) throw new IllegalArgumentException("Bad penalty");
            if (held < 0) throw new IllegalArgumentException("held cannot be negative");
        }

        /** The price one unit actually pays right now, which is what the screen shows. */
        public long effectivePrice() {
            return Math.max(1, unitPrice * (100 - penaltyPercent) / 100);
        }
    }
}
