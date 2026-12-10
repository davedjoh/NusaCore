package com.dave.nusacore.server.playtime;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stat;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@code /playtime} through a real Brigadier dispatcher: the number comes from the vanilla play counter, never from a
 * NusaCore table, and another player is only readable while online.
 */
class PlaytimeCommandsTest {
    private static final UUID SELF = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID OTHER = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final int TWO_HOURS_THIRTY_FOUR = (2 * 60 + 34) * 20 * 60;

    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final List<String> answers = new ArrayList<>();
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final PlayerList players = mock(PlayerList.class);
    private MockedStatic<PermissionNodes> permissions;
    private ServerPlayer self;
    private ServerPlayer other;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setup() {
        permissions = mockStatic(PermissionNodes.class);
        when(server.getPlayerList()).thenReturn(players);
        self = player(SELF, "alice", TWO_HOURS_THIRTY_FOUR);
        other = player(OTHER, "bob", 12 * 60 * 20 * 60);
        when(players.getPlayers()).thenReturn(List.of(self, other));
        var commands = new PlaytimeCommands(source -> self,
                source -> name -> "bob".equals(name) ? Optional.of(other) : Optional.empty());
        dispatcher.register(commands.builder());
    }

    @AfterEach
    void closeMocks() {
        permissions.close();
    }

    @Test
    void selfReadsTheVanillaCounterAsHoursAndMinutes() throws Exception {
        grant(PermissionNodes.PLAYTIME_VIEW, true);
        assertEquals(1, execute("playtime"));
        assertEquals(List.of(MessageText.component(Messages.PLAYTIME_SELF, "2h 34m").getString()), answers);
    }

    @Test
    void anExactHourDropsTheZeroMinutes() throws Exception {
        self = player(SELF, "alice", 12 * 60 * 20 * 60);
        grant(PermissionNodes.PLAYTIME_VIEW, true);
        assertEquals(1, execute("playtime"));
        assertEquals(List.of(MessageText.component(Messages.PLAYTIME_SELF, "12h").getString()), answers);
    }

    @Test
    void aPlaytimeUnderOneMinuteReadsAsWords() throws Exception {
        self = player(SELF, "alice", 20 * 59);
        grant(PermissionNodes.PLAYTIME_VIEW, true);
        assertEquals(1, execute("playtime"));
        assertEquals(List.of(MessageText.component(Messages.PLAYTIME_SELF, "under a minute").getString()), answers);
    }

    @Test
    void anHourLessThanSixtyMinutesKeepsOnlyMinutes() throws Exception {
        self = player(SELF, "alice", 34 * 20 * 60);
        grant(PermissionNodes.PLAYTIME_VIEW, true);
        assertEquals(1, execute("playtime"));
        assertEquals(List.of(MessageText.component(Messages.PLAYTIME_SELF, "34m").getString()), answers);
    }

    @Test
    void readingAnotherPlayerNeedsItsOwnNode() throws Exception {
        grant(PermissionNodes.PLAYTIME_VIEW, true);
        grant(PermissionNodes.PLAYTIME_OTHERS, false);
        assertEquals(0, execute("playtime bob"));
        assertEquals(List.of(Messages.noPermission().getString()), answers);
    }

    @Test
    void anOnlinePlayerIsNamedWithTheirOwnCounter() throws Exception {
        grant(PermissionNodes.PLAYTIME_VIEW, true);
        grant(PermissionNodes.PLAYTIME_OTHERS, true);
        assertEquals(1, execute("playtime bob"));
        assertEquals(List.of(MessageText.component(Messages.PLAYTIME_OTHER, "bob", "12h").getString()), answers);
    }

    @Test
    void anOfflineNameIsRefusedInsteadOfReadFromDisk() throws Exception {
        grant(PermissionNodes.PLAYTIME_OTHERS, true);
        assertEquals(0, execute("playtime carol"));
        assertEquals(List.of(MessageText.component(Messages.PLAYTIME_TARGET_OFFLINE).getString()), answers);
    }

    @Test
    void theSelfNodeIsCheckedEvenForTheOwnCounter() throws Exception {
        grant(PermissionNodes.PLAYTIME_VIEW, false);
        assertEquals(0, execute("playtime"));
        assertEquals(List.of(Messages.noPermission().getString()), answers);
    }

    @Test
    void completionSuggestsOnlineNames() throws Exception {
        var parsed = dispatcher.parse("playtime ", stack(self));
        List<String> suggested = dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
        assertEquals(List.of("alice", "bob"), suggested);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void grant(String node, boolean allowed) {
        permissions.when(() -> PermissionNodes.check(any(CommandSourceStack.class), eq(node))).thenReturn(allowed);
    }

    private int execute(String command) throws Exception {
        return dispatcher.execute(command, stack(self));
    }

    private CommandSourceStack stack(ServerPlayer source) {
        return new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0, "test",
                Component.literal("test"), server, source);
    }

    private ServerPlayer player(UUID id, String name, int ticks) {
        ServerPlayer actor = mock(ServerPlayer.class);
        when(actor.getUUID()).thenReturn(id);
        when(actor.getServer()).thenReturn(server);
        when(actor.getGameProfile()).thenReturn(new com.mojang.authlib.GameProfile(id, name));
        when(actor.acceptsSuccess()).thenReturn(true);
        when(actor.acceptsFailure()).thenReturn(true);
        when(actor.shouldInformAdmins()).thenReturn(false);
        ServerStatsCounter stats = mock(ServerStatsCounter.class);
        doReturn(ticks).when(stats).getValue(ArgumentMatchers.<Stat<?>>any());
        when(actor.getStats()).thenReturn(stats);
        doAnswer(call -> {
            answers.add(call.<Component>getArgument(0).getString());
            return null;
        }).when(actor).sendSystemMessage(any(Component.class));
        return actor;
    }
}