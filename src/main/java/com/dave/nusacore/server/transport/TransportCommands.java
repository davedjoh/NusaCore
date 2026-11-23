package com.dave.nusacore.server.transport;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.message.TransportText;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.transport.TransportRegistration;
import com.dave.nusacore.core.transport.TransportRequest;
import com.dave.nusacore.core.transport.TransportResult;
import com.dave.nusacore.core.transport.TransportService;
import com.dave.nusacore.server.command.Suggestions;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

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
 * The player-facing transport commands.
 *
 * <p>{@code register} takes no argument: the animal is whatever the player is riding or looking at. Asking for an entity
 * UUID would be asking a player to type something they cannot see.
 *
 * <p>{@code release} takes the number from {@code /transport list}, the same way {@code /tax pay} takes an invoice
 * number, and that number is what completion suggests.
 */
public final class TransportCommands {
    public static final String COMMAND = "transport";
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Supplier<TransportService> transports;
    private final Function<CommandSourceStack, ServerPlayer> playerOf;

    public TransportCommands(Supplier<TransportService> transports) {
        this(transports, source -> source.getPlayer());
    }

    TransportCommands(Supplier<TransportService> transports, Function<CommandSourceStack, ServerPlayer> playerOf) {
        this.transports = Objects.requireNonNull(transports, "transports");
        this.playerOf = Objects.requireNonNull(playerOf, "playerOf");
    }

    /** Registers {@code /transport} unless another mod already owns the name. */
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
                .then(literal("register").executes(this::registerAnimal))
                .then(literal("release")
                        .then(integer("number")
                                .suggests(Suggestions.matching(this::licenceNumbers))
                                .executes(this::release)));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Views
    // ---------------------------------------------------------------------------------------------------------

    private int list(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TRANSPORT_LIST)) return 0;
        TransportService service = transports.get();
        if (!ready(service, source)) return 0;
        ServerPlayer player = playerOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        List<TransportRegistration> registrations = service.registrationsOf(player.getUUID());
        if (registrations.isEmpty()) {
            source.sendSuccess(TransportText::none, false);
            return Command.SINGLE_SUCCESS;
        }
        for (int index = 0; index < registrations.size(); index++) {
            int number = index + 1;
            TransportRegistration registration = registrations.get(index);
            source.sendSuccess(() -> TransportText.entry(number, registration), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Mutations
    // ---------------------------------------------------------------------------------------------------------

    private int registerAnimal(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TRANSPORT_REGISTER)) return 0;
        TransportService service = transports.get();
        if (!ready(service, source)) return 0;
        ServerPlayer player = playerOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        Optional<AbstractHorse> target = TransportRuntime.target(player);
        if (target.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.TRANSPORT_NO_TARGET));
            return Command.SINGLE_SUCCESS;
        }
        AbstractHorse horse = target.get();
        service.apply(new TransportRequest.Register(player.getUUID(), horse.getUUID(),
                        TransportRuntime.typeOf(horse), UUID.randomUUID()))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    private int release(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!require(source, PermissionNodes.TRANSPORT_RELEASE)) return 0;
        TransportService service = transports.get();
        if (!ready(service, source)) return 0;
        ServerPlayer player = playerOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        int number = IntegerArgumentType.getInteger(context, "number");
        List<TransportRegistration> registrations = service.registrationsOf(player.getUUID());
        if (number < 1 || number > registrations.size()) {
            source.sendFailure(MessageText.component(Messages.TRANSPORT_UNKNOWN));
            return Command.SINGLE_SUCCESS;
        }
        UUID entityId = registrations.get(number - 1).entityId();
        service.apply(new TransportRequest.Release(player.getUUID(), entityId))
                .whenComplete((result, failure) -> deliver(source, () -> report(source, result, failure)));
        return Command.SINGLE_SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Plumbing
    // ---------------------------------------------------------------------------------------------------------

    /** The licence numbers the caller can release, for completion. */
    private List<String> licenceNumbers(CommandSourceStack source) {
        TransportService service = transports.get();
        ServerPlayer player = playerOf.apply(source);
        if (service == null || !service.ready() || player == null) {
            return List.of();
        }
        int size = service.registrationsOf(player.getUUID()).size();
        List<String> numbers = new ArrayList<>(size);
        for (int index = 1; index <= size; index++) {
            numbers.add(Integer.toString(index));
        }
        return numbers;
    }

    private static void report(CommandSourceStack source, TransportResult result, Throwable failure) {
        if (failure != null || result == null) {
            source.sendFailure(MessageText.component(Messages.TRANSPORT_STORAGE_ERROR));
            if (failure != null) LOGGER.warn("Transport request could not be completed", failure);
            return;
        }
        if (result.changed()) {
            source.sendSuccess(() -> TransportText.of(result), false);
        } else {
            source.sendFailure(TransportText.of(result));
        }
    }

    private static boolean ready(TransportService service, CommandSourceStack source) {
        if (service == null) {
            source.sendFailure(MessageText.component(Messages.TRANSPORT_STORAGE_UNAVAILABLE));
            return false;
        }
        if (!service.ready()) {
            source.sendFailure(MessageText.component(service.unavailable()
                    ? Messages.TRANSPORT_STORAGE_UNAVAILABLE : Messages.TRANSPORT_STORAGE_LOADING));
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

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> integer(String name) {
        return RequiredArgumentBuilder.<CommandSourceStack, Integer>argument(name, IntegerArgumentType.integer(1));
    }
}
