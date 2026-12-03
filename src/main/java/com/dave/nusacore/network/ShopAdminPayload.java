package com.dave.nusacore.network;

import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopCatalogEdit;
import com.dave.nusacore.core.shop.ShopLine;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Full committed catalog for an authorized editor. Only OPEN can create a client screen. */
public record ShopAdminPayload(long menuId, long revision, long requestId, State state, Result result,
        List<Entry> entries) implements CustomPacketPayload {
    public enum State { READY, LOADING, UNAVAILABLE, NOT_CONFIGURED, UNSUPPORTED_CONFIG, FILE_CHANGED, DENIED }
    public enum Result { OPEN, SYNC, SAVED, UNCHANGED, INVALID, NOT_APPROVED, ALREADY_PRICED, NOT_PRICED,
        STALE, BUSY, WRITE_FAILED }

    private static final int MAX_ENTRIES = ShopCatalog.MAX_ENTRIES + ShopCatalogEdit.approvedCount();
    public static final Type<ShopAdminPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_admin_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShopAdminPayload> CODEC = StreamCodec.of((buf, data) -> {
        buf.writeLong(data.menuId());
        buf.writeLong(data.revision());
        buf.writeLong(data.requestId());
        buf.writeEnum(data.state());
        buf.writeEnum(data.result());
        buf.writeVarInt(data.entries().size());
        for (var entry : data.entries()) {
            buf.writeUtf(entry.itemId(), ShopLine.MAX_ID);
            buf.writeVarLong(entry.price());
            buf.writeBoolean(entry.editable());
        }
    }, buf -> {
        long menu = buf.readLong(), revision = buf.readLong(), request = buf.readLong();
        var state = buf.readEnum(State.class);
        var result = buf.readEnum(Result.class);
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) throw new IllegalArgumentException("Too many catalog entries");
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new Entry(buf.readUtf(ShopLine.MAX_ID), buf.readVarLong(), buf.readBoolean()));
        }
        return new ShopAdminPayload(menu, revision, request, state, result, entries);
    });

    public ShopAdminPayload {
        entries = List.copyOf(entries);
        if (menuId < 1 || revision < 1 || requestId < 0 || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Bad catalog snapshot");
        }
    }

    /** A price of zero marks an approved item that isn't in the active catalog. */
    public record Entry(String itemId, long price, boolean editable) {
        public Entry {
            if (!ShopLine.validId(itemId) || price < 0 || price > ShopCatalog.MAX_PRICE || (price == 0 && !editable)) {
                throw new IllegalArgumentException("Bad catalog entry");
            }
        }
    }

    @Override public Type<ShopAdminPayload> type() { return TYPE; }
}
