package com.dave.nusacore.server.spawn;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Registers the permission-gated player-only command that moves the vanilla Overworld spawn. */
public final class SetLobbyCommand {
    public static final String NAME = "setlobby";

    public LiteralArgumentBuilder<CommandSourceStack> builder() {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(NAME).executes(this::execute);
    }

    private int execute(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        if (!PermissionNodes.check(player, PermissionNodes.SPAWN_SET_LOBBY)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        ServerLevel level = player.serverLevel();
        if (level.dimension() != Level.OVERWORLD) {
            source.sendFailure(Messages.setLobbyNotOverworld());
            return 0;
        }
        var pos = player.blockPosition();
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
            source.sendFailure(Messages.setLobbyOutOfBounds());
            return 0;
        }
        float yaw = player.getYRot();
        level.setDefaultSpawnPos(pos, yaw);
        source.sendSuccess(() -> Messages.setLobbySuccess(pos.getX(), pos.getY(), pos.getZ(), yaw), false);
        return Command.SINGLE_SUCCESS;
    }
}
