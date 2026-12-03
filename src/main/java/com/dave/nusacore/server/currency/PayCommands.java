package com.dave.nusacore.server.currency;

import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.currency.CurrencyTransferResult;
import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.identity.PlayerIdentity;
import com.dave.nusacore.core.identity.PlayerIdentityService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.server.command.Suggestions;
import com.dave.nusacore.server.storage.GuildStorageLifecycle;
import com.dave.nusacore.server.storage.IdentityStorageLifecycle;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;

/**
 * {@code /pay <player> <amount>}: one player hands Scrip to another.
 *
 * <p>The command asks twice on purpose. The first form prints the receiver's profile and a clickable confirmation
 * that repeats the player, the amount, the receiver's UUID and a one-time operation id; only that second command writes
 * anything. A mistyped amount is therefore one message away from being abandoned instead of a completed transfer, and
 * the payment lands on the player who was displayed even if the name is reused in the meantime.
 *
 * <p>The receiver must be online. Player names are not unique across a rename on this server ({@code online-mode=false}),
 * so a name is only a safe address while that player is connected and the server can resolve it to a UUID.
 */
public final class PayCommands {
    public static final String COMMAND = "pay";
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<CurrencyService> currency;
    private final Supplier<PlayerIdentityService> identities;
    private final Supplier<GuildService> guilds;
    private final Function<CommandSourceStack, UUID> playerIdOf;
    private final Function<CommandSourceStack, Function<String, Optional<UUID>>> onlinePlayerLookup;
    private final Function<CommandSourceStack, Function<UUID, Optional<UUID>>> onlineByIdLookup;

    public PayCommands(Supplier<CurrencyService> currency) {
        this(currency,
                () -> IdentityStorageLifecycle.service().orElse(null),
                () -> GuildStorageLifecycle.service().orElse(null),
                source -> source.getPlayer() == null ? null : source.getPlayer().getUUID(),
                source -> name -> {
                    MinecraftServer server = source.getServer();
                    ServerPlayer player = server == null ? null : server.getPlayerList().getPlayerByName(name);
                    return player == null ? Optional.empty() : Optional.of(player.getUUID());
                },
                source -> id -> {
                    MinecraftServer server = source.getServer();
                    ServerPlayer player = server == null ? null : server.getPlayerList().getPlayer(id);
                    return player == null ? Optional.empty() : Optional.of(player.getUUID());
                });
    }

    PayCommands(Supplier<CurrencyService> currency, Supplier<PlayerIdentityService> identities,
            Supplier<GuildService> guilds, Function<CommandSourceStack, UUID> playerIdOf,
            Function<CommandSourceStack, Function<String, Optional<UUID>>> onlinePlayerLookup,
            Function<CommandSourceStack, Function<UUID, Optional<UUID>>> onlineByIdLookup) {
        this.currency = Objects.requireNonNull(currency, "currency");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.guilds = Objects.requireNonNull(guilds, "guilds");
        this.playerIdOf = Objects.requireNonNull(playerIdOf, "playerIdOf");
        this.onlinePlayerLookup = Objects.requireNonNull(onlinePlayerLookup, "onlinePlayerLookup");
        this.onlineByIdLookup = Objects.requireNonNull(onlineByIdLookup, "onlineByIdLookup");
    }

    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LOGGER.warn("Command /{} is already registered; NusaCore will not replace it", COMMAND);
            return;
        }
        dispatcher.register(builder());
    }

    public LiteralArgumentBuilder<CommandSourceStack> builder() {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(COMMAND)
                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("player", word())
                        .suggests(Suggestions.onlinePlayers(CommandSourceStack::getServer))
                        .then(RequiredArgumentBuilder.<CommandSourceStack, Long>argument("amount",
                                        LongArgumentType.longArg(1))
                                .executes(this::prompt)
                                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("confirm")
                                        .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument(
                                                        "operation", word())
                                                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument(
                                                                "receiver", word())
                                                        .executes(this::confirm))))));
    }

    /** The first half: nothing moves, the player sees who they are about to pay and clicks to agree. */
    private int prompt(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CURRENCY_PAY)) return 0;
        UUID sender = playerIdOf.apply(source);
        if (sender == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        CurrencyService service = currency.get();
        if (!ready(service, source)) return 0;
        long amount = LongArgumentType.getLong(context, "amount");
        String typed = getString(context, "player");
        Optional<UUID> target = onlinePlayerLookup.apply(source).apply(typed);
        if (target.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_TARGET_OFFLINE));
            return 0;
        }
        UUID receiver = target.orElseThrow();
        if (receiver.equals(sender)) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_PAY_SELF));
            return 0;
        }
        var balance = service.balance(sender);
        if (balance.isEmpty()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.CURRENCY_STORAGE_UNAVAILABLE : Messages.CURRENCY_STORAGE_LOADING));
            return 0;
        }
        if (balance.getAsLong() < amount) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_PAY_NOT_ENOUGH,
                    amount, balance.getAsLong()));
            return 0;
        }

        PlayerIdentityService identityService = identities.get();
        UUID operationId = UUID.randomUUID();
        CompletableFuture<Optional<PlayerIdentity>> identity = identityService == null
                ? CompletableFuture.completedFuture(Optional.empty())
                : identityService.of(receiver);
        identity.whenComplete((value, failure) -> deliver(source, () -> {
            String nusaid = failure == null && value != null && value.isPresent()
                    ? value.get().nusaid() : "";
            GuildService guildService = guilds.get();
            String guildName = guildService == null ? ""
                    : guildService.guildOf(receiver).map(Guild::name).orElse("");
            source.sendSuccess(() -> confirmation(typed, amount, receiver, operationId, nusaid, guildName), false);
        }));
        return Command.SINGLE_SUCCESS;
    }

    /** The second half: the only place that writes. A retried click replays the first commit, never a second one. */
    private int confirm(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CURRENCY_PAY)) return 0;
        UUID sender = playerIdOf.apply(source);
        if (sender == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        CurrencyService service = currency.get();
        if (!ready(service, source)) return 0;
        long amount = LongArgumentType.getLong(context, "amount");
        String typed = getString(context, "player");
        UUID operationId;
        UUID receiver;
        try {
            operationId = UUID.fromString(getString(context, "operation"));
            receiver = UUID.fromString(getString(context, "receiver"));
        } catch (IllegalArgumentException bad) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_PAY_INVALID_CONFIRM));
            return 0;
        }
        // The UUID, not the name, is the address: the name shown at prompt time could have changed hands since.
        Optional<UUID> target = onlineByIdLookup.apply(source).apply(receiver);
        if (target.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_TARGET_OFFLINE));
            return 0;
        }
        if (receiver.equals(sender)) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_PAY_SELF));
            return 0;
        }
        service.transfer(operationId, sender, receiver, amount)
                .whenComplete((result, failure) -> deliver(source, () -> report(source, typed, amount, result,
                        failure)));
        return Command.SINGLE_SUCCESS;
    }

    private static Component confirmation(String name, long amount, UUID receiver, UUID operationId, String nusaid,
            String guildName) {
        Component identity = Component.empty();
        if (!nusaid.isEmpty()) {
            identity = MessageText.component(Messages.CURRENCY_PAY_PROFILE, nusaid,
                    guildName.isEmpty() ? MessageText.resolve(Messages.CURRENCY_PAY_NO_GUILD) : guildName);
        } else if (!guildName.isEmpty()) {
            identity = MessageText.component(Messages.CURRENCY_PAY_PROFILE_GUILD, guildName);
        }
        Component click = Component.literal("[" + MessageText.resolve(Messages.CURRENCY_PAY_SEND) + "]")
                .withStyle(style -> style
                        .withColor(ChatFormatting.GREEN)
                        .withBold(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/pay " + name + " " + amount + " confirm " + operationId + " " + receiver)));
        Component message = MessageText.component(Messages.CURRENCY_PAY_PROMPT, amount, name);
        if (!identity.getString().isEmpty()) message = message.copy().append(Component.literal("\n")).append(identity);
        return message.copy().append(Component.literal("\n")).append(click)
                .append(Component.literal("  "))
                .append(MessageText.component(Messages.CURRENCY_PAY_CANCEL_HINT));
    }

    private static void report(CommandSourceStack source, String name, long amount,
            StorageResult<CurrencyTransferResult> result, Throwable failure) {
        if (failure != null || result == null || result.failed()) {
            StorageFailure reason = result == null ? null : result.failureOrNull();
            source.sendFailure(MessageText.component(reason == StorageFailure.NOT_READY
                    ? Messages.CURRENCY_STORAGE_LOADING : Messages.CURRENCY_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Scrip transfer could not be completed", failure);
            return;
        }
        CurrencyTransferResult transfer = result.valueOrNull();
        switch (transfer.status()) {
            case APPLIED, REPLAYED -> {
                source.sendSuccess(() -> MessageText.component(Messages.CURRENCY_PAY_SENT,
                        amount, name, transfer.fromBalanceAfter()), false);
                MinecraftServer server = source.getServer();
                ServerPlayer receiver = server == null ? null
                        : server.getPlayerList().getPlayer(transfer.toPlayerId());
                if (receiver != null) {
                    receiver.sendSystemMessage(MessageText.component(Messages.CURRENCY_PAY_RECEIVED,
                            amount, source.getTextName(), transfer.toBalanceAfter()));
                }
            }
            case INSUFFICIENT_FUNDS -> source.sendFailure(MessageText.component(Messages.CURRENCY_PAY_NOT_ENOUGH,
                    amount, transfer.fromBalanceBefore()));
            case OVERFLOW -> source.sendFailure(MessageText.component(Messages.CURRENCY_PAY_OVERFLOW));
            case IDEMPOTENCY_CONFLICT -> source.sendFailure(
                    MessageText.component(Messages.CURRENCY_PAY_CONFLICT));
        }
    }

    private static boolean ready(CurrencyService service, CommandSourceStack source) {
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_STORAGE_UNAVAILABLE));
            return false;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.CURRENCY_STORAGE_UNAVAILABLE : Messages.CURRENCY_STORAGE_LOADING));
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
}
