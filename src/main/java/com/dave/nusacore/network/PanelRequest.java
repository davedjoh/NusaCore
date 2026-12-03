package com.dave.nusacore.network;

import com.dave.nusacore.core.panel.PanelPage;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The client asking for a page in the book the server opened. Only the book's current menu id is accepted.
 */
public record PanelRequest(int protocolVersion, long menuId, byte page)
        implements CustomPacketPayload {

    public static final Type<PanelRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "panel_request_v2"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PanelRequest> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeByte(value.page());
            }, buf -> new PanelRequest(buf.readVarInt(), buf.readLong(), buf.readByte()));

    public PanelRequest {
        if (menuId < 1) throw new IllegalArgumentException("Bad book id");
        if (page < 0 || page >= PanelPage.values().length) throw new IllegalArgumentException("Bad panel page");
    }

    @Override public Type<PanelRequest> type() { return TYPE; }
}
