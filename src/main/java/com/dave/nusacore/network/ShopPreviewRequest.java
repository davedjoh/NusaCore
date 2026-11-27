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
 * The client asking what the staging box would pay, without selling anything.
 *
 * <p>This exists so the number under the box is the server's number, computed by the same function the sale uses,
 * rather than the screen's own arithmetic. A preview writes nothing, so it carries no request ordering and cannot make
 * a sale stale.
 */
public record ShopPreviewRequest(int protocolVersion, long menuId, long revision, long requestId, List<ShopLine> lines)
        implements CustomPacketPayload {

    public static final Type<ShopPreviewRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_preview_request_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShopPreviewRequest> CODEC = StreamCodec.of(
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
                return new ShopPreviewRequest(version, menu, revision, request, lines);
            });

    public ShopPreviewRequest {
        Objects.requireNonNull(lines, "lines");
        lines = List.copyOf(lines);
        if (lines.size() > ShopLine.MAX_LINES) throw new IllegalArgumentException("Too many shop lines");
    }

    @Override public Type<ShopPreviewRequest> type() { return TYPE; }
}
