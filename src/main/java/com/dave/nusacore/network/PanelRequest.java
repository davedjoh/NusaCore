package com.dave.nusacore.network;

import com.dave.nusacore.core.panel.PanelPage;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * The client asking for one /menu page, or for a fresh copy of the page it is showing.
 *
 * <p>{@code menuId == 0} means "start me a session on this page"; a non-zero id that the server no longer knows is
 * answered with a fresh session rather than refused, because a screen that outlived a server restart should recover
 * instead of going blank.
 */
public record PanelRequest(int protocolVersion, long menuId, long revision, byte page)
        implements CustomPacketPayload {

    public static final Type<PanelRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "panel_request_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PanelRequest> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.revision());
                buf.writeByte(value.page());
            }, buf -> new PanelRequest(buf.readVarInt(), buf.readLong(), buf.readLong(), buf.readByte()));

    public PanelRequest {
        if (menuId < 0 || revision < 0) throw new IllegalArgumentException("Bad panel request identity");
        if (page < 0 || page >= PanelPage.values().length) throw new IllegalArgumentException("Bad panel page");
    }

    /** True when this is the first ask for the page, so the server should open a session. */
    public boolean fresh() {
        return menuId == 0;
    }

    @Override public Type<PanelRequest> type() { return TYPE; }
}
