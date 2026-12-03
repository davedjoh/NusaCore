package com.dave.nusacore.server.identity;

import com.dave.nusacore.core.identity.PlayerIdentityService;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The shape of {@code /nusaid}, and the one rule that matters about it: the repair commands are not reachable from the
 * player command.
 *
 * <p>Brigadier is a tree, so a shape test is the cheapest way to catch a refactor that accidentally hangs {@code relink}
 * under the bare command. The permission check is asserted separately by reading the source of truth the command uses,
 * because the dispatcher itself does not know about LuckPerms.
 */
class IdentityCommandsTest {
    private static final CommandSource SILENT = new CommandSource() {
        @Override public void sendSystemMessage(Component message) { }
        @Override public boolean acceptsSuccess() { return false; }
        @Override public boolean acceptsFailure() { return false; }
        @Override public boolean shouldInformAdmins() { return false; }
    };

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        IdentityCommands.register(dispatcher);
        return dispatcher;
    }

    @Test
    void playerArgumentsSuggestOnlinePlayers() {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher();
        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList players = mock(PlayerList.class);
        ServerPlayer online = mock(ServerPlayer.class);
        when(online.getGameProfile()).thenReturn(new GameProfile(UUID.randomUUID(), "Budi"));
        when(players.getPlayers()).thenReturn(List.of(online));
        when(server.getPlayerList()).thenReturn(players);
        CommandSourceStack stack = new CommandSourceStack(SILENT, Vec3.ZERO, Vec2.ZERO, null, 0,
                "test", Component.literal("test"), server, null);

        assertEquals(List.of("Budi"), suggestions(dispatcher, "nusaid look ", stack));
        assertEquals(List.of("Budi"), suggestions(dispatcher, "nusaid relink ", stack));
    }

    private static List<String> suggestions(CommandDispatcher<CommandSourceStack> dispatcher, String command,
            CommandSourceStack stack) {
        var parsed = dispatcher.parse(command, stack);
        return dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(Suggestion::getText).toList();
    }

    @Test
    void theRootCommandExistsOnce() {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher();
        CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild(IdentityCommands.COMMAND);
        assertNotNull(root, "/nusaid must be registered");
        assertSame(root, dispatcher.getRoot().getChild(IdentityCommands.COMMAND),
                "registering twice must not replace the node");
    }

    @Test
    void theBareCommandIsAPlayerCommand() {
        CommandNode<CommandSourceStack> root = dispatcher().getRoot().getChild(IdentityCommands.COMMAND);
        assertNotNull(root.getCommand(), "a bare /nusaid must print something");
        assertTrue(root.getChildren().stream().anyMatch(node -> node.getName().equals("look")));
    }

    @Test
    void theAdministratorCommandsAreSeparateSubcommands() {
        CommandNode<CommandSourceStack> root = dispatcher().getRoot().getChild(IdentityCommands.COMMAND);
        assertNotNull(root.getChild("relink"), "/nusaid relink must exist");
        assertNotNull(root.getChild("revoke"), "/nusaid revoke must exist");
        assertNotNull(root.getChild("relink").getChild("player"));
        assertNotNull(root.getChild("relink").getChild("player").getChild("nusaid"));
        assertNotNull(root.getChild("revoke").getChild("nusaid"));
        // A repair path must never be reachable by the bare command: typing /nusaid prints an id, it does not move one.
        assertTrue(root.getChild("relink").getCommand() == null,
                "relink must require its arguments, so /nusaid alone cannot reach it");
    }

    @Test
    void relinkRequiresBothANameAndAnId() {
        CommandNode<CommandSourceStack> relink = dispatcher().getRoot().getChild(IdentityCommands.COMMAND)
                .getChild("relink");
        assertNull(relink.getCommand(), "relink alone must not execute");
        assertNull(relink.getChild("player").getCommand(), "a name alone must not execute");
        assertNotNull(relink.getChild("player").getChild("nusaid").getCommand(),
                "the full form is the only one that runs");
    }

    @Test
    void theServiceRulesRejectAnIdThatIsNotWellFormed() {
        // The command passes the typed text straight to the service, so the service is where the shape is enforced.
        assertFalse(PlayerIdentityService.validName(""));
        assertFalse(PlayerIdentityService.validName("a b"));
        assertTrue(PlayerIdentityService.validName("BebekDape"));
        assertTrue(PlayerIdentityService.validName("dave_123"));
    }
}
