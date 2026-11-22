package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A fixed-size close request; its id cannot close a subsequently opened menu. */
public record CloseClaimMenuPayload(long menuId) implements CustomPacketPayload {
    public static final Type<CloseClaimMenuPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "close_claim_menu_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CloseClaimMenuPayload> CODEC = StreamCodec.of(
            (buf, value) -> buf.writeLong(value.menuId()), buf -> new CloseClaimMenuPayload(buf.readLong()));
    @Override public Type<CloseClaimMenuPayload> type() { return TYPE; }
}
