package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.message.ClaimMenuText;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;
import net.fabricmc.fabric.api.util.TriState;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The {@code /menu} command driven through a real Brigadier dispatcher and the real permission gate.
 *
 * <p>What this covers is the part that runs before any network call: name ownership, the permission check, and the
 * refusal of a non-player source. What it cannot cover is everything past the player lookup — {@code canSend}, the
 * throttle window, the snapshot, and {@code ServerPlayNetworking.send} all need a live server and a client that
 * speaks the protocol. Those paths are unverified until a two-account runtime test happens, and no unit test here
 * should be read as evidence that a screen appears in game.
 */
class ClaimMenuRuntimeCommandTest {
    /** Answers only the menu node, so this test cannot mask the no-provider fallback of other packages. */
    private static final AtomicReference<TriState> MENU_NODE = new AtomicReference<>(TriState.DEFAULT);

    static {
        PermissionCheckEvent.EVENT.register((source, permission) ->
                PermissionNodes.MENU_OPEN.equals(permission) ? MENU_NODE.get() : TriState.DEFAULT);
    }

    private final ClaimMenuRuntime runtime = new ClaimMenuRuntime();
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

    /**
     * {@code net.minecraft.commands.Commands} reads a vanilla registry while its own class initialises, and the
     * command builder is what the registration path calls. Without the bootstrap the class stays erroneously
     * initialised for the rest of the test JVM, which would break unrelated tests that read blocks.
     */
    @BeforeAll
    static void bootstrapRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void clearPermissions() {
        MENU_NODE.set(TriState.DEFAULT);
    }

    @Test
    void withNoProviderTheMenuIsDeniedAndNothingIsSent() throws Exception {
        runtime.registerMenuCommand(dispatcher);
        RecordingSource source = new RecordingSource();

        int result = dispatcher.execute(ClaimMenuRuntime.COMMAND, stack(source));

        assertEquals(0, result, "a denied command reports no success");
        assertEquals(List.of(text(Messages.NO_PERMISSION)), source.messages,
                "the shared denial line is the only message");
    }

    @Test
    void anExplicitDenialIsTreatedTheSameAsNoProvider() throws Exception {
        runtime.registerMenuCommand(dispatcher);
        MENU_NODE.set(TriState.FALSE);
        RecordingSource source = new RecordingSource();

        assertEquals(0, dispatcher.execute(ClaimMenuRuntime.COMMAND, stack(source)));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), source.messages);
    }

    @Test
    void aGrantedNodeReachesThePlayerCheckAndRefusesConsole() throws Exception {
        runtime.registerMenuCommand(dispatcher);
        MENU_NODE.set(TriState.TRUE);
        RecordingSource source = new RecordingSource();

        int result = dispatcher.execute(ClaimMenuRuntime.COMMAND, stack(source));

        assertEquals(0, result);
        assertEquals(List.of(ClaimMenuText.PLAYER_REQUIRED), source.messages,
                "past the permission gate, console is refused before any network check");
    }

    @Test
    void theCommandIsRegisteredUnderTheMenuName() {
        runtime.registerMenuCommand(dispatcher);

        var menu = dispatcher.getRoot().getChild(ClaimMenuRuntime.COMMAND);
        assertNotNull(menu, "/menu is registered");
        assertNotNull(menu.getCommand(), "/menu has an executable action");
        assertTrue(menu.getChildren().isEmpty(), "/menu takes no arguments and has no subcommands");
    }

    @Test
    void anotherModsMenuCommandIsNeverReplaced() throws Exception {
        var existing = dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal(ClaimMenuRuntime.COMMAND)
                .executes(context -> 7));

        runtime.registerMenuCommand(dispatcher);

        assertSame(existing, dispatcher.getRoot().getChild(ClaimMenuRuntime.COMMAND),
                "an existing /menu must win instead of being replaced");
        RecordingSource source = new RecordingSource();
        assertEquals(7, dispatcher.execute(ClaimMenuRuntime.COMMAND, stack(source)),
                "the other mod's command still answers");
        assertEquals(List.of(), source.messages, "NusaCore stays silent when it skips its own command");
    }

    private static String text(String key, Object... arguments) {
        return MessageText.component(key, arguments).getString();
    }

    private static CommandSourceStack stack(CommandSource source) {
        return new CommandSourceStack(
                source,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                null,
                "test",
                Component.literal("test"),
                null,
                null);
    }

    /** Records what the command sent back. Success and failure lines both arrive as system messages. */
    private static final class RecordingSource implements CommandSource {
        private final List<String> messages = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }
}
