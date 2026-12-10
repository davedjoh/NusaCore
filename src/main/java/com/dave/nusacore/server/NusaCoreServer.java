package com.dave.nusacore.server;

import com.dave.nusacore.core.config.SpawnConfig;
import com.dave.nusacore.core.horse.HorseCapPolicy;
import com.dave.nusacore.core.revival.RevivalPolicy;
import com.dave.nusacore.core.spawn.LobbyService;
import com.dave.nusacore.server.claim.ClaimCommands;
import com.dave.nusacore.server.claim.ClaimInspectRuntime;
import com.dave.nusacore.server.currency.PayCommands;
import com.dave.nusacore.server.currency.ScripCommands;
import com.dave.nusacore.server.economy.EconomyCommands;
import com.dave.nusacore.server.economy.EconomySnapshotRuntime;
import com.dave.nusacore.server.guild.GuildCommands;
import com.dave.nusacore.server.playtime.PlaytimeCommands;
import com.dave.nusacore.server.quest.QuestCommands;
import com.dave.nusacore.server.quest.QuestSignalRuntime;
import com.dave.nusacore.server.shop.ShopCommands;
import com.dave.nusacore.server.shop.ShopAdminRuntime;
import com.dave.nusacore.server.shop.ShopMenuRuntime;
import com.dave.nusacore.server.tax.TaxCommands;
import com.dave.nusacore.server.protection.ProtectionHooks;
import com.dave.nusacore.server.spawn.LobbyCommand;
import com.dave.nusacore.server.spawn.LobbyCountdownRuntime;
import com.dave.nusacore.server.spawn.SetLobbyCommand;
import com.dave.nusacore.core.spawn.SpawnRate;
import com.dave.nusacore.server.spawn.SpawnRateConfigLoader;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;
import com.dave.nusacore.server.storage.CurrencyStorageLifecycle;
import com.dave.nusacore.server.storage.GuildStorageLifecycle;
import com.dave.nusacore.server.storage.IdentityStorageLifecycle;
import com.dave.nusacore.server.storage.QuestStorageLifecycle;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;
import com.dave.nusacore.server.storage.TaxStorageLifecycle;
import com.dave.nusacore.server.horse.HorseCap;
import com.dave.nusacore.server.horse.HorseCapConfigLoader;
import com.dave.nusacore.server.revival.RevivalConfigLoader;
import com.dave.nusacore.server.revival.RevivalFee;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/** Wires the server gameplay features. Client code is never referenced here. */
public final class NusaCoreServer {
    private static final SpawnConfig SPAWN_CONFIG = SpawnConfig.DEFAULT;

    /** The lobby countdown, created once so its pending state lives for the whole server session. */
    private static LobbyCountdownRuntime lobbyCountdown;

    private NusaCoreServer() {
    }

    /**
     * Registers gameplay commands, the countdown tick and lifecycle hooks, and claim storage. Called once from the
     * server entrypoint.
     */
    public static void registerCommands() {
        LobbyService lobbyService = new LobbyService(SPAWN_CONFIG);
        LobbyCountdownRuntime countdown = LobbyCountdownRuntime.install(lobbyService);
        lobbyCountdown = countdown;
        LobbyCommand<ServerPlayer> lobbyCommand =
                new LobbyCommand<>(countdown.service(), CommandSourceStack::getPlayer);
        ClaimCommands claimCommands = new ClaimCommands(
                () -> ClaimStorageLifecycle.claimService().orElse(null));
        ScripCommands scripCommands = new ScripCommands(
                () -> CurrencyStorageLifecycle.service().orElse(null));
        PayCommands payCommands = new PayCommands(
                () -> CurrencyStorageLifecycle.service().orElse(null));
        GuildCommands guildCommands = new GuildCommands(
                () -> GuildStorageLifecycle.service().orElse(null));
        TaxCommands taxCommands = new TaxCommands(
                () -> TaxStorageLifecycle.service().orElse(null));
        QuestCommands questCommands = new QuestCommands(
                () -> QuestStorageLifecycle.service().orElse(null),
                () -> GuildStorageLifecycle.service().orElse(null));
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
            registerLobby(dispatcher, lobbyCommand);
            registerSetLobby(dispatcher, new SetLobbyCommand());
            claimCommands.register(dispatcher);
            scripCommands.register(dispatcher);
            payCommands.register(dispatcher);
            PlaytimeCommands.register(dispatcher);
            EconomyCommands.register(dispatcher, () -> CurrencyStorageLifecycle.service().orElse(null));
            guildCommands.register(dispatcher);
            questCommands.register(dispatcher);
            taxCommands.register(dispatcher);
            ShopCommands.register(dispatcher);
            com.dave.nusacore.server.identity.IdentityCommands.register(dispatcher);
            // One line at startup proves the tree a client receives is sendable; a bad argument type otherwise shows up
            // only as a refused join.
            com.dave.nusacore.server.command.CommandTreeCheck.verify(dispatcher);
        });
        com.dave.nusacore.server.claim.ClaimMenuRuntime.install();
        // The /menu rail: claims, quests, guild. The claim page hands out the wand that makes a claim.
        com.dave.nusacore.server.panel.PanelRuntime.install();
        com.dave.nusacore.server.claim.ClaimHudRuntime.install();
        com.dave.nusacore.server.claim.ClaimBorderRuntime.install();
        // Consume the read-only inspection gesture before the block-use protection callback.
        ClaimInspectRuntime.install();
        ProtectionHooks.install();
        // Storage opens on server start, not here, because the world path is only known once a server exists.
        ClaimStorageLifecycle.install();
        CurrencyStorageLifecycle.install();
        GuildStorageLifecycle.install();
        QuestStorageLifecycle.install();
        TaxStorageLifecycle.install();
        ShopStorageLifecycle.install();
        IdentityStorageLifecycle.install();
        ShopMenuRuntime.install();
        ShopAdminRuntime.install();
        EconomySnapshotRuntime.install();
        QuestSignalRuntime.install();
        // The revival fee is a passive cost, so it needs no command; the mixin asks it on the revive button.
        ServerLifecycleEvents.SERVER_STARTING.register(server ->
                RevivalFee.install(RevivalConfigLoader.load(server).policy().orElse(RevivalPolicy.none())));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> RevivalFee.clear());
        // The horse cap is passive as well: the taming and breeding mixins ask it, so it needs no command.
        ServerLifecycleEvents.SERVER_STARTING.register(server ->
                HorseCap.install(HorseCapConfigLoader.load(server).policy().orElse(HorseCapPolicy.none())));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> HorseCap.clear());
        // Spawning is passive too: the two spawn mixins ask the holder, and a server that configures nothing keeps
        // vanilla rates.
        ServerLifecycleEvents.SERVER_STARTING.register(server ->
                SpawnRate.install(SpawnRateConfigLoader.load(server)));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> SpawnRate.clear());
    }

    /**
     * Adds {@code /lobby} unless the dispatcher already has it. Another mod's command is never replaced, which
     * keeps NusaCore from breaking a server that already provides a lobby command.
     */
    static void registerLobby(CommandDispatcher<CommandSourceStack> dispatcher, LobbyCommand<?> lobbyCommand) {
        if (dispatcher.getRoot().getChild(LobbyCommand.NAME) != null) {
            return;
        }
        dispatcher.register(lobbyCommand.builder());
    }

    static void registerSetLobby(CommandDispatcher<CommandSourceStack> dispatcher, SetLobbyCommand command) {
        if (dispatcher.getRoot().getChild(SetLobbyCommand.NAME) != null) {
            return;
        }
        dispatcher.register(command.builder());
    }

    /** The countdown runtime for the current session, or {@code null} before the entrypoint ran. */
    public static LobbyCountdownRuntime lobbyCountdown() {
        return lobbyCountdown;
    }

    /**
     * The claim store for the running server, or {@code null} before the server starts or after it stops.
     *
     * <p>Reads must go through {@link com.dave.nusacore.core.claim.ClaimStore#findCached} so the game thread never
     * touches storage. Mutations go through the store's create, update, and delete, which commit before the cache
     * changes.
     */
    public static com.dave.nusacore.core.claim.ClaimStore claimStore() {
        return ClaimStorageLifecycle.store().orElse(null);
    }
}
