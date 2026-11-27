package com.dave.nusacore.server.tax;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.message.TaxText;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.tax.TaxInvoice;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxResult;
import com.dave.nusacore.core.tax.TaxService;
import com.dave.nusacore.core.tax.TaxStatus;
import com.dave.nusacore.server.command.Suggestions;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The player-facing tax commands.
 *
 * <p>An invoice is referred to by its position in {@code /tax list}, not by its id. A UUID is not something a player can
 * read off a chat line and type back, and the list is right there in front of them; the number is also what the
 * completion suggests.
 *
 * <p>Every rule — who may pay, whether the wallet covers it, whether the invoice is settled — is decided by the
 * repository inside its write transaction, so a command cannot approve something the stored state would refuse.
 */
public final class TaxCommands {
    public static final String COMMAND = "tax";
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<TaxService> taxes;
    private final Function<CommandSourceStack, UUID> playerIdOf;
    private final Function<CommandSourceStack, MinecraftServer> serverOf;

    public TaxCommands(Supplier<TaxService> taxes) {
        this(taxes,
                source -> source.getPlayer() == null ? null : source.getPlayer().getUUID(),
                CommandSourceStack::getServer);
    }

    TaxCommands(Supplier<TaxService> taxes, Function<CommandSourceStack, UUID> playerIdOf,
            Function<CommandSourceStack, MinecraftServer> serverOf) {
        this.taxes = Objects.requireNonNull(taxes, "taxes");
        this.playerIdOf = Objects.requireNonNull(playerIdOf, "playerIdOf");
        this.serverOf = Objects.requireNonNull(serverOf, "serverOf");
    }

    /** Registers {@code /tax} unless another mod already owns the name. */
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
                .then(literal("list").executes(this::list))
                .then(literal("pay")
                        .then(integer("invoice")
                                .suggests(Suggestions.matching(this::invoiceNumbers))
                                .then(longArg("amount", this::pay))))
                .then(literal("autodebit")
                        .then(word("kind")
                                .suggests(Suggestions.enumNames(TaxKind.class))
                                .then(literal("on").executes(context -> autodebit(context, true)))
                                .then(literal("off").executes(context -> autodebit(context, false)))))
                .then(literal("issue").executes(this::issue));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Views
    // ---------------------------------------------------------------------------------------------------------

    private int list(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TAX_VIEW)) return 0;
        TaxService service = taxes.get();
        if (!ready(service, source)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        List<TaxInvoice> invoices = service.invoicesOf(player);
        if (invoices.isEmpty()) {
            source.sendSuccess(TaxText::none, false);
            return Command.SINGLE_SUCCESS;
        }
        Instant now = service.now();
        boolean suspended = false;
        for (int index = 0; index < invoices.size(); index++) {
            TaxInvoice invoice = invoices.get(index);
            TaxStatus status = invoice.statusAt(now);
            int number = index + 1;
            // Only this payer's own invoices decide whether this payer is told a claim is suspended.
            if (status == TaxStatus.OVERDUE) suspended = true;
            source.sendSuccess(() -> TaxText.entry(number, invoice, status), false);
        }
        long arrears = service.arrearsOf(player, now);
        boolean anySuspended = suspended;
        source.sendSuccess(() -> TaxText.summary(arrears, anySuspended), false);
        return Command.SINGLE_SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Mutations
    // ---------------------------------------------------------------------------------------------------------

    private int pay(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TAX_PAY)) return 0;
        TaxService service = taxes.get();
        if (!ready(service, source)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        int number = IntegerArgumentType.getInteger(context, "invoice");
        long amount = LongArgumentType.getLong(context, "amount");
        List<TaxInvoice> invoices = service.invoicesOf(player);
        if (number < 1 || number > invoices.size()) {
            source.sendFailure(MessageText.component(Messages.TAX_UNKNOWN_INVOICE));
            return Command.SINGLE_SUCCESS;
        }
        UUID invoiceId = invoices.get(number - 1).id();
        service.apply(new TaxRequest.Pay(player, invoiceId, amount, UUID.randomUUID()))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int autodebit(CommandContext<CommandSourceStack> context, boolean enabled) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TAX_PAY)) return 0;
        TaxService service = taxes.get();
        if (!ready(service, source)) return 0;
        UUID player = playerIdOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        TaxKind kind;
        try {
            kind = TaxKind.valueOf(
                    com.mojang.brigadier.arguments.StringArgumentType.getString(context, "kind")
                            .trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(MessageText.component(Messages.TAX_NOT_READY));
            return Command.SINGLE_SUCCESS;
        }
        service.apply(new TaxRequest.SetAutodebit(player, kind, enabled))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int issue(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TAX_ADMIN)) return 0;
        TaxService service = taxes.get();
        if (!ready(service, source)) return 0;
        service.apply(new TaxRequest.IssueDue(service.now()))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Plumbing
    // ---------------------------------------------------------------------------------------------------------

    /** The invoice numbers the caller can pay, for completion. */
    private List<String> invoiceNumbers(CommandSourceStack source) {
        TaxService service = taxes.get();
        UUID player = playerIdOf.apply(source);
        if (service == null || !service.ready() || player == null) {
            return List.of();
        }
        int size = service.invoicesOf(player).size();
        List<String> numbers = new ArrayList<>(size);
        for (int index = 1; index <= size; index++) {
            numbers.add(Integer.toString(index));
        }
        return numbers;
    }

    private static void report(CommandSourceStack source, TaxResult result, Throwable failure) {
        if (failure != null || result == null) {
            source.sendFailure(MessageText.component(Messages.TAX_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Tax request could not be completed", failure);
            return;
        }
        if (result.changed()) {
            source.sendSuccess(() -> TaxText.of(result), false);
        } else {
            source.sendFailure(TaxText.of(result));
        }
    }

    private static boolean ready(TaxService service, CommandSourceStack source) {
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.TAX_STORAGE_UNAVAILABLE));
            return false;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.TAX_STORAGE_UNAVAILABLE : Messages.TAX_STORAGE_LOADING));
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

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> word(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, String>argument(name,
                com.mojang.brigadier.arguments.StringArgumentType.word());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> integer(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, Integer>argument(name, IntegerArgumentType.integer(1));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Long> longArg(String name,
            Command<CommandSourceStack> command) {
        return RequiredArgumentBuilder.<CommandSourceStack, Long>argument(name, LongArgumentType.longArg(1))
                .executes(command);
    }
}
