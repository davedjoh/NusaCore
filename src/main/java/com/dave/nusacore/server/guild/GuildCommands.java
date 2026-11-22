package com.dave.nusacore.server.guild;

import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildRequest;
import com.dave.nusacore.core.guild.GuildResult;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.message.GuildText;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.server.claim.PlayerIdentityResolver;
import com.dave.nusacore.server.command.Suggestions;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The player-facing guild commands.
 *
 * <p>Each subcommand does three things and nothing else: checks its own permission node, builds a
 * {@link GuildRequest}, and renders the answer. Every rule Ã¢â‚¬â€ owner only, one guild per player, the member cap, the
 * price, the refund Ã¢â‚¬â€ is decided by the repository inside its write transaction, so a command cannot approve
 * something the stored state would refuse.
 *
 * <p>Ownership transfer and disband require a trailing {@code confirm}. GQ-022 requires a transfer to be explicit and
 * confirmed; the same two-step is applied to disband because it deletes the guild and refunds Scrip.
 */
public final class GuildCommands {
    public static final String COMMAND = "guild";
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<GuildService> services;
    private final Function<CommandSourceStack, UUID> playerIdOf;
    private final Function<CommandSourceStack, MinecraftServer> serverOf;

    public GuildCommands(Supplier<GuildService> services) {
        this(services,
                source -> source.getPlayer() == null ? null : source.getPlayer().getUUID(),
                CommandSourceStack::getServer);
    }

    GuildCommands(Supplier<GuildService> services, Function<CommandSourceStack, UUID> playerIdOf,
            Function<CommandSourceStack, MinecraftServer> serverOf) {
        this.services = Objects.requireNonNull(services, "services");
        this.playerIdOf = Objects.requireNonNull(playerIdOf, "playerIdOf");
        this.serverOf = Objects.requireNonNull(serverOf, "serverOf");
    }

    /** Registers {@code /guild} unless another mod already owns the name. */
    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LOGGER.warn("Command /{} is already registered; NusaCore will not replace it", COMMAND);
            return;
        }
        dispatcher.register(builder());
    }

    /** The command tree, exposed so a test can register it on a bare dispatcher. */
    public LiteralArgumentBuilder<CommandSourceStack> builder() {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(COMMAND)
                .executes(context -> info(context, null))
                .then(literal("info").executes(context -> info(context, null))
                        .then(word("guild", context -> info(context, StringArgumentType.getString(context, "guild")))
                                .suggests(guildNames())))
                .then(literal("list").executes(this::list))
                .then(literal("invites").executes(this::invites))
                .then(literal("create")
                        .then(word("name", context -> create(context, StringArgumentType.getString(context, "name")))))
                .then(literal("invite")
                        .then(word("player", context -> invite(context, StringArgumentType.getString(context, "player")))
                                .suggests(Suggestions.onlinePlayers(serverOf))))
                .then(literal("accept")
                        .then(word("guild", context -> accept(context, StringArgumentType.getString(context, "guild")))
                                .suggests(guildNames())))
                .then(literal("decline")
                        .then(word("guild", context -> decline(context, StringArgumentType.getString(context, "guild")))
                                .suggests(guildNames())))
                .then(literal("leave").executes(this::leave))
                .then(literal("kick")
                        .then(word("player", context -> kick(context, StringArgumentType.getString(context, "player")))
                                .suggests(Suggestions.onlinePlayers(serverOf))))
                .then(literal("transfer")
                        .then(word("player", context -> transferPrompt(context,
                                StringArgumentType.getString(context, "player")))
                                .suggests(Suggestions.onlinePlayers(serverOf))
                                .then(literal("confirm").executes(context -> transfer(context,
                                        StringArgumentType.getString(context, "player"))))))
                .then(literal("rename")
                        .then(word("name", context -> rename(context, StringArgumentType.getString(context, "name")))))
                .then(literal("describe")
                        .then(text("text", context -> describe(context, StringArgumentType.getString(context, "text")))))
                .then(literal("disband")
                        .executes(this::disbandPrompt)
                        .then(literal("confirm").executes(this::disband)));
    }

    /** Suggests the guilds that exist, read from the committed view only. */
    private com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> guildNames() {
        return Suggestions.of(() -> {
            GuildService service = services.get();
            if (service == null || !service.ready()) {
                return List.of();
            }
            return service.guilds().stream().map(Guild::name).toList();
        });
    }

    // ---------------------------------------------------------------------------------------------------------
    // Views
    // ---------------------------------------------------------------------------------------------------------

    private int info(CommandContext<CommandSourceStack> context, String name) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.GUILD_INFO)) return 0;
        GuildService service = services.get();
        if (!ready(service, source)) return 0;
        UUID viewer = playerIdOf.apply(source);
        if (viewer == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        Optional<Guild> guild = name == null ? service.guildOf(viewer) : service.guildByName(name);
        if (guild.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.GUILD_NO_GUILD));
            return 0;
        }
        Guild found = guild.get();
        source.sendSuccess(() -> GuildText.header(found), false);
        source.sendSuccess(() -> GuildText.owner(nameOf(source, found.ownerId())), false);
        if (!found.description().isBlank()) {
            source.sendSuccess(() -> GuildText.description(found), false);
        }
        source.sendSuccess(() -> GuildText.members(memberList(source, found)), false);
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.GUILD_LIST)) return 0;
        GuildService service = services.get();
        if (!ready(service, source)) return 0;
        List<Guild> guilds = service.guilds();
        if (guilds.isEmpty()) {
            source.sendSuccess(GuildText::listEmpty, false);
            return Command.SINGLE_SUCCESS;
        }
        for (Guild guild : guilds) {
            source.sendSuccess(() -> GuildText.listEntry(guild), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private int invites(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.GUILD_ACCEPT)) return 0;
        GuildService service = services.get();
        if (!ready(service, source)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        List<Guild> pending = service.invitesOf(player);
        if (pending.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.GUILD_NO_INVITE));
            return 0;
        }
        for (Guild guild : pending) {
            source.sendSuccess(() -> GuildText.inviteHint(guild.name()), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Mutations
    // ---------------------------------------------------------------------------------------------------------

    private int create(CommandContext<CommandSourceStack> context, String name) {
        return mutate(context, PermissionNodes.GUILD_CREATE, actor -> new GuildRequest.Create(actor, name,
                UUID.randomUUID(), UUID.randomUUID()), null);
    }

    private int rename(CommandContext<CommandSourceStack> context, String name) {
        return mutate(context, PermissionNodes.GUILD_MANAGE, actor -> new GuildRequest.Rename(actor, name,
                UUID.randomUUID()), null);
    }

    private int describe(CommandContext<CommandSourceStack> context, String text) {
        return mutate(context, PermissionNodes.GUILD_MANAGE, actor -> new GuildRequest.Describe(actor, text,
                UUID.randomUUID()), null);
    }

    private int leave(CommandContext<CommandSourceStack> context) {
        return mutate(context, PermissionNodes.GUILD_LEAVE, GuildRequest.Leave::new, null);
    }

    private int disband(CommandContext<CommandSourceStack> context) {
        return mutate(context, PermissionNodes.GUILD_DISBAND,
                actor -> new GuildRequest.Disband(actor, UUID.randomUUID()), null);
    }

    private int disbandPrompt(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.GUILD_DISBAND)) return 0;
        source.sendFailure(MessageText.component(Messages.GUILD_CONFIRM_DISBAND));
        return Command.SINGLE_SUCCESS;
    }

    private int transferPrompt(CommandContext<CommandSourceStack> context, String playerName) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.GUILD_TRANSFER)) return 0;
        source.sendFailure(MessageText.component(Messages.GUILD_CONFIRM_TRANSFER, playerName));
        return Command.SINGLE_SUCCESS;
    }

    private int invite(CommandContext<CommandSourceStack> context, String playerName) {
        return withTarget(context, PermissionNodes.GUILD_INVITE, playerName,
                target -> new GuildRequest.Invite(actorOf(context), target),
                (target, result) -> {
                    if (result.status() == GuildResult.Status.INVITED) {
                        notifyInvite(context, target, result);
                    }
                });
    }

    private int kick(CommandContext<CommandSourceStack> context, String playerName) {
        return withTarget(context, PermissionNodes.GUILD_KICK, playerName,
                target -> new GuildRequest.Kick(actorOf(context), target), null);
    }

    private int transfer(CommandContext<CommandSourceStack> context, String playerName) {
        return withTarget(context, PermissionNodes.GUILD_TRANSFER, playerName,
                target -> new GuildRequest.Transfer(actorOf(context), target), null);
    }

    private int accept(CommandContext<CommandSourceStack> context, String guildName) {
        return withGuild(context, PermissionNodes.GUILD_ACCEPT, guildName,
                (actor, guild) -> new GuildRequest.Accept(actor, guild.id()));
    }

    private int decline(CommandContext<CommandSourceStack> context, String guildName) {
        return withGuild(context, PermissionNodes.GUILD_ACCEPT, guildName,
                (actor, guild) -> new GuildRequest.Decline(actor, guild.id()));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Plumbing
    // ---------------------------------------------------------------------------------------------------------

    /** Runs a request that needs only the acting player. */
    private int mutate(CommandContext<CommandSourceStack> context, String permission,
            Function<UUID, GuildRequest> request, java.util.function.Consumer<GuildResult> after) {
        CommandSourceStack source = context.getSource();
        if (!require(source, permission)) return 0;
        GuildService service = services.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        service.apply(request.apply(actor)).whenComplete((result, failure) ->
                deliver(source, () -> report(source, result, failure, null, after)));
        return Command.SINGLE_SUCCESS;
    }

    /** Runs a request whose target is a player name resolved without blocking the game thread. */
    private int withTarget(CommandContext<CommandSourceStack> context, String permission, String playerName,
            Function<UUID, GuildRequest> request, java.util.function.BiConsumer<UUID, GuildResult> after) {
        CommandSourceStack source = context.getSource();
        if (!require(source, permission)) return 0;
        GuildService service = services.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        MinecraftServer server = serverOf.apply(source);
        PlayerIdentityResolver.resolve(server, playerName).whenComplete((resolved, failure) ->
                deliver(source, () -> {
                    if (resolved == null || resolved.isEmpty()) {
                        source.sendFailure(MessageText.component(Messages.GUILD_TARGET_NOT_FOUND, playerName));
                        return;
                    }
                    UUID target = resolved.get();
                    service.apply(request.apply(target)).whenComplete((result, applyFailure) ->
                            deliver(source, () -> report(source, result, applyFailure, playerName,
                                    after == null ? null : value -> after.accept(target, value))));
                }));
        return Command.SINGLE_SUCCESS;
    }

    /** Runs a request that names a guild, looked up in the committed view. */
    private int withGuild(CommandContext<CommandSourceStack> context, String permission, String guildName,
            java.util.function.BiFunction<UUID, Guild, GuildRequest> request) {
        CommandSourceStack source = context.getSource();
        if (!require(source, permission)) return 0;
        GuildService service = services.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        Optional<Guild> guild = service.guildByName(guildName);
        if (guild.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.GUILD_NO_INVITE));
            return 0;
        }
        service.apply(request.apply(actor, guild.get())).whenComplete((result, failure) ->
                deliver(source, () -> report(source, result, failure, null, null)));
        return Command.SINGLE_SUCCESS;
    }

    private UUID actorOf(CommandContext<CommandSourceStack> context) {
        UUID actor = playerIdOf.apply(context.getSource());
        if (actor == null) throw new IllegalStateException("player-only command");
        return actor;
    }

    private static void report(CommandSourceStack source, GuildResult result, Throwable failure, String targetName,
            java.util.function.Consumer<GuildResult> after) {
        if (failure != null || result == null) {
            source.sendFailure(MessageText.component(Messages.GUILD_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Guild request could not be completed", failure);
            return;
        }
        // The rules name a guild, not a player; the command is the only place that knows the target's name.
        GuildResult rendered = result.detail() == null && targetName != null
                ? new GuildResult(result.status(), result.guild(), result.amount(), targetName)
                : result;
        if (rendered.changed()) {
            source.sendSuccess(() -> GuildText.of(rendered), false);
        } else {
            source.sendFailure(GuildText.of(rendered));
        }
        if (after != null) after.accept(result);
    }

    private void notifyInvite(CommandContext<CommandSourceStack> context, UUID target, GuildResult result) {
        MinecraftServer server = serverOf.apply(context.getSource());
        if (server == null || result.guild() == null) return;
        ServerPlayer online = server.getPlayerList().getPlayer(target);
        if (online == null) return;
        server.execute(() -> online.sendSystemMessage(GuildText.inviteHint(result.guild().name())));
    }

    private String memberList(CommandSourceStack source, Guild guild) {
        List<String> names = new ArrayList<>();
        guild.membersInDisplayOrder().forEach((player, role) -> names.add(role == com.dave.nusacore.core.guild.GuildRole.OWNER
                ? nameOf(source, player) + "*"
                : nameOf(source, player)));
        return String.join(", ", names);
    }

    /** An online name, then the in-memory profile cache, then the raw id. Never a blocking lookup. */
    private String nameOf(CommandSourceStack source, UUID player) {
        MinecraftServer server = serverOf.apply(source);
        if (server == null) return player.toString();
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) return online.getName().getString();
        var cache = server.getProfileCache();
        return cache == null ? player.toString()
                : cache.get(player).map(GameProfile::getName).orElse(player.toString());
    }

    private static boolean ready(GuildService service, CommandSourceStack source) {
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.GUILD_STORAGE_UNAVAILABLE));
            return false;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.GUILD_STORAGE_UNAVAILABLE : Messages.GUILD_STORAGE_LOADING));
            return false;
        }
        return true;
    }

    private static boolean require(CommandSourceStack source, String permission) {
        if (PermissionNodes.check(source, permission)) return true;
        source.sendFailure(Messages.noPermission());
        return false;
    }

    private static void deliver(CommandSourceStack source, Runnable task) {
        MinecraftServer server = source.getServer();
        if (server == null) task.run(); else server.execute(task);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> word(
            String name, com.mojang.brigadier.Command<CommandSourceStack> command) {
        return com.mojang.brigadier.builder.RequiredArgumentBuilder
                .<CommandSourceStack, String>argument(name, StringArgumentType.word())
                .executes(command);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> text(
            String name, com.mojang.brigadier.Command<CommandSourceStack> command) {
        return com.mojang.brigadier.builder.RequiredArgumentBuilder
                .<CommandSourceStack, String>argument(name, StringArgumentType.greedyString())
                .executes(command);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }
}
