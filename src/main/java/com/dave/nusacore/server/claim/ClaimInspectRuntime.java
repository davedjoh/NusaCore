package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.PlayerTickThrottle;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.UUID;

/** Sneak-use with a stick to read the clicked chunk, without opening or changing the block. */
public final class ClaimInspectRuntime {
    private static final int INSPECT_INTERVAL_TICKS = 10;

    private final PlayerTickThrottle throttle = new PlayerTickThrottle(INSPECT_INTERVAL_TICKS);
    private long ticks;

    private ClaimInspectRuntime() {
    }

    public static void install() {
        new ClaimInspectRuntime().register();
    }

    private void register() {
        UseBlockCallback.EVENT.register(this::useBlock);
        ServerTickEvents.END_SERVER_TICK.register(server -> ticks++);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                throttle.forget(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> throttle.clear());
    }

    private InteractionResult useBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!(player instanceof ServerPlayer viewer) || !(level instanceof ServerLevel world)
                || !viewer.isAlive() || viewer.isSpectator() || hand != InteractionHand.MAIN_HAND
                || hit.getType() != HitResult.Type.BLOCK || !viewer.isShiftKeyDown()
                || !viewer.getItemInHand(hand).is(Items.STICK) || !viewer.getOffhandItem().isEmpty()
                || !PermissionNodes.check(viewer, PermissionNodes.CLAIM_CREATE)) {
            return InteractionResult.PASS;
        }

        UUID playerId = viewer.getUUID();
        if (throttle.tryAcquire(playerId, ticks)) {
            String message = ClaimStorageLifecycle.claimService()
                    .map(service -> service.inspectMessage(ClaimKeys.at(world, hit.getBlockPos()), playerId))
                    .orElse(Messages.CLAIM_READY_UNAVAILABLE);
            viewer.displayClientMessage(MessageText.component(message), true);
        }
        // Consume even during the cooldown so a repeated inspection can't activate the clicked block.
        return InteractionResult.CONSUME;
    }
}
