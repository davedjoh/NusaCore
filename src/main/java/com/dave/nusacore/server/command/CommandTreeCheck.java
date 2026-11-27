package com.dave.nusacore.server.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Proves at startup that the command tree can actually be sent to a client.
 *
 * <p>The server serializes every command node for each joining player. An argument type that was never registered with
 * {@link ArgumentTypeInfos} aborts that serialization, and the player is refused with "Invalid player data" — a message
 * that names neither the command nor the type. Checking the tree once, here, turns a broken join into one startup line.
 *
 * <p>It is a check, not a repair: a failing type is reported and the server still starts, because refusing to boot over
 * a command would take a working server down.
 */
public final class CommandTreeCheck {
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private CommandTreeCheck() {
    }

    /**
     * Walks every node and reports the argument types a client could not rebuild.
     *
     * @return the number of unregistered types found; 0 means the tree is sendable
     */
    public static int verify(CommandDispatcher<CommandSourceStack> dispatcher) {
        List<String> unregistered = new ArrayList<>();
        int checked = 0;
        for (CommandNode<CommandSourceStack> root : dispatcher.getRoot().getChildren()) {
            checked += walk(root, "/" + root.getName(), unregistered);
        }
        if (unregistered.isEmpty()) {
            LOGGER.info("Command tree is serializable: {} argument node(s) all use a registered type", checked);
            return 0;
        }
        for (String problem : unregistered) {
            LOGGER.error("Command tree cannot be sent to a client: {}. Players will be refused with"
                    + " \"Invalid player data\" until this argument type is registered", problem);
        }
        return unregistered.size();
    }

    private static int walk(CommandNode<CommandSourceStack> node, String path, List<String> unregistered) {
        int checked = 0;
        if (node instanceof ArgumentCommandNode<CommandSourceStack, ?> argument) {
            checked++;
            // isClassRecognized is the predicate the tree serializer consults; an unknown class there is a refused join.
            if (!ArgumentTypeInfos.isClassRecognized(argument.getType().getClass())) {
                unregistered.add(path + " uses " + argument.getType().getClass().getName());
            }
        }
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            checked += walk(child, path + " " + child.getName(), unregistered);
        }
        return checked;
    }
}
