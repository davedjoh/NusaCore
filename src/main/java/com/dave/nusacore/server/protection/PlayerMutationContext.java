package com.dave.nusacore.server.protection;

import com.dave.nusacore.core.claim.ClaimProtection;
import com.dave.nusacore.core.claim.ProtectionAction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Attributes synchronous item-driven block writes to their server player, including secondary writes. */
public final class PlayerMutationContext {
    private static final ThreadLocal<ServerPlayer> ACTOR = new ThreadLocal<>();

    private PlayerMutationContext() {
    }

    public static ServerPlayer enter(Player player, Level level) {
        ServerPlayer previous = ACTOR.get();
        if (player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel) {
            ACTOR.set(serverPlayer);
        }
        return previous;
    }

    public static void restore(ServerPlayer previous) {
        ACTOR.set(previous);
    }

    public static boolean canWrite(ResourceKey<Level> dimension, BlockPos pos) {
        ServerPlayer actor = ACTOR.get();
        if (actor == null) {
            return true;
        }
        ClaimProtection protection = ProtectionRuntime.get();
        return protection != null && protection.canModify(actor, dimension.location().toString(), pos, ProtectionAction.BUILD);
    }

    public static boolean canBuild(Player player, Level level, BlockPos pos) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(level instanceof ServerLevel)) {
            return true;
        }
        ClaimProtection protection = ProtectionRuntime.get();
        return protection != null && protection.canModify(serverPlayer, level, pos, ProtectionAction.BUILD);
    }
}