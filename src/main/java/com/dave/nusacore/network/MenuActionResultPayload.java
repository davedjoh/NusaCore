package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A service outcome, or a rejected request. Keys are resolved by the client's message catalog. */
public record MenuActionResultPayload(int protocolVersion, long menuId, long requestId, boolean success,
        String messageKey, List<String> arguments) implements CustomPacketPayload {
    public static final String INVALID_REQUEST = "nusacore.menu.action.invalid_request";
    public static final String STALE_MENU = "nusacore.menu.action.stale_menu";
    public static final String PENDING = "nusacore.menu.action.pending";
    public static final String RATE_LIMITED = "nusacore.menu.action.rate_limited";
    public static final int MAX_KEY = 128;
    public static final int MAX_ARGUMENTS = 4;
    public static final int MAX_ARGUMENT = 64;
    public static final Type<MenuActionResultPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "claim_menu_action_result_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuActionResultPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.requestId());
                buf.writeBoolean(value.success());
                buf.writeUtf(value.messageKey(), MAX_KEY);
                buf.writeByte(value.arguments().size());
                for (String argument : value.arguments()) buf.writeUtf(argument, MAX_ARGUMENT);
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                long request = buf.readLong();
                boolean success = buf.readBoolean();
                String key = buf.readUtf(MAX_KEY);
                int count = buf.readUnsignedByte();
                if (count > MAX_ARGUMENTS) throw new IllegalArgumentException("Too many result arguments");
                List<String> arguments = new ArrayList<>(count);
                for (int i = 0; i < count; i++) arguments.add(buf.readUtf(MAX_ARGUMENT));
                return new MenuActionResultPayload(version, menu, request, success, key, arguments);
            });

    public MenuActionResultPayload {
        Objects.requireNonNull(messageKey, "messageKey");
        arguments = List.copyOf(arguments);
        if (menuId < 1 || requestId < 1 || messageKey.isBlank() || messageKey.length() > MAX_KEY
                || arguments.size() > MAX_ARGUMENTS || arguments.stream().anyMatch(s -> s.length() > MAX_ARGUMENT)) {
            throw new IllegalArgumentException("Invalid action result");
        }
    }

    public boolean isCurrentProtocol() { return protocolVersion == ClaimMenuProtocol.ACTION_VERSION; }

    @Override public Type<MenuActionResultPayload> type() { return TYPE; }
}
