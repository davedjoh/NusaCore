package com.dave.nusacore.server.playtime;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.server.command.Suggestions;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;

/**
 * {@code /playtime}: how long a player has actually played, read from the vanilla {@code minecraft:play_time}
 * statistic.
 *
 * <p>Nothing is stored by NusaCore. Vanilla already counts play ticks per player and persists them in the world's
 * stats files, so a new table would only duplicate a number the game maintains and could drift from it. The trade-off
 * is that only an online player's counter is loaded; an offline name is refused instead of being parsed from a stats
 * file on another thread.
 */
public final class PlaytimeCommands {
    public static final String COMMAND = "playtime";

    /** Vanilla counts 20 ticks per second. */
    private static final long TICKS_PER_MINUTE = 20L * 60L;
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private final Function<CommandSourceStack, ServerPlayer> selfOf;
    private final Function<CommandSourceStack, Function<String, Optional<ServerPlayer>>> onlinePlayers;

    public PlaytimeCommands() {
        this(CommandSourceStack::getPlayer, source -> name -> {
            MinecraftServer server = source.getServer();
            ServerPlayer player = server == null ? null : server.getPlayerList().getPlayerByName(name);
            return player == null ? Optional.empty() : Optional.of(player);
        });
    }

    PlaytimeCommands(Function<CommandSourceStack, ServerPlayer> selfOf,
            Function<CommandSourceStack, Function<String, Optional<ServerPlayer>>> onlinePlayers) {
        this.selfOf = Objects.requireNonNull(selfOf, "selfOf");
        this.onlinePlayers = Objects.requireNonNull(onlinePlayers, "onlinePlayers");
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild(COMMAND) != null) {
            LOGGER.warn("Command /{} is already registered; NusaCore will not replace it", COMMAND);
            return;
        }
        dispatcher.register(new PlaytimeCommands().builder());
    }

    LiteralArgumentBuilder<CommandSourceStack> builder() {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(COMMAND)
                .executes(this::self)
                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("player", word())
                        .suggests(Suggestions.onlinePlayers(CommandSourceStack::getServer))
                        .executes(this::other));
    }

    private int self(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.PLAYTIME_VIEW)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        ServerPlayer player = selfOf.apply(source);
        if (player == null) {
            source.sendFailure(Messages.playersOnly());
            return 0;
        }
        source.sendSuccess(() -> MessageText.component(Messages.PLAYTIME_SELF, format(ticks(player))), false);
        return Command.SINGLE_SUCCESS;
    }

    private int other(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!PermissionNodes.check(source, PermissionNodes.PLAYTIME_OTHERS)) {
            source.sendFailure(Messages.noPermission());
            return 0;
        }
        String name = getString(context, "player");
        Optional<ServerPlayer> target = onlinePlayers.apply(source).apply(name);
        if (target.isEmpty()) {
            source.sendFailure(MessageText.component(Messages.PLAYTIME_TARGET_OFFLINE));
            return 0;
        }
        ServerPlayer player = target.orElseThrow();
        String display = player.getGameProfile().getName();
        source.sendSuccess(() -> MessageText.component(Messages.PLAYTIME_OTHER, display, format(ticks(player))),
                false);
        return Command.SINGLE_SUCCESS;
    }

    /** The player's own play counter, in ticks. Vanilla persists this value with the world's stats. */
    private static int ticks(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    /**
     * Hours and minutes, without a trailing zero unit: {@code 12h 34m}, {@code 12h}, {@code 34m}. Anything under a
     * minute reads as words rather than {@code 0m}, because a brand-new player has genuinely not played yet.
     */
    static String format(int ticks) {
        long minutes = Math.max(0, ticks) / TICKS_PER_MINUTE;
        if (minutes < 1) return "under a minute";
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (hours == 0) return rest + "m";
        return rest == 0 ? hours + "h" : hours + "h " + rest + "m";
    }
}