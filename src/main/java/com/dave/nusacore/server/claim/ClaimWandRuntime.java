package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.item.ClaimWandData;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Turns the claim wand into a claim: two right-clicks, one rectangle.
 *
 * <p>The first click stores a corner on the wand itself, so the selection survives a relog and needs no server-side
 * session. The second click builds the rectangle, asks {@link ClaimService} for it, and spends the wand only when the
 * claim really committed. A refusal keeps the wand and the first corner, because a player who cannot afford the plot
 * should be able to shrink it rather than start over.
 */
public final class ClaimWandRuntime {
    private ClaimWandRuntime() {
    }

    public static void install() {
        UseBlockCallback.EVENT.register(ClaimWandRuntime::use);
    }

    /** A fresh wand carrying this player's remaining free allowance and the unit price. */
    public static ItemStack issue(ClaimService service, java.util.UUID player) {
        var allowance = service.allowance().orElse(null);
        if (allowance == null) return ClaimWandData.of(0L, 0L);
        long remaining = Math.max(0L, allowance.freeBlocks() - service.claimedBlocks(player));
        return ClaimWandData.of(remaining, allowance.pricePerBlock());
    }

    private static InteractionResult use(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        if (!ClaimWandData.isWand(stack)) return InteractionResult.PASS;
        if (!(player instanceof ServerPlayer serverPlayer)) {
            // The client swings and waits; the server is the one that decides.
            return InteractionResult.SUCCESS;
        }
        BlockPos pos = hit.getBlockPos();
        ClaimService service = ClaimStorageLifecycle.claimService().orElse(null);
        if (service == null || !service.ready()) {
            serverPlayer.sendSystemMessage(MessageText.component(Messages.CLAIM_STORAGE_NOT_READY));
            return InteractionResult.FAIL;
        }
        if (!PermissionNodes.check(serverPlayer, PermissionNodes.CLAIM_CREATE)) {
            serverPlayer.sendSystemMessage(Messages.noPermission());
            return InteractionResult.FAIL;
        }
        String dimension = level.dimension().location().toString();

        if (serverPlayer.isShiftKeyDown()) {
            ClaimWandData.clearCorner(stack);
            serverPlayer.sendSystemMessage(MessageText.component(Messages.CLAIM_WAND_CANCELLED));
            return InteractionResult.SUCCESS;
        }

        ClaimWandData.Selection current = ClaimWandData.selection(stack).orElse(null);
        if (current == null || !current.dimension().equals(dimension)) {
            ClaimWandData.storeCorner(stack, dimension, pos);
            serverPlayer.sendSystemMessage(MessageText.component(Messages.CLAIM_WAND_CORNER,
                    pos.getX(), pos.getZ()));
            mark(level, pos);
            return InteractionResult.SUCCESS;
        }

        ClaimKey key;
        try {
            key = ClaimKey.between(dimension, current.corner().getX(), current.corner().getZ(),
                    pos.getX(), pos.getZ());
        } catch (IllegalArgumentException invalid) {
            serverPlayer.sendSystemMessage(MessageText.component(Messages.CLAIM_AREA_INVALID));
            return InteractionResult.FAIL;
        }

        service.claimPlayer(serverPlayer.getUUID(), key).whenComplete((result, failure) -> {
            var server = serverPlayer.getServer();
            if (server == null) return;
            server.execute(() -> {
                if (failure != null || result == null) {
                    serverPlayer.sendSystemMessage(MessageText.component(Messages.CLAIM_STORAGE_ERROR));
                    return;
                }
                if (!result.ok()) {
                    // Keep the wand and the first corner: a refusal is usually a price the player can still lower.
                    serverPlayer.sendSystemMessage(MessageText.component(result.messageKey(), result.arguments()));
                    return;
                }
                stack.shrink(1);
                serverPlayer.sendSystemMessage(MessageText.component(result.messageKey(), result.arguments()));
                level.playSound(null, serverPlayer.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                        SoundSource.PLAYERS, 0.4f, 1.6f);
            });
        });
        return InteractionResult.SUCCESS;
    }

    /** A small particle column so the first corner is visible after the click. */
    private static void mark(Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 12, 0.2, 0.6, 0.2, 0.0);
        }
    }
}
