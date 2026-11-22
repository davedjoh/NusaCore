package com.dave.nusacore.mixin;

import com.dave.nusacore.server.protection.PlayerMutationContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Checks the actual placement position, including the second half of a bed, before any write. */
@Mixin(BlockItem.class)
abstract class BlockItemPlacementMixin {
    @WrapOperation(method = "place", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/BlockItem;placeBlock(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean nusacore$protectPlacement(BlockItem item, BlockPlaceContext placement, BlockState state,
            Operation<Boolean> original) {
        BlockPos target = placement.getClickedPos();
        // Beds also write a horizontal head after placeBlock; deny both before either half is placed.
        if (!PlayerMutationContext.canBuild(placement.getPlayer(), placement.getLevel(), target)
                || state.getBlock() instanceof BedBlock && !PlayerMutationContext.canBuild(placement.getPlayer(),
                        placement.getLevel(), target.relative(state.getValue(BedBlock.FACING)))) {
            return false;
        }
        return original.call(item, placement, state);
    }
}