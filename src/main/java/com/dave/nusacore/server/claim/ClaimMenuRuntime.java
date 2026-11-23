package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.PlayerTickThrottle;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.network.*;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class ClaimMenuRuntime {
    private static final int STATUS_INTERVAL_TICKS = 5;
    static final String COMMAND = ClaimMenuProtocol.MENU_COMMAND;
    static final long REOPEN_WINDOW_TICKS = 10;

    private final ClaimMenuActions actions = new ClaimMenuActions(() -> ClaimStorageLifecycle.claimService().orElse(null));
    private final PlayerTickThrottle throttle = new PlayerTickThrottle(REOPEN_WINDOW_TICKS);
    private long ticks;

    public static void install() {
        ClaimMenuProtocol.register();
        new ClaimMenuRuntime().register();
    }

    private void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> registerMenuCommand(dispatcher));
        ServerPlayNetworking.registerGlobalReceiver(CloseClaimMenuPayload.TYPE,
                (payload, context) -> actions.close(actor(context.player(), context.server()), payload.menuId()));
        ServerPlayNetworking.registerGlobalReceiver(MenuActionRequest.TYPE,
                (payload, context) -> actions.receive(actor(context.player(), context.server()), payload, ticks));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            actions.disconnect(handler.getPlayer().getUUID());
            throttle.forget(handler.getPlayer().getUUID());
        });
        ServerLifecycleEvents.SERVER_STARTING.register(server -> actions.start());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            actions.stop();
            throttle.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % STATUS_INTERVAL_TICKS != 0) return;
            for (UUID id : actions.subscribers()) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player == null || !ServerPlayNetworking.canSend(player, ClaimMenuPayload.TYPE)) {
                    actions.disconnect(id);
                } else {
                    actions.refresh(actor(player, server));
                }
            }
        });
    }

    void registerMenuCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LoggerFactory.getLogger("nusacore").warn("Skipping /{}: another command owns this name", COMMAND);
            return;
        }
        dispatcher.register(Commands.literal(COMMAND).executes(command -> {
            var source = command.getSource();
            if (!PermissionNodes.check(source, PermissionNodes.MENU_OPEN)) {
                source.sendFailure(PermissionNodes.denied());
                return 0;
            }
            ServerPlayer player = source.getPlayer();
            if (player == null) {
                source.sendFailure(Component.literal(ClaimMenuText.PLAYER_REQUIRED));
                return 0;
            }
            if (!ServerPlayNetworking.canSend(player, ClaimMenuPayload.TYPE)) {
                source.sendFailure(Component.literal(ClaimMenuText.CLIENT_REQUIRED));
                return 0;
            }
            if (!throttle.tryAcquire(player.getUUID(), ticks)) return 0;
            return actions.open(actor(player, source.getServer())) ? 1 : 0;
        }));
    }

    private static ClaimMenuActions.Player actor(ServerPlayer player, MinecraftServer server) {
        // Capture the server here, not by reading player.level() in a worker's completion callback.
        return new ClaimMenuActions.Player() {
            @Override public UUID id() { return player.getUUID(); }
            // A replaced ServerPlayer (including respawn) must reopen rather than inherit an old pending action.
            @Override public Object connection() { return player; }
            @Override public boolean connected() {
                return !player.hasDisconnected() && server.getPlayerList().getPlayer(player.getUUID()) == player;
            }
            @Override public boolean supportsActions() {
                return ServerPlayNetworking.canSend(player, MenuActionResultPayload.TYPE);
            }
            @Override public ClaimKey key() { return ClaimKeys.at(player); }
            @Override public boolean permits(String node) { return PermissionNodes.check(player, node); }
            @Override public void send(CustomPacketPayload payload) { ServerPlayNetworking.send(player, payload); }
            @Override public CompletableFuture<Optional<UUID>> resolve(String input) {
                return PlayerIdentityResolver.resolve(server, input);
            }
            @Override public void execute(Runnable task) { server.execute(task); }
            @Override public String nameOf(UUID id) {
                ServerPlayer online = server.getPlayerList().getPlayer(id);
                if (online != null) return online.getName().getString();
                // get(UUID) only reads the in-memory profile map; it never looks a profile up on this thread.
                return server.getProfileCache().get(id).map(GameProfile::getName).orElse(id.toString());
            }
            @Override public boolean isOnline(UUID id) { return server.getPlayerList().getPlayer(id) != null; }
        };
    }
}
