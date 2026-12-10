package com.dave.nusacore.server.economy;

import com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay;
import com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.economy.EconomyProgress;
import com.dave.nusacore.core.economy.EconomyReport;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.StorageResult;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@code /economy stats [days]} and {@code /economy progress [days]}: staff reports over the wallet cache, the ledger
 * and the daily snapshots.
 *
 * <p>Read-only by construction. A report takes a copy of the cached wallets and one query, and never opens a write
 * path, so asking for one cannot change a balance or a ledger row. The window applies to the flow and progress halves;
 * the distribution in {@code stats} is the cash that exists right now.
 */
public final class EconomyCommands {
    public static final String COMMAND = "economy";
    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 90;
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<CurrencyService> services;
    private final Supplier<Instant> clock;

    public EconomyCommands(Supplier<CurrencyService> services) {
        this(services, Instant::now);
    }

    EconomyCommands(Supplier<CurrencyService> services, Supplier<Instant> clock) {
        this.services = Objects.requireNonNull(services, "services");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
            Supplier<CurrencyService> services) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LOGGER.warn("Command /{} is already registered; NusaCore will not replace it", COMMAND);
            return;
        }
        dispatcher.register(new EconomyCommands(services).builder());
    }

    LiteralArgumentBuilder<CommandSourceStack> builder() {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(COMMAND)
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("stats")
                        .executes(context -> stats(context, DEFAULT_DAYS))
                        .then(RequiredArgumentBuilder.<CommandSourceStack, Integer>argument("days",
                                        IntegerArgumentType.integer(1, MAX_DAYS))
                                .executes(context -> stats(context, IntegerArgumentType.getInteger(context, "days")))))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("progress")
                        .executes(context -> progress(context, DEFAULT_DAYS))
                        .then(RequiredArgumentBuilder.<CommandSourceStack, Integer>argument("days",
                                        IntegerArgumentType.integer(1, MAX_DAYS))
                                .executes(context -> progress(context, IntegerArgumentType.getInteger(context,
                                        "days")))));
    }

    private int stats(CommandContext<CommandSourceStack> context, int days) {
        CommandSourceStack source = context.getSource();
        CurrencyService service = ready(context);
        if (service == null) return 0;
        Optional<Map<UUID, Long>> wallets = service.wallets();
        if (wallets.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_STORAGE_UNAVAILABLE));
            return 0;
        }
        Instant since = clock.get().minus(Duration.ofDays(days));
        service.reasonTotals(since).whenComplete((result, failure) -> deliver(source,
                () -> report(source, days, wallets.orElseThrow(), result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int progress(CommandContext<CommandSourceStack> context, int days) {
        CommandSourceStack source = context.getSource();
        CurrencyService service = ready(context);
        if (service == null) return 0;
        String since = EconomySnapshotRuntime.day(clock.get().minus(Duration.ofDays(days)));
        service.playerDaysSince(since).whenComplete((result, failure) -> deliver(source,
                () -> reportProgress(source, days, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    /** The permission and storage checks both reports start with; null means a failure was already sent. */
    private CurrencyService ready(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.ECONOMY_STATS)) {
            source.sendFailure(Messages.noPermission());
            return null;
        }
        CurrencyService service = services.get();
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_STORAGE_UNAVAILABLE));
            return null;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.CURRENCY_STORAGE_UNAVAILABLE : Messages.CURRENCY_STORAGE_LOADING));
            return null;
        }
        return service;
    }

    private static void report(CommandSourceStack source, int days, Map<UUID, Long> wallets,
            StorageResult<List<ReasonTotal>> result, Throwable failure) {
        if (failure != null || result == null || result.failed()) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Economy report could not be read", failure);
            return;
        }
        EconomyReport report = EconomyReport.of(wallets, result.valueOrNull());
        if (report.wallets() == 0) {
            source.sendSuccess(() -> MessageText.component(Messages.ECONOMY_EMPTY), false);
            return;
        }
        source.sendSuccess(() -> MessageText.component(Messages.ECONOMY_SUPPLY, report.wallets(), report.supply(),
                report.median(), report.p25(), report.p90(), report.topTenSharePercent()), false);
        source.sendSuccess(() -> MessageText.component(Messages.ECONOMY_FLOW, days, report.faucet(), report.sink(),
                report.faucet() - report.sink()), false);
        Optional<Map.Entry<String, Long>> faucet = report.largestFaucet();
        Optional<Map.Entry<String, Long>> sink = report.largestSink();
        if (faucet.isPresent() || sink.isPresent()) {
            String topFaucet = faucet.map(entry -> entry.getKey() + " " + entry.getValue()).orElse("none");
            String topSink = sink.map(entry -> entry.getKey() + " " + entry.getValue()).orElse("none");
            source.sendSuccess(() -> MessageText.component(Messages.ECONOMY_TOP, topFaucet, topSink), false);
        }
    }

    private static void reportProgress(CommandSourceStack source, int days,
            StorageResult<List<PlayerDay>> result, Throwable failure) {
        if (failure != null || result == null || result.failed()) {
            source.sendFailure(MessageText.component(Messages.CURRENCY_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Economy progress could not be read", failure);
            return;
        }
        EconomyProgress progress = EconomyProgress.of(result.valueOrNull());
        if (progress.active() == 0) {
            source.sendSuccess(() -> MessageText.component(Messages.ECONOMY_PROGRESS_EMPTY), false);
            return;
        }
        source.sendSuccess(() -> MessageText.component(Messages.ECONOMY_PROGRESS, days, progress.players(),
                progress.active(), progress.medianPerHour(), progress.p90PerHour(), progress.losing()), false);
    }

    private static void deliver(CommandSourceStack source, Runnable task) {
        MinecraftServer server = source.getServer();
        if (server == null) task.run(); else server.execute(task);
    }
}