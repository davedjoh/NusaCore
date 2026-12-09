package com.dave.nusacore.mixin;

import com.dave.nusacore.server.protection.PlayerMutationContext;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.server.quest.QuestSignalRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Checks the actual placement position, including the second half of a bed, before any write. */
@Mixin(BlockItem.class)
abstract class BlockItemPlacementMixin {
    @WrapOperation(method = "place", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/BlockItem;placeBlock(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean nusacore$protectPlacement(BlockItem item, BlockPlaceContext placement, BlockState state,
            Operation<Boolean> operation) {
        BlockPos target = placement.getClickedPos();
        // Beds also write a horizontal head after placeBlock; deny both before either half is placed.
        if (!PlayerMutationContext.canBuild(placement.getPlayer(), placement.getLevel(), target)
                || state.getBlock() instanceof BedBlock && !PlayerMutationContext.canBuild(placement.getPlayer(),
                        placement.getLevel(), target.relative(state.getValue(BedBlock.FACING)))) {
            return false;
        }
        return operation.call(item, placement, state);
    }

    /**
     * Feeds a successful placement to the quest engine.
     *
     * <p>This hook lives in the placement mixin because Mixin applies one class per target: the protect wrap above and
     * this counter both need the same {@code place} call, and a second BlockItem mixin would be silently ignored.
     */
    @Inject(method = "place", at = @At("RETURN"))
    private void nusacore$countPlacement(BlockPlaceContext placement, CallbackInfoReturnable<InteractionResult> callback) {
        if (!callback.getReturnValue().consumesAction()
                || placement.getLevel().isClientSide()
                || !(placement.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        BlockItem placed = (BlockItem) (Object) this;
        QuestSignalRuntime.signal(player, QuestObjectiveKind.BLOCK_PLACE,
                BuiltInRegistries.BLOCK.getKey(placed.getBlock()).toString());
    }
}