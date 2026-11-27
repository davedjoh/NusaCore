package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Sent when the shop screen closes, so the server can drop the menu session and its revision.
 *
 * <p>Without it the server would keep a session for every player who ever opened the shop, and a later sale would be
 * checked against a menu id nobody is looking at.
 */
public record ShopClosePayload(long menuId) implements CustomPacketPayload {
    public static final Type<ShopClosePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_close_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShopClosePayload> CODEC = StreamCodec.of(
            (buf, value) -> buf.writeLong(value.menuId()),
            buf -> new ShopClosePayload(buf.readLong()));

    @Override public Type<ShopClosePayload> type() { return TYPE; }
}
