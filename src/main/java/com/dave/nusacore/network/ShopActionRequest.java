package com.dave.nusacore.network;

import com.dave.nusacore.core.shop.ShopLine;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One sale the viewer asked for: every type in the staging box, with the amount chosen for each.
 *
 * <p>Bounded input only; every semantic check runs on the server. The counts are what the player picked, not what they
 * carry — the server clamps them to the inventory it can see, so a modified client cannot sell items it does not have
 * and cannot name a price.
 */
public record ShopActionRequest(int protocolVersion, long menuId, long revision, long requestId, List<ShopLine> lines)
        implements CustomPacketPayload {

    public static final Type<ShopActionRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_action_v2"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShopActionRequest> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.revision());
                buf.writeLong(value.requestId());
                buf.writeByte(value.lines().size());
                for (ShopLine line : value.lines()) {
                    buf.writeUtf(line.itemId(), ShopLine.MAX_ID);
                    buf.writeVarInt(line.count());
                }
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                long revision = buf.readLong();
                long request = buf.readLong();
                int count = buf.readUnsignedByte();
                if (count > ShopLine.MAX_LINES) throw new IllegalArgumentException("Too many shop lines");
                List<ShopLine> lines = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    lines.add(new ShopLine(buf.readUtf(ShopLine.MAX_ID), buf.readVarInt()));
                }
                return new ShopActionRequest(version, menu, revision, request, lines);
            });

    public ShopActionRequest {
        Objects.requireNonNull(lines, "lines");
        lines = List.copyOf(lines);
        if (lines.size() > ShopLine.MAX_LINES) throw new IllegalArgumentException("Too many shop lines");
    }

    /** True when the request is well formed enough to answer; the shop decides the rest. */
    public boolean valid() {
        return protocolVersion == ShopProtocol.ACTION_VERSION && menuId >= 1 && revision >= 1 && requestId >= 1
                && !lines.isEmpty() && lines.size() <= ShopLine.MAX_LINES;
    }

    @Override public Type<ShopActionRequest> type() { return TYPE; }
}
