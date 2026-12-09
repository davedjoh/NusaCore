package com.dave.nusacore.server.quest;

import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.message.QuestHelpText;
import com.dave.nusacore.core.message.QuestText;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestProgress;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestReward;
import com.dave.nusacore.core.quest.QuestScope;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.server.claim.PlayerIdentityResolver;
import com.dave.nusacore.server.command.Suggestions;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The player-facing quest commands.
 *
 * <p>Each subcommand checks its own permission node, builds a {@link QuestRequest}, and renders the answer. Every rule
 * — eligibility, the split, the once-only payout, guild membership — is decided by the repository inside its write
 * transaction, so a command cannot approve something the stored state would refuse.
 */
public final class QuestCommands {
    public static final String COMMAND = "quest";

    /** The literal that means "count any subject". A missing subject never means this. */
    static final String ANY_SUBJECT = "any";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<QuestService> quests;
    private final Supplier<GuildService> guilds;
    private final Function<CommandSourceStack, UUID> playerIdOf;
    private final Function<CommandSourceStack, MinecraftServer> serverOf;

    public QuestCommands(Supplier<QuestService> quests, Supplier<GuildService> guilds) {
        this(quests, guilds,
                source -> source.getPlayer() == null ? null : source.getPlayer().getUUID(),
                CommandSourceStack::getServer);
    }

    QuestCommands(Supplier<QuestService> quests, Supplier<GuildService> guilds,
            Function<CommandSourceStack, UUID> playerIdOf,
            Function<CommandSourceStack, MinecraftServer> serverOf) {
        this.quests = Objects.requireNonNull(quests, "quests");
        this.guilds = Objects.requireNonNull(guilds, "guilds");
        this.playerIdOf = Objects.requireNonNull(playerIdOf, "playerIdOf");
        this.serverOf = Objects.requireNonNull(serverOf, "serverOf");
    }

    /** Registers {@code /quest} unless another mod already owns the name. */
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
                .executes(this::list)
                .then(literal("help").executes(this::help))
                .then(literal("list").executes(this::list))
                .then(literal("info").executes(this::info))
                .then(literal("points").executes(this::points))
                .then(createNode())
                .then(literal("delete")
                        .then(text("title")
                                .suggests(Suggestions.questTitles(quests))
                                .executes(context -> delete(context,
                                        StringArgumentType.getString(context, "title")))))
                .then(grantNode())
                .then(editNode())
                .then(publishNode())
                .then(literal("board").executes(this::board))
                .then(contractMoveNode("take", PermissionNodes.QUEST_TAKE))
                .then(contractMoveNode("release", PermissionNodes.QUEST_TAKE))
                .then(contractMoveNode("cancel", PermissionNodes.QUEST_CANCEL));
    }

    /**
     * {@code /quest create <scope> <kind> any <target> <points> <scrip> <minContribution> <title...>} and
     * {@code /quest create <scope> <kind> <subject> <target> <points> <scrip> <minContribution> <title...>}.
     *
     * <p>The subject is a vanilla {@link net.minecraft.commands.arguments.ResourceLocationArgument}: a built-in type
     * the client already knows how to rebuild. A custom argument type was tried first and it broke every join, because
     * a type the serializer does not know aborts the command tree the server sends to a client.
     *
     * <p>"Count anything" is the literal {@code any}, not an omitted subject. An omitted subject is exactly the bug
     * that made a quest titled "kill chickens" advance on every kill.
     */
    private LiteralArgumentBuilder<CommandSourceStack> createNode() {
        return literal("create")
                .then(word("scope")
                        .suggests(Suggestions.enumNames(QuestScope.class))
                        .then(word("kind")
                                .suggests(Suggestions.enumNames(QuestObjectiveKind.class))
                                .then(literal(ANY_SUBJECT).then(createTail(context -> "")))
                                .then(RequiredArgumentBuilder
                                        .<CommandSourceStack, ResourceLocation>argument("subject",
                                                ResourceLocationArgument.id())
                                        .suggests(objectiveSubjects())
                                        .then(createTail(context -> ResourceLocationArgument.getId(context, "subject")
                                                .toString())))));
    }

    /** Everything after the subject, built once so the two subject branches cannot drift apart. */
    private RequiredArgumentBuilder<CommandSourceStack, Integer> createTail(
            Function<CommandContext<CommandSourceStack>, String> subjectOf) {
        return integer("target")
                .then(longArg("points")
                        .then(longArg("scrip")
                                .then(longArg("minContribution")
                                        .suggests(Suggestions.of(() -> List.of("0")))
                                        .then(text("title", context -> createFromContext(context, subjectOf))))));
    }

    private int createFromContext(CommandContext<CommandSourceStack> context,
            Function<CommandContext<CommandSourceStack>, String> subjectOf) {
        return create(context,
                StringArgumentType.getString(context, "scope"),
                StringArgumentType.getString(context, "kind"),
                subjectOf.apply(context),
                StringArgumentType.getString(context, "title"),
                IntegerArgumentType.getInteger(context, "target"),
                LongArgumentType.getLong(context, "points"),
                LongArgumentType.getLong(context, "scrip"),
                LongArgumentType.getLong(context, "minContribution"));
    }

    /**
     * Suggests the subject ids the chosen objective kind can match.
     *
     * <p>Only ids are suggested; {@code any} is a literal of its own, so Brigadier offers it alongside this argument
     * without either side having to know about the other.
     */
    private static SuggestionProvider<CommandSourceStack> objectiveSubjects() {
        return (context, builder) -> {
            String remaining = builder.getRemainingLowerCase();
            List<String> values = new ArrayList<>();
            String kindText = "";
            try {
                kindText = StringArgumentType.getString(context, "kind");
            } catch (IllegalArgumentException absent) {
                // The kind has not been typed yet, so there is nothing to narrow the list by.
            }
            Registry<?> registry = switch (kindText.trim().toUpperCase(Locale.ROOT)) {
                case "ENTITY_KILL", "ENTITY_BREED" -> BuiltInRegistries.ENTITY_TYPE;
                case "BLOCK_BREAK", "BLOCK_PLACE" -> BuiltInRegistries.BLOCK;
                case "ITEM_CRAFT", "ITEM_PICKUP", "ITEM_CONSUME" -> BuiltInRegistries.ITEM;
                default -> null;
            };
            if (registry != null) {
                for (ResourceLocation id : registry.keySet()) {
                    values.add(id.toString());
                }
            }
            for (String value : values) {
                if (value.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                    builder.suggest(value);
                }
            }
            return builder.buildFuture();
        };
    }

    /**
     * {@code /quest edit "title" <field> <value>}.
     *
     * <p>Titles are quoted because they contain spaces and the value often does too. The field is a literal, so the
     * parser knows whether the value is a number, a switch, or free text before it reads it. Editing keeps the id, so
     * progress survives; the reward fields edit one figure at a time and keep the rest.
     */
    private LiteralArgumentBuilder<CommandSourceStack> editNode() {
        return literal("edit")
                .then(string("title")
                        .suggests(Suggestions.quotedQuestTitles(quests))
                        .then(literal("title")
                                .then(string("value").executes(context -> edit(context, definition ->
                                        definition.withTitle(StringArgumentType.getString(context, "value"))))))
                        .then(literal("target")
                                .then(integer("value").executes(context -> edit(context, definition ->
                                        definition.withTarget(IntegerArgumentType.getInteger(context, "value"))))))
                        .then(literal("points")
                                .then(longArg("value").executes(context -> edit(context, definition ->
                                        definition.withReward(new QuestReward(
                                                LongArgumentType.getLong(context, "value"),
                                                definition.reward().scrip(), definition.reward().items(),
                                                definition.reward().shareItems()))))))
                        .then(literal("scrip")
                                .then(longArg("value").executes(context -> edit(context, definition ->
                                        definition.withReward(new QuestReward(
                                                definition.reward().points(),
                                                LongArgumentType.getLong(context, "value"),
                                                definition.reward().items(),
                                                definition.reward().shareItems()))))))
                        .then(literal("min")
                                .then(longArg("value").executes(context -> edit(context, definition ->
                                        definition.withMinContribution(
                                                LongArgumentType.getLong(context, "value"))))))
                        .then(literal("daily")
                                .then(literal("on").executes(context -> edit(context,
                                        definition -> definition.withDaily(true))))
                                .then(literal("off").executes(context -> edit(context,
                                        definition -> definition.withDaily(false)))))
                        .then(literal("active")
                                .then(literal("on").executes(context -> edit(context,
                                        definition -> definition.withActive(true))))
                                .then(literal("off").executes(context -> edit(context,
                                        definition -> definition.withActive(false))))));
    }

    /** Resolves the quoted title, applies one change to it, and reports the update. */
    private int edit(CommandContext<CommandSourceStack> context,
            Function<QuestDefinition, QuestDefinition> change) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_ADMIN)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        Optional<QuestDefinition> found = resolveQuest(service, source, StringArgumentType.getString(context, "title"));
        if (found.isEmpty()) return Command.SINGLE_SUCCESS;
        QuestDefinition next;
        try {
            next = change.apply(found.get());
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_REWARD_INVALID, invalid.getMessage()));
            return Command.SINGLE_SUCCESS;
        }
        service.apply(new QuestRequest.Update(next))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /** {@code /quest grant <player> <amount> <title...>}. */
    private LiteralArgumentBuilder<CommandSourceStack> grantNode() {
        return literal("grant")
                .then(word("player")
                        .suggests(Suggestions.onlinePlayers(serverOf))
                        .then(integer("amount")
                                .then(text("title")
                                        .suggests(Suggestions.questTitles(quests))
                                        .executes(context -> grant(context,
                                                StringArgumentType.getString(context, "player"),
                                                IntegerArgumentType.getInteger(context, "amount"),
                                                StringArgumentType.getString(context, "title"))))));
    }

    /**
     * {@code /quest publish <scrip> <kind> any <target> <title...>} and
     * {@code /quest publish <scrip> <kind> <subject> <target> <title...>}.
     *
     * <p>The shape mirrors {@code /quest create}, including the literal {@code any}, so the two ways of asking for work
     * read the same. The difference is the first argument: a contract's price is the publisher's money, not a config
     * value, so it is typed before anything else.
     */
    private LiteralArgumentBuilder<CommandSourceStack> publishNode() {
        return literal("publish")
                .then(longArg("scrip")
                        .then(word("kind")
                                .suggests(Suggestions.enumNames(QuestObjectiveKind.class))
                                .then(literal(ANY_SUBJECT).then(publishTail(context -> "")))
                                .then(RequiredArgumentBuilder
                                        .<CommandSourceStack, ResourceLocation>argument("subject",
                                                ResourceLocationArgument.id())
                                        .suggests(objectiveSubjects())
                                        .then(publishTail(context -> ResourceLocationArgument
                                                .getId(context, "subject").toString())))));
    }

    private RequiredArgumentBuilder<CommandSourceStack, Integer> publishTail(
            Function<CommandContext<CommandSourceStack>, String> subjectOf) {
        return integer("target").then(text("title", context -> publish(context, subjectOf.apply(context))));
    }

    /** One of the three moves a contract allows: take it, release it, or cancel it. */
    private LiteralArgumentBuilder<CommandSourceStack> contractMoveNode(String name, String permission) {
        return literal(name).then(text("title")
                .suggests(contractTitles())
                .executes(context -> contractMove(context, name, permission,
                        StringArgumentType.getString(context, "title"))));
    }

    /** The titles a move may name, from the cached board. */
    private SuggestionProvider<CommandSourceStack> contractTitles() {
        return Suggestions.of(() -> {
            QuestService service = quests.get();
            if (service == null) return List.of();
            return service.contracts().stream().map(QuestDefinition::title).distinct().toList();
        });
    }

    // ---------------------------------------------------------------------------------------------------------
    // Views
    // ---------------------------------------------------------------------------------------------------------

    /**
     * {@code /quest help}: the command list with clickable examples.
     *
     * <p>No permission is needed to read the help. The lines are filtered by what the caller may run, so a player never
     * sees an admin template that the server would refuse.
     */
    private int help(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        for (var line : QuestHelpText.lines(PermissionNodes.check(source, PermissionNodes.QUEST_TAKE),
                PermissionNodes.check(source, PermissionNodes.QUEST_PUBLISH),
                PermissionNodes.check(source, PermissionNodes.QUEST_ADMIN))) {
            source.sendSuccess(() -> line, false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_LIST)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        List<QuestDefinition> definitions = service.definitions();
        if (definitions.isEmpty()) {
            source.sendSuccess(() -> MessageText.component(Messages.QUEST_LIST_EMPTY), false);
            return Command.SINGLE_SUCCESS;
        }
        for (QuestDefinition definition : definitions) {
            source.sendSuccess(() -> QuestText.listEntry(definition), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private int info(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_INFO)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        UUID guildId = guildOf(player);
        List<QuestDefinition> definitions = service.definitions();
        if (definitions.isEmpty()) {
            source.sendSuccess(() -> MessageText.component(Messages.QUEST_LIST_EMPTY), false);
            return Command.SINGLE_SUCCESS;
        }
        for (QuestDefinition definition : definitions) {
            UUID owner = definition.guildScope() ? guildId : player;
            String scope = QuestText.scopeLabel(definition.scope());
            source.sendSuccess(() -> Messages.questInfoHeader(definition.title(), scope), false);
            source.sendSuccess(() -> Messages.questInfoObjective(
                    QuestText.objectiveSummary(definition.objective()), definition.target()), false);
            if (owner == null) {
                // A guild quest cannot count for a player with no guild. Showing it with the hint is better than
                // hiding it, because a player who cannot see the quest cannot know what to join a guild for.
                source.sendSuccess(() -> Messages.questInfoReward(QuestText.rewardSummary(definition)), false);
                source.sendSuccess(Messages::questInfoNoGuild, false);
                continue;
            }
            QuestProgress progress = owner == null ? null
                    : service.progress(definition.id(), owner, definition.cycleAt(Instant.now()));
            source.sendSuccess(() -> Messages.questInfoProgress(progress.progress(), definition.target()), false);
            source.sendSuccess(() -> Messages.questInfoReward(QuestText.rewardSummary(definition)), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private int points(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_INFO)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        UUID guildId = guildOf(player);
        long guildPoints = guildId == null ? 0L : service.guildPoints(guildId);
        source.sendSuccess(() -> Messages.questInfoPoints(service.playerPoints(player), guildPoints), false);
        return Command.SINGLE_SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Mutations
    // ---------------------------------------------------------------------------------------------------------

    private int create(CommandContext<CommandSourceStack> context, String scopeText, String kindText, String subjectText,
            String title, long target, long points, long scrip, long minContribution) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_ADMIN)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;

        QuestScope scope;
        QuestObjectiveKind kind;
        try {
            scope = QuestScope.valueOf(scopeText.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_TITLE_INVALID));
            return Command.SINGLE_SUCCESS;
        }
        try {
            kind = QuestObjectiveKind.valueOf(kindText.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_TITLE_INVALID));
            return Command.SINGLE_SUCCESS;
        }

        QuestObjective objective;
        try {
            objective = new QuestObjective(kind, subjectText == null ? "" : subjectText.trim());
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_SUBJECT_INVALID, subjectText));
            return Command.SINGLE_SUCCESS;
        }

        QuestDefinition definition;
        try {
            definition = new QuestDefinition(
                    UUID.randomUUID(),
                    scope,
                    title,
                    objective,
                    target,
                    new QuestReward(points, scrip, List.of(), false),
                    minContribution,
                    true,
                    false,
                    Instant.now());
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_REWARD_INVALID, invalid.getMessage()));
            return Command.SINGLE_SUCCESS;
        }
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        service.apply(new QuestRequest.Create(actor, definition)).whenComplete((result, failure) ->
                deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int delete(CommandContext<CommandSourceStack> context, String title) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_ADMIN)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        Optional<QuestDefinition> resolved = resolveQuest(service, source, title);
        if (resolved.isEmpty()) {
            return Command.SINGLE_SUCCESS;
        }
        service.apply(new QuestRequest.Delete(actor, resolved.get().id())).whenComplete((result, failure) ->
                deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int grant(CommandContext<CommandSourceStack> context, String playerName, long amount, String title) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_ADMIN)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        Optional<QuestDefinition> resolved = resolveQuest(service, source, title);
        if (resolved.isEmpty()) {
            return Command.SINGLE_SUCCESS;
        }
        MinecraftServer server = serverOf.apply(source);
        PlayerIdentityResolver.resolve(server, playerName).whenComplete((found, failure) ->
                deliver(source, () -> {
                    if (found == null || found.isEmpty()) {
                        source.sendFailure(MessageText.component(Messages.GUILD_TARGET_NOT_FOUND, playerName));
                        return;
                    }
                    service.apply(new QuestRequest.Grant(actor, found.get(), resolved.get().id(), amount))
                            .whenComplete((result, applyFailure) ->
                                    deliver(source, () -> report(source, result, applyFailure)));
                }));
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Publishes a contract: the reward leaves the publisher's wallet in the same transaction that writes the row.
     */
    private int publish(CommandContext<CommandSourceStack> context, String subject) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_PUBLISH)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        QuestObjectiveKind kind;
        try {
            kind = QuestObjectiveKind.valueOf(
                    StringArgumentType.getString(context, "kind").trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_SUBJECT_INVALID,
                    StringArgumentType.getString(context, "kind")));
            return Command.SINGLE_SUCCESS;
        }
        QuestRequest request;
        try {
            request = new QuestRequest.Publish(actor, StringArgumentType.getString(context, "title"), kind, subject,
                    IntegerArgumentType.getInteger(context, "target"),
                    LongArgumentType.getLong(context, "scrip"));
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.QUEST_REWARD_INVALID, invalid.getMessage()));
            return Command.SINGLE_SUCCESS;
        }
        service.apply(request).whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /** Lists the contracts nobody has taken yet. */
    private int board(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.QUEST_TAKE)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        List<QuestDefinition> open = service.contracts().stream().filter(QuestDefinition::open).toList();
        if (open.isEmpty()) {
            source.sendSuccess(() -> MessageText.component(Messages.QUEST_BOARD_EMPTY), false);
            return Command.SINGLE_SUCCESS;
        }
        for (QuestDefinition contract : open) {
            source.sendSuccess(() -> QuestText.boardEntry(contract), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    /** Take, release, or cancel: the same shape, with the permission and the request chosen by the subcommand. */
    private int contractMove(CommandContext<CommandSourceStack> context, String move, String permission, String title) {
        CommandSourceStack source = context.getSource();
        if (!require(source, permission)) return 0;
        QuestService service = quests.get();
        if (!ready(service, source)) return 0;
        UUID actor = playerIdOf.apply(source);
        if (actor == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        QuestRequest request = switch (move) {
            case "take" -> new QuestRequest.Take(actor, title);
            case "release" -> new QuestRequest.Release(actor, title);
            default -> new QuestRequest.Cancel(actor, title);
        };
        service.apply(request).whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Finds one quest by its title.
     *
     * <p>A player knows a quest by the title {@code /quest list} showed, not by its id, so the title is the handle a
     * command takes. Titles are not enforced unique, so an ambiguous title is refused instead of guessed: acting on the
     * wrong quest would delete someone's progress or pay the wrong reward.
     */
    private static Optional<QuestDefinition> resolveQuest(QuestService service, CommandSourceStack source,
            String title) {
        String wanted = title == null ? "" : title.trim();
        List<QuestDefinition> matches = service.definitions().stream()
                .filter(definition -> definition.title().equalsIgnoreCase(wanted))
                .toList();
        if (matches.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.QUEST_UNKNOWN, wanted));
            return Optional.empty();
        }
        if (matches.size() > 1) {
            source.sendFailure(MessageText.component(Messages.QUEST_AMBIGUOUS, wanted));
            return Optional.empty();
        }
        return Optional.of(matches.get(0));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Plumbing
    // ---------------------------------------------------------------------------------------------------------

    private UUID guildOf(UUID player) {
        GuildService service = guilds.get();
        if (service == null || !service.ready()) return null;
        return service.guildOf(player).map(Guild::id).orElse(null);
    }

    private static void report(CommandSourceStack source, QuestResult result, Throwable failure) {
        if (failure != null || result == null) {
            source.sendFailure(MessageText.component(Messages.QUEST_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Quest request could not be completed", failure);
            return;
        }
        if (result.changed()) {
            source.sendSuccess(() -> QuestText.of(result), false);
        } else {
            source.sendFailure(QuestText.of(result));
        }
    }

    private static boolean ready(QuestService service, CommandSourceStack source) {
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.QUEST_STORAGE_UNAVAILABLE));
            return false;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.QUEST_STORAGE_UNAVAILABLE : Messages.QUEST_STORAGE_LOADING));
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

    /**
     * The subject an objective is created with.
     *
     * <p>An empty subject is the {@code any} literal, and nothing else can produce one: a quest that counts every
     * block or every entity has to say so. That is the fix for a quest titled "kill chickens" that advanced on any
     * kill, because an omitted subject used to store exactly this empty value.
     */


    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> word(String name,
            Command<CommandSourceStack> command) {
        return word(name).executes(command);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> word(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, String>argument(name, StringArgumentType.word());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> text(String name,
            Command<CommandSourceStack> command) {
        return text(name).executes(command);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> text(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, String>argument(name, StringArgumentType.greedyString());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> string(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, String>argument(name, StringArgumentType.string());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> integer(String name,
            Command<CommandSourceStack> command) {
        return integer(name).executes(command);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> integer(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, Integer>argument(name, IntegerArgumentType.integer(1));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Long> longArg(String name,
            Command<CommandSourceStack> command) {
        return longArg(name).executes(command);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Long> longArg(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, Long>argument(name, LongArgumentType.longArg(0));
    }
}
