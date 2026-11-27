package com.dave.nusacore.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What happened to one panel action. Keys are resolved by the client's message catalog, in Indonesian.
 *
 * <p>Separate from the claim result payload on purpose: a panel action belongs to a panel session with its own request
 * ordering, and mixing the two would let a guild action consume the claim screen's pending request.
 */
public record PanelActionResultPayload(int protocolVersion, long menuId, byte page, long requestId, boolean success,
        boolean definite, String messageKey, List<String> arguments) implements CustomPacketPayload {

    public static final String INVALID_REQUEST = "nusacore.panel.invalid_request";
    public static final String STALE_MENU = "nusacore.panel.stale_menu";
    public static final String PENDING = "nusacore.panel.pending";
    public static final int MAX_KEY = 128;
    public static final int MAX_ARGUMENTS = 4;
    public static final int MAX_ARGUMENT = 64;

    public static final Type<PanelActionResultPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "panel_action_result_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PanelActionResultPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeByte(value.page());
                buf.writeLong(value.requestId());
                buf.writeBoolean(value.success());
                buf.writeBoolean(value.definite());
                buf.writeUtf(value.messageKey(), MAX_KEY);
                buf.writeByte(value.arguments().size());
                for (String argument : value.arguments()) buf.writeUtf(argument, MAX_ARGUMENT);
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                byte page = buf.readByte();
                long request = buf.readLong();
                boolean success = buf.readBoolean();
                boolean definite = buf.readBoolean();
                String key = buf.readUtf(MAX_KEY);
                int count = buf.readUnsignedByte();
                if (count > MAX_ARGUMENTS) throw new IllegalArgumentException("Too many result arguments");
                List<String> arguments = new ArrayList<>(count);
                for (int index = 0; index < count; index++) arguments.add(buf.readUtf(MAX_ARGUMENT));
                return new PanelActionResultPayload(version, menu, page, request, success, definite, key, arguments);
            });

    public PanelActionResultPayload {
        Objects.requireNonNull(messageKey, "messageKey");
        arguments = List.copyOf(arguments);
        if (menuId < 1 || requestId < 1 || messageKey.isBlank() || messageKey.length() > MAX_KEY
                || arguments.size() > MAX_ARGUMENTS || arguments.stream().anyMatch(s -> s.length() > MAX_ARGUMENT)) {
            throw new IllegalArgumentException("Invalid panel action result");
        }
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == PanelProtocol.ACTION_VERSION;
    }

    @Override public Type<PanelActionResultPayload> type() { return TYPE; }
}
