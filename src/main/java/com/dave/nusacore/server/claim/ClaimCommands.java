package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimResult;
import com.dave.nusacore.core.claim.ClaimService;
import com.dave.nusacore.core.claim.TrustedPermission;
import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;

/**
 * The player-facing claim commands: {@code /claim}, {@code /unclaim}, {@code /trust}, and {@code /untrust}.
 *
 * <p>Every command checks its permission node through {@link PermissionNodes}, which denies when no provider
 * answers. A successful line is sent only from the service future's completion, so a command never tells a player a
 * change succeeded before the durable commit and the cache update have both finished.
 *
 * <p>Trust is scoped. A bare {@code /trust <player>} grants all three access scopes (build, containers, use) and
 * nothing else: it never grants management. A scoped {@code /trust <player> <scope>} adds one scope to what the
 * player already has, and {@code /untrust <player> <scope>} removes only that scope.
 *
 * <p>Registration never replaces a command another mod already owns. A collision is logged once and NusaCore leaves
 * the existing command in place.
 *
 * <p>Administrator claims use {@code /claim admin} to create and {@code /claim admin remove} to remove any claim at
 * the current chunk. Both require {@link PermissionNodes#CLAIM_ADMIN}; the protection-bypass node is not enough.
 */
public final class ClaimCommands {
    public static final String CLAIM = "claim";
    public static final String UNCLAIM = "unclaim";
    public static final String TRUST = "trust";
    public static final String UNTRUST = "untrust";

    /** Every access scope a bare {@code /trust} grants. Management is deliberately absent. */
    static final Set<TrustedPermission> ALL_TRUST =
            Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS, TrustedPermission.USE);

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<ClaimService> services;
    private final Function<CommandSourceStack, ClaimActor> actorOf;

    /** Production constructor: the executing player and the chunk they stand in. */
    public ClaimCommands(Supplier<ClaimService> services) {
        this(services, source -> {
            ServerPlayer player = source.getPlayer();
            return player == null ? null : actorFor(player);
        });
    }

    /** Test constructor, so command shape and message ordering can be checked without a running server. */
    ClaimCommands(Supplier<ClaimService> services, Function<CommandSourceStack, ClaimActor> actorOf) {
        this.services = Objects.requireNonNull(services, "services");
        this.actorOf = Objects.requireNonNull(actorOf, "actorOf");
    }

    /** Registers all four commands unless the dispatcher already owns one of those names. */
    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        Objects.requireNonNull(dispatcher, "dispatcher");
        registerIfAbsent(dispatcher, CLAIM, claimBuilder());
        registerIfAbsent(dispatcher, UNCLAIM, unclaimBuilder());
        registerIfAbsent(dispatcher, TRUST, trustBuilder());
        registerIfAbsent(dispatcher, UNTRUST, untrustBuilder());
    }

    /** The {@code /claim} tree, exposed for shape tests. */
    public LiteralArgumentBuilder<CommandSourceStack> claimBuilder() {
        return literal(CLAIM)
                .executes(this::claimPlayer)
                .then(literal("info").executes(this::info))
                .then(literal("border").executes(this::border))
                .then(literal("area")
                        .then(integer("x1")
                                .then(integer("z1")
                                        .then(integer("x2")
                                                .then(integer("z2").executes(this::claimArea))))))
                .then(literal("admin")
                        .executes(this::claimAdmin)
                        .then(literal("remove").executes(this::removeAdmin)));
    }

    /** The {@code /unclaim} tree, exposed for shape tests. */
    public LiteralArgumentBuilder<CommandSourceStack> unclaimBuilder() {
        return literal(UNCLAIM).executes(this::unclaim);
    }

    /** The {@code /trust} tree, exposed for shape tests. */
    public LiteralArgumentBuilder<CommandSourceStack> trustBuilder() {
        return literal(TRUST)
                .then(argumentOf("player")
                        .suggests(com.dave.nusacore.server.command.Suggestions.onlinePlayers(
                                CommandSourceStack::getServer))
                        .executes(context -> trust(context, ALL_TRUST))
                        .then(scopedArgument(this::trustWithScope)));
    }

    /** The {@code /untrust} tree, exposed for shape tests. */
    public LiteralArgumentBuilder<CommandSourceStack> untrustBuilder() {
        return literal(UNTRUST)
                .then(argumentOf("player")
                        .suggests(com.dave.nusacore.server.command.Suggestions.onlinePlayers(
                                CommandSourceStack::getServer))
                        .executes(context -> untrust(context, null))
                        .then(scopedArgument(this::untrustWithScope)));
    }

    /** The optional {@code <scope>} argument, shared by trust and untrust. */
    private static RequiredArgumentBuilder<CommandSourceStack, String> scopedArgument(
            Command<CommandSourceStack> action) {
        return argumentOf("scope")
                .suggests((context, builder) -> suggestScopes(builder))
                .executes(action);
    }

    private int claimPlayer(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_CREATE)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        service.claimPlayer(actor.player(), actor.key())
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Reports one chunk's state and never changes it.
     *
     * <p>It is gated by the claim-create node, so a server that has not granted claims to a player cannot be probed
     * by them. Readiness is answered separately from ownership: while claims load, or when claim storage is
     * unavailable, the answer is "unknown" rather than "unclaimed".
     */
    private int info(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_CREATE)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            // No session at all: claims cannot be answered either, and wilderness must not be assumed.
            source.sendFailure(Messages.claimReadyUnavailable());
            return 0;
        }
        ClaimService.PositionState state = service.positionState(actor.key());
        if (state.messageKey().equals(Messages.CLAIM_READY_UNAVAILABLE)) {
            // Storage will not load, so the chunk's state is unknown rather than unclaimed.
            source.sendFailure(MessageText.component(state.messageKey(), state.arguments()));
            return 0;
        }
        source.sendSuccess(() -> MessageText.component(state.messageKey(), state.arguments()), false);
        if (state.suspended()) {
            // GQ-050: the suspension has to be visible where the player looks, not only where protection refuses.
            source.sendSuccess(() -> MessageText.component(Messages.CLAIM_SUSPENDED), false);
        }
        if (state.messageKey().equals(Messages.CLAIM_OWNED_NONE)) {
            // A player who forgot where their one claim is must not have to walk the world to find it.
            service.ownClaimOf(actor.player()).ifPresent(own -> source.sendSuccess(
                    () -> MessageText.component(Messages.CLAIM_ELSEWHERE,
                            own.key().chunkX() + ", " + own.key().chunkZ(),
                            ClaimMenuText.dimension(own.key().dimension())), false));
        }
        // The trust list is the owner's business; the menu already shows it, and the same node that can remove an
        // admin claim can read it here.
        boolean mayReadTrusted = state.messageKey().equals(Messages.CLAIM_OWNED)
                ? state.arguments().length > 0 && state.arguments()[0].equals(actor.player().toString())
                : PermissionNodes.check(source, PermissionNodes.CLAIM_ADMIN);
        if (!state.trusted().isEmpty() && mayReadTrusted) {
            // Names, not ids: the list is for the owner to read, and the menu already shows the same people by name.
            String trusted = String.join(", ", state.trusted().stream()
                    .map(id -> com.dave.nusacore.server.PlayerNames.of(source.getServer(), id)).toList());
            source.sendSuccess(() -> Messages.claimOwnedTrusted(trusted), false);
        }
        service.allowanceStatus(actor.player()).ifPresent(status -> source.sendSuccess(
                () -> MessageText.component(Messages.CLAIM_ALLOWANCE,
                        status.claimed(), status.freeBlocks(), status.pricePerBlock()), false));
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Claims an explicit rectangle: {@code /claim area <x1> <z1> <x2> <z2>}.
     *
     * <p>The two corners may be given in any order and the rectangle is full height, the same shape a claim always
     * has. This is what makes a claim a plot rather than a chunk: a player can claim 10x20 if that is what they want,
     * and the free allowance is spent by area rather than by whole chunks.
     */
    private int claimArea(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_CREATE)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        int firstX = IntegerArgumentType.getInteger(context, "x1");
        int firstZ = IntegerArgumentType.getInteger(context, "z1");
        int secondX = IntegerArgumentType.getInteger(context, "x2");
        int secondZ = IntegerArgumentType.getInteger(context, "z2");
        ClaimKey key;
        try {
            key = ClaimKey.between(actor.key().dimension(), firstX, firstZ, secondX, secondZ);
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.CLAIM_AREA_INVALID));
            return Command.SINGLE_SUCCESS;
        }
        service.claimPlayer(actor.player(), key)
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Toggles the particle outline of nearby claims for the executing player.
     *
     * <p>Read-only and gated by the claim-create node, like {@code /claim info}, so a server that has not granted
     * claims to a player does not hand them a way to map everyone's land either.
     */
    private int border(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_CREATE)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        boolean on = ClaimBorderRuntime.toggle(actor.player());
        String key = on ? Messages.CLAIM_BORDER_ON : Messages.CLAIM_BORDER_OFF;
        source.sendSuccess(() -> MessageText.component(key), false);
        return Command.SINGLE_SUCCESS;
    }

    private int claimAdmin(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_ADMIN)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        service.claimAdmin(actor.key())
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int removeAdmin(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_ADMIN)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        service.removeAdmin(actor.key())
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int unclaim(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_UNCLAIM)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        service.unclaimPlayer(actor.player(), actor.key())
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int trustWithScope(CommandContext<CommandSourceStack> context) {
        Set<TrustedPermission> permissions = scopeOf(context);
        if (permissions == null) {
            return 0;
        }
        return trust(context, permissions);
    }

    private int untrustWithScope(CommandContext<CommandSourceStack> context) {
        Set<TrustedPermission> permissions = scopeOf(context);
        if (permissions == null) {
            return 0;
        }
        return untrust(context, permissions);
    }

    private int trust(CommandContext<CommandSourceStack> context, Set<TrustedPermission> permissions) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_TRUST)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        String input = getString(context, "player");
        Set<TrustedPermission> granted = Set.copyOf(EnumSet.copyOf(permissions));
        PlayerIdentityResolver.resolve(source.getServer(), input)
                .thenCompose(target -> target
                        .map(uuid -> service.trust(actor.player(), actor.key(), uuid, granted))
                        .orElseGet(() -> CompletableFuture.completedFuture(
                                ClaimResult.failure(Messages.CLAIM_PLAYER_NOT_FOUND, input))))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Removes trust.
     *
     * @param permissions the scopes to remove, or {@code null} to remove the player from the trusted list entirely
     */
    private int untrust(CommandContext<CommandSourceStack> context, Set<TrustedPermission> permissions) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CLAIM_TRUST)) {
            return 0;
        }
        ClaimActor actor = actorOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        ClaimService service = services.get();
        if (service == null) {
            source.sendFailure(Messages.claimStorageUnavailable());
            return 0;
        }
        String input = getString(context, "player");
        Set<TrustedPermission> removed = permissions == null ? null : Set.copyOf(EnumSet.copyOf(permissions));
        PlayerIdentityResolver.resolve(source.getServer(), input)
                .thenCompose(target -> target
                        .map(uuid -> removed == null
                                ? service.untrust(actor.player(), actor.key(), uuid)
                                : service.untrust(actor.player(), actor.key(), uuid, removed))
                        .orElseGet(() -> CompletableFuture.completedFuture(
                                ClaimResult.failure(Messages.CLAIM_PLAYER_NOT_FOUND, input))))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /** Reads the optional scope argument, or reports the shared unknown-scope message. */
    private static Set<TrustedPermission> scopeOf(CommandContext<CommandSourceStack> context) {
        String scope = getString(context, "scope").toLowerCase(Locale.ROOT);
        Set<TrustedPermission> permissions = switch (scope) {
            case "build" -> Set.of(TrustedPermission.BUILD);
            case "containers" -> Set.of(TrustedPermission.CONTAINERS);
            case "use" -> Set.of(TrustedPermission.USE);
            default -> null;
        };
        if (permissions == null) {
            context.getSource().sendFailure(Messages.claimTrustScope());
        }
        return permissions;
    }

    private static CompletableFuture<Suggestions> suggestScopes(SuggestionsBuilder builder) {
        builder.suggest(TrustedPermission.BUILD.token());
        builder.suggest(TrustedPermission.CONTAINERS.token());
        builder.suggest(TrustedPermission.USE.token());
        return builder.buildFuture();
    }

    private static boolean require(CommandSourceStack source, String node) {
        if (PermissionNodes.check(source, node)) {
            return true;
        }
        source.sendFailure(Messages.noPermission());
        return false;
    }

    private static void report(CommandSourceStack source, ClaimResult result, Throwable failure) {
        if (failure != null || result == null) {
            source.sendFailure(Messages.claimStorageError());
            return;
        }
        Component message = MessageText.component(result.messageKey(), result.arguments());        if (result.ok()) {
            source.sendSuccess(() -> message, false);
        } else {
            source.sendFailure(message);
        }
    }

    private static void deliver(CommandSourceStack source, Runnable task) {
        MinecraftServer server = source.getServer();
        if (server == null) {
            task.run();
        } else {
            server.execute(task);
        }
    }

    private static ClaimActor actorFor(ServerPlayer player) {
        // The command claims the whole vanilla chunk the player stands in. Free-form rectangles use /claim area,
        // so a player who only types /claim gets the familiar 16x16 plot.
        return new ClaimActor(player.getUUID(), ClaimKeys.chunkAt(player));
    }

    private void registerIfAbsent(CommandDispatcher<CommandSourceStack> dispatcher, String name,
            LiteralArgumentBuilder<CommandSourceStack> builder) {
        if (dispatcher.getRoot().getChild(name) != null) {
            LOGGER.warn("Command /{} is already registered by another mod; NusaCore will not replace it", name);
            return;
        }
        dispatcher.register(builder);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> argumentOf(String name) {
        return RequiredArgumentBuilder.argument(name, word());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> integer(String name) {
        return RequiredArgumentBuilder.argument(name, IntegerArgumentType.integer());
    }
}
