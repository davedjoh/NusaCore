package com.dave.nusacore.network;

import com.dave.nusacore.core.shop.ShopCatalogEdit.Action;
import com.dave.nusacore.core.shop.ShopLine;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

public record ShopAdminRequest(long menuId, long revision, long requestId, Operation operation, String itemId,
        long price) implements CustomPacketPayload {

    public enum Operation {
        ADD(Action.ADD), UPDATE(Action.UPDATE), REMOVE(Action.REMOVE), CLOSE(null);

        private final Action edit;

        Operation(Action edit) { this.edit = edit; }

        public Action edit() { return edit; }
    }

    public static final Type<ShopAdminRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_admin_request_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShopAdminRequest> CODEC = StreamCodec.of((buf, data) -> {
        buf.writeLong(data.menuId());
        buf.writeLong(data.revision());
        buf.writeLong(data.requestId());
        buf.writeEnum(data.operation());
        buf.writeUtf(data.itemId(), ShopLine.MAX_ID);
        buf.writeVarLong(data.price());
    }, buf -> new ShopAdminRequest(buf.readLong(), buf.readLong(), buf.readLong(), buf.readEnum(Operation.class),
            buf.readUtf(ShopLine.MAX_ID), buf.readVarLong()));

    public ShopAdminRequest {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(itemId, "itemId");
    }

    public boolean valid() {
        return menuId > 0 && revision > 0 && requestId > 0
                && (operation == Operation.CLOSE ? itemId.isEmpty() && price == 0 : ShopLine.validId(itemId));
    }

    @Override public Type<ShopAdminRequest> type() { return TYPE; }
}
