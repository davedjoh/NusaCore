package com.dave.nusacore.server.currency;

import com.dave.nusacore.core.currency.CurrencyMutationResult;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.server.command.Suggestions;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;

/** Player-facing Scrip balance and online-only administrative grant commands. */
public final class ScripCommands {
    public static final String COMMAND = "scrip";
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<CurrencyService> services;
    private final Function<CommandSourceStack, UUID> playerIdOf;
    private final Function<CommandSourceStack, Function<String, Optional<UUID>>> onlinePlayerLookup;

    public ScripCommands(Supplier<CurrencyService> services) {
        this(services,
                source -> source.getPlayer() == null ? null : source.getPlayer().getUUID(),
                source -> name -> {
                    MinecraftServer server = source.getServer();
                    ServerPlayer player = server == null ? null : server.getPlayerList().getPlayerByName(name);
                    return player == null ? Optional.empty() : Optional.of(player.getUUID());
                });
    }

    ScripCommands(Supplier<CurrencyService> services, Function<CommandSourceStack, UUID> playerIdOf,
            Function<CommandSourceStack, Function<String, Optional<UUID>>> onlinePlayerLookup) {
        this.services = Objects.requireNonNull(services, "services");
        this.playerIdOf = Objects.requireNonNull(playerIdOf, "playerIdOf");
        this.onlinePlayerLookup = Objects.requireNonNull(onlinePlayerLookup, "onlinePlayerLookup");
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
                .executes(this::balance)
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("grant")
                        .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                                .<CommandSourceStack, String>argument("player", word())
                                .suggests(Suggestions.onlinePlayers(CommandSourceStack::getServer))
                                .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                                        .<CommandSourceStack, Long>argument("amount", LongArgumentType.longArg(1))
                                        .executes(this::grant))));
    }

    private int balance(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CURRENCY_BALANCE)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        CurrencyService service = services.get();
        if (!ready(service, source)) return 0;
        var balance = service.balance(player);
        if (balance.isEmpty()) {
            source.sendFailure(service.unavailable()
                    ? MessageText.component(Messages.CURRENCY_STORAGE_UNAVAILABLE)
                    : MessageText.component(Messages.CURRENCY_STORAGE_LOADING));
            return 0;
        }
        source.sendSuccess(() -> MessageText.component(Messages.CURRENCY_BALANCE, balance.getAsLong()), false);
        return Command.SINGLE_SUCCESS;
    }

    private int grant(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.CURRENCY_ADMIN_GRANT)) return 0;
        CurrencyService service = services.get();
        if (!ready(service, source)) return 0;

        String name = getString(context, "player");
        long amount = LongArgumentType.getLong(context, "amount");
        Optional<UUID> target = onlinePlayerLookup.apply(source).apply(name);
        if (target.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_TARGET_OFFLINE));
            return 0;
        }
        UUID targetId = target.orElseThrow();
        service.change(UUID.randomUUID(), targetId, amount, CurrencyReason.ADMIN_GRANT, null)
                .whenComplete((result, failure) -> deliver(source, () -> reportGrant(source, name, amount, result,
                        failure)));
        return Command.SINGLE_SUCCESS;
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

    private static void reportGrant(CommandSourceStack source, String name, long amount,
            StorageResult<CurrencyMutationResult> result, Throwable failure) {
        if (failure != null || result == null || result.failed()) {
            StorageFailure reason = result == null ? null : result.failureOrNull();
            source.sendFailure(MessageText.component(reason == StorageFailure.NOT_READY
                    ? Messages.CURRENCY_STORAGE_LOADING : Messages.CURRENCY_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Scrip grant could not be completed", failure);
            return;
        }
        CurrencyMutationResult mutation = result.valueOrNull();
        switch (mutation.status()) {
            case APPLIED, REPLAYED -> source.sendSuccess(() -> MessageText.component(Messages.CURRENCY_GRANTED,
                    amount, name, mutation.balanceAfter()), false);
            case OVERFLOW -> source.sendFailure(MessageText.component(Messages.CURRENCY_GRANT_OVERFLOW));
            default -> source.sendFailure(MessageText.component(Messages.CURRENCY_STORAGE_ERROR));
        }
    }

    private static void deliver(CommandSourceStack source, Runnable task) {
        MinecraftServer server = source.getServer();
        if (server == null) task.run(); else server.execute(task);
    }
}
