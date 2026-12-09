package com.dave.nusacore.server.command;

import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestService;

import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Shared tab-completion providers.
 *
 * <p>Any argument whose accepted values are a known, finite set must suggest them. A command that expects a player to
 * remember an id, an enum name, or a player's exact spelling is a command that will be typed wrong; the fix belongs
 * here rather than in each command, so a new command cannot quietly ship without it.
 *
 * <p>Every provider reads the committed in-memory view, never storage, so a keystroke cannot block the game thread.
 * A provider that has nothing to offer (storage still loading, no players online) returns an empty list rather than
 * failing the command.
 */
public final class Suggestions {

    private Suggestions() {
    }

    /** Suggests the values a supplier reports, filtered by what has been typed so far. */
    public static SuggestionProvider<CommandSourceStack> of(Supplier<? extends Collection<String>> values) {
        return (context, builder) -> {
            String remaining = builder.getRemainingLowerCase();
            for (String value : values.get()) {
                if (value.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                    builder.suggest(value);
                }
            }
            return builder.buildFuture();
        };
    }

    /**
     * Suggests values that depend on who is asking.
     *
     * <p>Used for a list whose contents are per-player, such as the numbers in {@code /tax list}. The function runs per
     * keystroke against the committed view, so it must not touch storage.
     */
    public static SuggestionProvider<CommandSourceStack> matching(
            Function<CommandSourceStack, ? extends Collection<String>> values) {
        return (context, builder) -> {
            String remaining = builder.getRemainingLowerCase();
            for (String value : values.apply(context.getSource())) {
                if (value.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                    builder.suggest(value);
                }
            }
            return builder.buildFuture();
        };
    }

    /** Suggests the lower-case names of an enum, which is how the commands parse them. */
    public static SuggestionProvider<CommandSourceStack> enumNames(Class<? extends Enum<?>> type) {
        List<String> names = new ArrayList<>();
        for (Enum<?> value : type.getEnumConstants()) {
            names.add(value.name().toLowerCase(Locale.ROOT));
        }
        return of(() -> names);
    }

    /** Suggests the names of players currently online. */
    public static SuggestionProvider<CommandSourceStack> onlinePlayers(
            Function<CommandSourceStack, MinecraftServer> serverOf) {
        return (context, builder) -> {
            String remaining = builder.getRemainingLowerCase();
            MinecraftServer server = serverOf.apply(context.getSource());
            if (server != null) {
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    String name = player.getGameProfile().getName();
                    if (name.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                        builder.suggest(name);
                    }
                }
            }
            return builder.buildFuture();
        };
    }

    /**
     * Suggests every id in a registry.
     *
     * <p>A quest objective names one exact block or entity, so the accepted values are the registry's own ids. The list
     * is read from the registry once per keystroke and never from storage, and it is the reason a player cannot type a
     * plausible-looking id that silently matches nothing.
     */
    public static SuggestionProvider<CommandSourceStack> registryIds(Registry<?> registry) {
        List<String> ids = new ArrayList<>();
        for (ResourceLocation id : registry.keySet()) {
            ids.add(id.toString());
        }
        return of(() -> ids);
    }

    /**
     * Suggests the titles of the defined quests.
     *
     * <p>A quest is referred to by title rather than by id, because a title is what a player saw in {@code /quest list}.
     * A title is one greedy argument, so the spaces in it are not a parsing problem.
     */
    public static SuggestionProvider<CommandSourceStack> questTitles(Supplier<QuestService> quests) {
        return of(() -> {
            QuestService service = quests.get();
            if (service == null || !service.ready()) {
                return List.of();
            }
            List<String> titles = new ArrayList<>();
            for (QuestDefinition definition : service.definitions()) {
                titles.add(definition.title());
            }
            return titles;
        });
    }

    /**
     * The same titles, quoted, for an argument that must accept spaces.
     *
     * <p>Quotes are part of the suggestion because a raw title with a space would replace the argument with text the
     * parser reads as several arguments.
     */
    public static SuggestionProvider<CommandSourceStack> quotedQuestTitles(Supplier<QuestService> quests) {
        return of(() -> {
            QuestService service = quests.get();
            if (service == null || !service.ready()) {
                return List.of();
            }
            List<String> titles = new ArrayList<>();
            for (QuestDefinition definition : service.definitions()) {
                titles.add('"' + definition.title().replace("\"", "\\\"") + '"');
            }
            return titles;
        });
    }
}
