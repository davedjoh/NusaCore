package com.dave.nusacore.core.message;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The clickable command templates behind {@code /quest help}.
 *
 * <p>A player should not have to remember an argument order to ask for work or to publish a contract. Each line is a
 * real command with the editable parts in angle brackets; clicking it puts the command in the chat field, where the
 * player replaces those parts and presses enter. The lines a player cannot use are not shown, so the help never
 * advertises a command the permission gate will refuse.
 *
 * <p>Chat answers are English, like every other quest message; only the menu is Indonesian.
 */
public final class QuestHelpText {

    private QuestHelpText() {
    }

    /** Every line, filtered by what this source may actually run. */
    public static List<Component> lines(boolean canTake, boolean canPublish, boolean admin) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal("Quest commands. Click a line to put it in chat, then replace <...>.")
                .withStyle(ChatFormatting.GOLD));
        line(lines, "/quest", "list every quest");
        line(lines, "/quest info", "your progress and reward on each quest");
        line(lines, "/quest points", "your PP and your guild's GP");
        if (canTake) {
            line(lines, "/quest board", "contracts nobody has taken");
            line(lines, "/quest take \"<title>\"", "take a contract from the board");
            line(lines, "/quest release \"<title>\"", "put a contract you hold back on the board");
        }
        if (canPublish) {
            line(lines, "/quest publish 100 block_break minecraft:stone 32 \"<title>\"",
                    "pay 100 Scrip for 32 stone, to whoever takes it");
            line(lines, "/quest cancel \"<title>\"", "cancel your contract and get the escrow back");
        }
        if (admin) {
            line(lines, "/quest create personal block_break minecraft:stone 32 10 50 0 \"<title>\"",
                    "create a quest: scope kind subject target PP Scrip minContribution title");
            line(lines, "/quest edit \"<title>\" target 64", "change one field; progress survives");
            line(lines, "/quest edit \"<title>\" daily on", "switch a quest to the daily reset");
            line(lines, "/quest edit \"<title>\" active off", "stop counting it without deleting it");
            line(lines, "/quest grant <player> 1 \"<title>\"", "advance one player by hand");
            line(lines, "/quest delete \"<title>\"", "remove a quest and its progress");
        }
        return lines;
    }

    private static void line(List<Component> lines, String command, String description) {
        Component clickable = Component.literal(command).withStyle(style -> style
                .withColor(ChatFormatting.YELLOW)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command)));
        lines.add(clickable.copy().append(Component.literal("  " + description)
                .withStyle(ChatFormatting.GRAY)));
    }
}