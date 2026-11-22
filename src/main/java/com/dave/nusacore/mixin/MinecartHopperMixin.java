package com.dave.nusacore.mixin;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.server.protection.ProtectionRuntime;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Stops a hopper minecart from collecting items that belong to a claim it is not part of.
 *
 * <p>The minecart's own {@code suckInItems} calls the block-hopper helper first and then, when that returned false,
 * continues to collect item entities itself. The block-hopper mixin alone would therefore only block half of it, so
 * this injection cancels the whole method at its head.
 */
@Mixin(MinecartHopper.class)
abstract class MinecartHopperMixin {
    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true)
    private void nusacore$protectSuck(CallbackInfoReturnable<Boolean> callback) {
        MinecartHopper minecart = (MinecartHopper) (Object) this;
        ClaimProtection protection = ProtectionRuntime.get();
        if (protection == null) {
            return;
        }
        Level level = minecart.level();
        BlockPos minecartPos = minecart.blockPosition();
        List<BlockPos> sources = new ArrayList<>();
        sources.add(minecartPos);
        sources.add(minecartPos.above());
        for (ItemEntity item : HopperBlockEntity.getItemsAtAndAbove(level, minecart)) {
            sources.add(item.blockPosition());
        }
        // 1.21.1 has a second vanilla path after the shared helper: direct pickup from the cart's inflated box.
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
                minecart.getBoundingBox().inflate(0.25, 0.0, 0.25), EntitySelector.ENTITY_STILL_ALIVE)) {
            sources.add(item.blockPosition());
        }
        if (!protection.canHopper(level, minecartPos, sources)) {
            callback.setReturnValue(false);
        }
    }
}
