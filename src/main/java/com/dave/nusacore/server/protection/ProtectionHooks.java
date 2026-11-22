package com.dave.nusacore.server.protection;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.core.claim.ProtectionAction;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The Fabric callbacks that enforce claim protection.
 *
 * <p>Callbacks cover the common player paths: breaking, attacking, placing, using an item on a block, opening a
 * container, and interacting with or attacking an entity. The remaining vanilla gaps that carry no usable callback
 * are handled by the mixins in {@code com.dave.nusacore.mixin}.
 *
 * <p>The callbacks are installed only by the server entrypoint, so a missing protection instance inside a callback
 * means the server is running without a claim view Ã¢â‚¬â€ storage has not finished loading, or it failed. That answer is
 * deny, never allow: an unloaded world is not an unclaimed one.
 *
 * <p>Each callback judges the position that would change, not the one that was clicked. Placing a block is a build
 * action on the position the block will occupy, so a claimed support does not require a use grant when the block
 * lands in the wilderness; the reverse is also true, and a wilderness support cannot place into a claim.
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
            if (protection == null) {
                return false;
            }
            if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
                return true;
            }
            return protection.canModify(serverPlayer, serverLevel, pos, ProtectionAction.BUILD);
        });

        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                checkBlock(player, level, pos, ProtectionAction.BUILD));

        UseBlockCallback.EVENT.register(ProtectionHooks::useBlock);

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

    private static InteractionResult useOnBlock(ServerPlayer player, ServerLevel level, InteractionHand hand,
            BlockHitResult hitResult) {
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return InteractionResult.FAIL;
        }
        BlockPos clicked = hitResult.getBlockPos();
        BlockPos affected = clicked.relative(hitResult.getDirection());
        ItemStack held = player.getItemInHand(hand);

        // Placing a block is a build action on the position it will occupy. The clicked block is only a support, so
        // standing on a claimed block and placing into the wilderness is allowed, and standing outside and placing in
        // is not. Vanilla can still fall back to the support's own behaviour when the placement fails, so a support
        // that opens a menu or writes itself keeps its own scope.
        if (held.getItem() instanceof BlockItem) {
            if (!protection.canModify(player, level, affected, ProtectionAction.BUILD)) {
                return InteractionResult.FAIL;
            }
            // A click that really places a block never reaches the support's own behaviour. When the destination is
            // occupied the placement fails and vanilla falls back to the support, so the support's scope applies.
            BlockState destination = level.getBlockState(affected);
            if (destination.isAir() || destination.canBeReplaced()) {
                return InteractionResult.PASS;
            }
            return protection.canInteract(player, level, clicked, clickedAction(level, clicked, held))
                    ? InteractionResult.PASS
                    : InteractionResult.FAIL;
        }
        return protection.canUseAcrossBorder(player, level, clicked, affected, clickedAction(level, clicked, held))
                ? InteractionResult.PASS
                : InteractionResult.FAIL;
    }

    /**
     * The trust scope a right-click needs on the clicked block.
     *
     * <p>Most interactions are a use: opening a crafting table, flipping a lever, eating a slice of cake. A block
     * that opens a menu is a container interaction instead. Two kinds write the clicked block itself and therefore
     * need build: emptying or refilling a flower pot, and putting a candle on a cake.
     */
    private static ProtectionAction clickedAction(ServerLevel level, BlockPos pos, ItemStack held) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof FlowerPotBlock) {
            return ProtectionAction.BUILD;
        }
        if (state.getBlock() instanceof CandleCakeBlock && held.is(ItemTags.CANDLES)) {
            return ProtectionAction.BUILD;
        }
        return isContainer(level, pos, state) ? ProtectionAction.CONTAINERS : ProtectionAction.USE;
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
            return InteractionResult.FAIL;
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
            return false;
        }
        return protection.canInteract(player, level, pos, action);
    }

    /** True when the block opens a menu, which covers chests, furnaces, hoppers, and an ender chest alike. */
    private static boolean isContainer(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof EnderChestBlock) {
            // The ender chest opens the player's own inventory and carries no container block entity.
            return true;
        }
        Object blockEntity = level.getBlockEntity(pos);
        return blockEntity instanceof Container || blockEntity instanceof MenuProvider;
    }
}
