package com.dave.nusacore.server;

import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.server.spawn.SetLobbyCommand;
import com.mojang.brigadier.CommandDispatcher;
import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SetLobbyCommandTest {
    private static final ThreadLocal<Set<String>> GRANTS = new ThreadLocal<>();

    @BeforeAll
    static void installScopedPermissionProvider() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            Set<String> grants = GRANTS.get();
            return grants != null && grants.contains(permission) ? TriState.TRUE : TriState.DEFAULT;
        });
    }

    @AfterEach
    void clearScopedPermissionProvider() {
        GRANTS.remove();
    }

    @Test
    void successfulExecutionUsesPlayerPositionAndYawAndReportsVanillaSpawn() throws Exception {
        Fixture fixture = fixture(Level.OVERWORLD, true, true);
        GRANTS.set(Set.of(PermissionNodes.SPAWN_SET_LOBBY));

        int result = fixture.execute();

        assertEquals(1, result);
        verify(fixture.level).setDefaultSpawnPos(fixture.position, fixture.yaw);
        var message = captureSuccess(fixture.source);
        assertTrue(message.get().getString().contains("(12, 73, -9)"));
        assertTrue(message.get().getString().contains("/lobby"));
    }

    @Test
    void defaultDenyLobbyGrantAndRevocationDoNotMutate() throws Exception {
        Fixture fixture = fixture(Level.OVERWORLD, true, true);

        GRANTS.set(Set.of());
        // Vanilla operator status is not a substitute for the dedicated LuckPerms node.
        when(fixture.source.hasPermission(anyInt())).thenReturn(true);
        assertEquals(0, fixture.execute());
        verify(fixture.level, never()).setDefaultSpawnPos(any(), anyFloat());

        clearInvocations(fixture.source, fixture.level);
        when(fixture.source.getPlayer()).thenReturn(fixture.player);
        GRANTS.set(Set.of(PermissionNodes.SPAWN_LOBBY));
        assertEquals(0, fixture.execute());
        verify(fixture.level, never()).setDefaultSpawnPos(any(), anyFloat());

        clearInvocations(fixture.source, fixture.level);
        when(fixture.source.getPlayer()).thenReturn(fixture.player);
        GRANTS.set(Set.of(PermissionNodes.SPAWN_SET_LOBBY));
        assertEquals(1, fixture.execute());
        verify(fixture.level).setDefaultSpawnPos(fixture.position, fixture.yaw);

        clearInvocations(fixture.source, fixture.level);
        when(fixture.source.getPlayer()).thenReturn(fixture.player);
        GRANTS.set(Set.of());
        assertEquals(0, fixture.execute());
        verify(fixture.level, never()).setDefaultSpawnPos(any(), anyFloat());
    }

    @Test
    void nonplayerWrongDimensionAndBoundsDoNotMutate() throws Exception {
        Fixture nonplayer = fixture(Level.OVERWORLD, true, true);
        when(nonplayer.source.getPlayer()).thenReturn(null);
        GRANTS.set(Set.of(PermissionNodes.SPAWN_SET_LOBBY));
        assertEquals(0, nonplayer.execute());
        verify(nonplayer.level, never()).setDefaultSpawnPos(any(), anyFloat());

        Fixture nether = fixture(Level.NETHER, true, true);
        assertEquals(0, nether.execute());
        verify(nether.level, never()).setDefaultSpawnPos(any(), anyFloat());

        Fixture outOfBounds = fixture(Level.OVERWORLD, false, true);
        assertEquals(0, outOfBounds.execute());
        verify(outOfBounds.level, never()).setDefaultSpawnPos(any(), anyFloat());

        Fixture outsideBorder = fixture(Level.OVERWORLD, true, false);
        assertEquals(0, outsideBorder.execute());
        verify(outsideBorder.level, never()).setDefaultSpawnPos(any(), anyFloat());
    }

    @Test
    void registrationPreservesAnExistingSetLobbyCommand() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        var existing = dispatcher.register(net.minecraft.commands.Commands.literal(SetLobbyCommand.NAME)
                .executes(context -> 7));

        NusaCoreServer.registerSetLobby(dispatcher, new SetLobbyCommand());

        assertSame(existing, dispatcher.getRoot().getChild(SetLobbyCommand.NAME));
    }

    private static Supplier<Component> captureSuccess(CommandSourceStack source) {
        ArgumentCaptor<Supplier<Component>> captor = ArgumentCaptor.captor();
        verify(source).sendSuccess(captor.capture(), eq(false));
        return captor.getValue();
    }

    private static Fixture fixture(net.minecraft.resources.ResourceKey<Level> dimension, boolean inBounds,
            boolean inBorder) {
        CommandSourceStack source = mock(CommandSourceStack.class);
        ServerPlayer player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        WorldBorder border = mock(WorldBorder.class);
        var position = new net.minecraft.core.BlockPos(12, 73, -9);
        float yaw = 137.5F;
        when(source.getPlayer()).thenReturn(player);
        when(player.createCommandSourceStack()).thenReturn(source);
        when(player.serverLevel()).thenReturn(level);
        when(player.blockPosition()).thenReturn(position);
        when(player.getYRot()).thenReturn(yaw);
        when(level.dimension()).thenReturn(dimension);
        when(level.isInWorldBounds(position)).thenReturn(inBounds);
        when(level.getWorldBorder()).thenReturn(border);
        when(border.isWithinBounds(position)).thenReturn(inBorder);
        return new Fixture(source, player, level, position, yaw);
    }

    private record Fixture(CommandSourceStack source, ServerPlayer player, ServerLevel level,
            net.minecraft.core.BlockPos position, float yaw) {
        int execute() throws Exception {
            CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
            NusaCoreServer.registerSetLobby(dispatcher, new SetLobbyCommand());
            return dispatcher.execute(SetLobbyCommand.NAME, source);
        }
    }
}
