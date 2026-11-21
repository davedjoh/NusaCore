package com.dave.nusacore.server.protection;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.core.claim.ProtectionAction;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.BlockEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecartContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The Fabric callbacks that enforce claim protection.
 *
 * <p>Callbacks cover the common player paths: breaking, attacking, placing, using an item on a block, opening a
 * container, and interacting with or attacking an entity. The remaining vanilla gaps that carry no usable callback
 * are handled by the mixins in {@code com.dave.nusacore.mixin}.
 *
 * <p>Every callback checks the position that would change, not only the one that was clicked. Using an item on a
 * block can affect the neighbouring block, so a target in another chunk needs its own use grant; that closes the
 * border trick of standing in an unclaimed chunk and acting into a claim.
 *
 * <p>Every callback is silent on denial. Vanilla already plays the failed-action feedback, and a chat line per
 * blocked click would be noise. The callback returns the failing result, so the action never reaches the world.
 */
public final class ProtectionHooks {
    private ProtectionHooks() {
    }

    /** Registers every protection callback. Called once from the server entrypoint. */
    public static void install() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            ClaimProtection protection = ProtectionRuntime.get();
            if (protection == null || !(level instanceof ServerLevel serverLevel)
                    || !(player instanceof ServerPlayer serverPlayer)) {
                return true;
            }
            return protection.canModify(serverPlayer, serverLevel, pos, ProtectionAction.BUILD);
        });

        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                checkBlock(player, level, pos, ProtectionAction.BUILD));

        UseBlockCallback.EVENT.register(ProtectionHooks::useBlock);

        // The newer interaction events fire for the same click on current Fabric API. Subscribing to both means a
        // version that routes only one of them still enforces the same decision; a duplicate PASS costs nothing and a
        // duplicate FAIL is the same refusal.
        BlockEvents.USE_ITEM_ON.register((stack, state, level, pos, player, hand, hitResult) ->
                useOnBlockAt(player, level, pos, hitResult, hand));
        BlockEvents.USE_WITHOUT_ITEM.register((state, level, pos, player, hitResult) ->
                useOnBlockAt(player, level, pos, hitResult, InteractionHand.MAIN_HAND));

        UseItemCallback.EVENT.register((player, level, hand) -> useItem(player, level, hand));

        UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) ->
                checkEntity(player, level, entity, true));

        AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) ->
                checkEntity(player, level, entity, false));

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            ClaimProtection protection = ProtectionRuntime.get();
            if (protection == null || !(entity.level() instanceof ServerLevel level)) {
                return true;
            }
            return protection.canDamage(level, entity, source);
        });
    }

    private static InteractionResult useBlock(Player player, Level level, InteractionHand hand,
            BlockHitResult hitResult) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        return useOnBlock(serverPlayer, serverLevel, hand, hitResult);
    }

    /** Shared entry for the item-on-block and without-item events, which pass the position directly. */
    private static InteractionResult useOnBlockAt(Player player, Level level, BlockPos pos, BlockHitResult hitResult,
            InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        return useOnBlock(serverPlayer, serverLevel, pos, hitResult, hand);
    }

    private static InteractionResult useOnBlock(ServerPlayer player, ServerLevel level, InteractionHand hand,
            BlockHitResult hitResult) {
        return useOnBlock(player, level, hitResult.getBlockPos(), hitResult, hand);
    }

    private static InteractionResult useOnBlock(ServerPlayer player, ServerLevel level, BlockPos clicked,
            BlockHitResult hitResult, InteractionHand hand) {
        BlockPos affected = clicked.relative(hitResult.getDirection());
        ProtectionAction clickedAction = isContainer(level, clicked)
                ? ProtectionAction.CONTAINERS
                : ProtectionAction.USE;
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return InteractionResult.PASS;
        }
        if (!protection.canUseAcrossBorder(player, level, clicked, affected, clickedAction)) {
            return InteractionResult.FAIL;
        }
        // Placing a block is a build action on the position it will occupy, whatever chunk the clicked block is in.
        if (player.getItemInHand(hand).getItem() instanceof BlockItem
                && !protection.canModify(player, level, affected, ProtectionAction.BUILD)) {
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    private static InteractionResult useItem(Player player, Level level, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        HitResult hit = serverPlayer.pick(serverPlayer.blockInteractionRange(), 0.0f, false);
        if (hit instanceof BlockHitResult blockHit) {
            return useOnBlock(serverPlayer, serverLevel, hand, blockHit);
        }
        return InteractionResult.PASS;
    }

    private static InteractionResult checkBlock(Player player, Level level, BlockPos pos, ProtectionAction action) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        return canInteract(serverPlayer, serverLevel, pos, action)
                ? InteractionResult.PASS
                : InteractionResult.FAIL;
    }

    private static InteractionResult checkEntity(Player player, Level level, Entity entity, boolean use) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        // This slice does not add a PvP ban. Player-versus-player damage and interaction stay vanilla.
        if (entity instanceof Player) {
            return InteractionResult.PASS;
        }
        ProtectionAction action;
        if (use) {
            action = entity instanceof AbstractMinecartContainer
                    ? ProtectionAction.CONTAINERS
                    : ProtectionAction.USE;
        } else {
            action = ProtectionAction.BUILD;
        }
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return InteractionResult.PASS;
        }
        // The affected position is the entity's own block, not the player's, so riding or reaching across a border
        // cannot move an entity or open a container inside a claim.
        return protection.canInteract(serverPlayer, serverLevel, entity.blockPosition(), action)
                ? InteractionResult.PASS
                : InteractionResult.FAIL;
    }

    private static boolean canInteract(ServerPlayer player, ServerLevel level, BlockPos pos, ProtectionAction action) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return true;
        }
        return protection.canInteract(player, level, pos, action);
    }

    private static boolean isContainer(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof Container;
    }
}
