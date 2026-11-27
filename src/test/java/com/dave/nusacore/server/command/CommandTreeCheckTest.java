package com.dave.nusacore.server.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The regression this suite exists for: a custom argument type that vanilla's serializer does not know aborts the
 * command tree the server sends to a joining client, and the player is refused with "Invalid player data".
 *
 * <p>The test asserts the rule that keeps that from happening — every argument in a NusaCore command is a built-in
 * Brigadier or Minecraft type — rather than calling the serializer, because the serializer's class map needs a full
 * game bootstrap that a unit test does not have. {@link CommandTreeCheck} is the runtime half of the same rule and
 * reports it in the server log on every start.
 */
class CommandTreeCheckTest {
    private CommandDispatcher<CommandSourceStack> dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new CommandDispatcher<>();
    }

    @Test
    void everyArgumentInTheQuestTreeIsABuiltInType() {
        new com.dave.nusacore.server.quest.QuestCommands(() -> null, () -> null).register(dispatcher);

        List<Class<?>> types = argumentTypes(dispatcher);
        assertTrue(!types.isEmpty(), "the walk found the quest arguments");
        for (Class<?> type : types) {
            String name = type.getName();
            assertTrue(name.startsWith("com.mojang.brigadier.") || name.startsWith("net.minecraft."),
                    "a custom argument type cannot be sent to a client unless it is registered with"
                            + " ArgumentTypeInfos; found " + name);
        }
    }

    @Test
    void theSubjectArgumentIsTheVanillaResourceLocationType() {
        new com.dave.nusacore.server.quest.QuestCommands(() -> null, () -> null).register(dispatcher);

        assertTrue(argumentTypes(dispatcher).contains(ResourceLocationArgument.class),
                "the quest subject uses a vanilla argument type, not a custom one");
    }

    @Test
    void anEmptyTreeReportsNothing() {
        assertEquals(0, CommandTreeCheck.verify(dispatcher));
    }

    private static List<Class<?>> argumentTypes(CommandDispatcher<CommandSourceStack> tree) {
        List<Class<?>> types = new ArrayList<>();
        collect(tree.getRoot(), types);
        return types;
    }

    private static void collect(CommandNode<CommandSourceStack> node, List<Class<?>> types) {
        if (node instanceof ArgumentCommandNode<CommandSourceStack, ?> argument) {
            types.add(argument.getType().getClass());
        }
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            collect(child, types);
        }
    }
}
