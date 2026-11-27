package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What happened to one sale. Keys are resolved by the client's message catalog.
 *
 * <p>{@code definite} travels with the answer because the screen has to say something true when the sale could not be
 * confirmed: a definite failure means the items are back in the inventory, while an unknown one means they may not be.
 */
public record ShopActionResultPayload(int protocolVersion, long menuId, long requestId, boolean success,
        boolean definite, String messageKey, List<String> arguments) implements CustomPacketPayload {
    public static final String INVALID_REQUEST = "nusacore.shop.action.invalid_request";
    public static final String STALE_MENU = "nusacore.shop.action.stale_menu";
    public static final String PENDING = "nusacore.shop.action.pending";
    public static final int MAX_KEY = 128;
    public static final int MAX_ARGUMENTS = 4;
    public static final int MAX_ARGUMENT = 64;

    public static final Type<ShopActionResultPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "shop_action_result_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ShopActionResultPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.requestId());
                buf.writeBoolean(value.success());
                buf.writeBoolean(value.definite());
                buf.writeUtf(value.messageKey(), MAX_KEY);
                buf.writeByte(value.arguments().size());
                for (String argument : value.arguments()) buf.writeUtf(argument, MAX_ARGUMENT);
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                long request = buf.readLong();
                boolean success = buf.readBoolean();
                boolean definite = buf.readBoolean();
                String key = buf.readUtf(MAX_KEY);
                int count = buf.readUnsignedByte();
                if (count > MAX_ARGUMENTS) throw new IllegalArgumentException("Too many result arguments");
                List<String> arguments = new ArrayList<>(count);
                for (int index = 0; index < count; index++) arguments.add(buf.readUtf(MAX_ARGUMENT));
                return new ShopActionResultPayload(version, menu, request, success, definite, key, arguments);
            });

    public ShopActionResultPayload {
        Objects.requireNonNull(messageKey, "messageKey");
        arguments = List.copyOf(arguments);
        if (menuId < 1 || requestId < 1 || messageKey.isBlank() || messageKey.length() > MAX_KEY
                || arguments.size() > MAX_ARGUMENTS || arguments.stream().anyMatch(s -> s.length() > MAX_ARGUMENT)) {
            throw new IllegalArgumentException("Invalid shop action result");
        }
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == ShopProtocol.ACTION_VERSION;
    }

    @Override public Type<ShopActionResultPayload> type() { return TYPE; }
}
