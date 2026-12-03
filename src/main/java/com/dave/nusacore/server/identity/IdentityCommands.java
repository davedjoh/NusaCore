package com.dave.nusacore.server.identity;

import com.dave.nusacore.core.identity.PlayerIdentity;
import com.dave.nusacore.core.identity.PlayerIdentityService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.server.command.Suggestions;
import com.dave.nusacore.server.storage.IdentityStorageLifecycle;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.LoggerFactory;

import java.time.Instant;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * {@code /nusaid}: the player-facing half of the identity system, and its administrator half.
 *
 * <p>{@code /nusaid} prints the caller's own id, creating it on first use if the join hook has not caught up yet.
 * {@code /nusaid look <player>} answers "who is this", which is the question the identity exists to answer after a
 * rename. {@code /nusaid relink} and {@code /nusaid revoke} are the repair tools and are deliberately gated behind a
 * node no other node implies.
 *
 * <p>Nothing here moves money, claims or guild rows. A relink moves the account link only; the documentation says so
 * in plain words because an administrator will assume otherwise.
 */
public final class IdentityCommands {
    public static final String COMMAND = "nusaid";

    private IdentityCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LoggerFactory.getLogger("nusacore").warn("Command /{} is already registered; NusaCore will not replace it",
                    COMMAND);
            return;
        }
        dispatcher.register(builder());
    }

    /** The tree, exposed so a shape test can register it on a bare dispatcher. */
    public static LiteralArgumentBuilder<CommandSourceStack> builder() {
        return literal(COMMAND)
                .executes(IdentityCommands::own)
                .then(literal("look")
                        .then(argument("player", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests(Suggestions.onlinePlayers(CommandSourceStack::getServer))
                                .executes(IdentityCommands::look)))
                .then(literal("relink")
                        .then(argument("player", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests(Suggestions.onlinePlayers(CommandSourceStack::getServer))
                                .then(argument("nusaid", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(IdentityCommands::relink))))
                .then(literal("revoke")
                        .then(argument("nusaid", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(IdentityCommands::revoke)));
    }

    private static PlayerIdentityService service(CommandSourceStack source) {
        PlayerIdentityService service = IdentityStorageLifecycle.service().orElse(null);
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.IDENTITY_UNAVAILABLE));
        }
        return service;
    }

    private static int own(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.IDENTITY_VIEW)) {
            source.sendFailure(PermissionNodes.denied());
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(MessageText.component(Messages.PLAYERS_ONLY));
            return 0;
        }
        PlayerIdentityService service = service(source);
        if (service == null) return 0;
        String name = player.getGameProfile().getName();
        service.onJoin(player.getUUID(), name, Instant.now())
                .whenComplete((identity, failure) -> source.getServer().execute(() -> {
                    if (failure != null || identity.isEmpty()) {
                        source.sendFailure(MessageText.component(Messages.IDENTITY_UNAVAILABLE));
                        return;
                    }
                    PlayerIdentity value = identity.get();
                    source.sendSuccess(() -> MessageText.component(Messages.IDENTITY_OWN, value.nusaid()), false);
                }));
        return Command.SINGLE_SUCCESS;
    }

    private static int look(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.IDENTITY_VIEW)) {
            source.sendFailure(PermissionNodes.denied());
            return 0;
        }
        PlayerIdentityService service = service(source);
        if (service == null) return 0;
        String typed = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "player");
        ServerPlayer target = source.getServer().getPlayerList().getPlayerByName(typed);
        if (target == null) {
            source.sendFailure(MessageText.component(Messages.IDENTITY_LOOKUP_MISS, typed));
            return 0;
        }
        service.of(target.getUUID()).whenComplete((identity, failure) -> source.getServer().execute(() -> {
            if (failure != null) {
                source.sendFailure(MessageText.component(Messages.IDENTITY_UNAVAILABLE));
                return;
            }
            if (identity.isEmpty()) {
                source.sendFailure(MessageText.component(Messages.IDENTITY_LOOKUP_MISS, typed));
                return;
            }
            PlayerIdentity value = identity.get();
            source.sendSuccess(() -> MessageText.component(Messages.IDENTITY_LOOKUP_RESULT, typed, value.nusaid(),
                    String.valueOf(!value.active()), value.links().size()), false);
        }));
        return Command.SINGLE_SUCCESS;
    }

    private static int relink(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.IDENTITY_ADMIN)) {
            source.sendFailure(PermissionNodes.denied());
            return 0;
        }
        PlayerIdentityService service = service(source);
        if (service == null) return 0;
        String playerName = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "player");
        String typedId = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "nusaid");
        ServerPlayer target = source.getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            source.sendFailure(MessageText.component(Messages.IDENTITY_LOOKUP_MISS, playerName));
            return 0;
        }
        service.relink(target.getUUID(), typedId, Instant.now())
                .whenComplete((identity, failure) -> source.getServer().execute(() -> {
                    if (failure != null) {
                        source.sendFailure(MessageText.component(Messages.IDENTITY_UNAVAILABLE));
                        return;
                    }
                    if (identity.isEmpty()) {
                        source.sendFailure(MessageText.component(Messages.IDENTITY_INVALID, typedId));
                        return;
                    }
                    source.sendSuccess(() -> MessageText.component(Messages.IDENTITY_RELINKED, playerName,
                            identity.get().nusaid()), true);
                }));
        return Command.SINGLE_SUCCESS;
    }

    private static int revoke(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.IDENTITY_ADMIN)) {
            source.sendFailure(PermissionNodes.denied());
            return 0;
        }
        PlayerIdentityService service = service(source);
        if (service == null) return 0;
        String typedId = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "nusaid");
        service.revoke(typedId, Instant.now())
                .whenComplete((revoked, failure) -> source.getServer().execute(() -> {
                    if (failure != null) {
                        source.sendFailure(MessageText.component(Messages.IDENTITY_UNAVAILABLE));
                        return;
                    }
                    if (!Boolean.TRUE.equals(revoked)) {
                        source.sendFailure(MessageText.component(Messages.IDENTITY_REVOKE_NOOP, typedId));
                        return;
                    }                    source.sendSuccess(() -> MessageText.component(Messages.IDENTITY_REVOKED, typedId), true);
                }));
        return Command.SINGLE_SUCCESS;
    }
}
