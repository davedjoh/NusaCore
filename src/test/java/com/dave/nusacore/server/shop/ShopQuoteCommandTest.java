package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.shop.ShopCatalogFile;
import com.dave.nusacore.core.shop.ShopRepository;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@code /shop quote} through a real Brigadier dispatcher and the real {@link ShopService}: the figure a player reads
 * is the same figure a sale would pay, without touching the wallet, the ledger, or the seller's penalty.
 */
class ShopQuoteCommandTest {
    private static final UUID PLAYER = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String DIAMOND = "minecraft:diamond";

    @TempDir Path dir;
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final List<String> answers = new ArrayList<>();
    private final MinecraftServer server = mock(MinecraftServer.class);
    private MockedStatic<PermissionNodes> permissions;
    private MockedStatic<ShopStorageLifecycle> storage;
    private ShopRepository repository;
    private ShopService shop;
    private ServerPlayer player;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setup() throws Exception {
        Path config = Files.writeString(dir.resolve("nusacore-shop.json"), """
                {"bulkThreshold":16,"bulkDropPercentPerUnit":2,"bulkFloorPercent":40,
                 "bulkRecoveryPercentPerHour":1,
                 "prices":{"minecraft:diamond":25,"minecraft:coal":1}}
                """);
        var file = ShopCatalogFile.load(config);
        repository = mock(ShopRepository.class);
        shop = new ShopService(repository, file.config().configured().orElseThrow(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        permissions = mockStatic(PermissionNodes.class);
        storage = mockStatic(ShopStorageLifecycle.class);
        storage.when(ShopStorageLifecycle::service).thenReturn(Optional.of(shop));
        player = mockPlayer();
        dispatcher.register(ShopCommands.builder());
    }

    @AfterEach
    void closeMocks() {
        if (storage != null) storage.close();
        if (permissions != null) permissions.close();
    }

    @Test
    void theQuoteIsTheExactPaymentAndNothingIsWritten() throws Exception {
        seed(Map.of());
        assertTrue(shop.load().join().ok());
        grantSell(true);

        assertEquals(1, execute("shop quote minecraft:diamond 20"));
        assertEquals(List.of(MessageText.component(Messages.SHOP_QUOTE_LINE,
                ShopInventory.displayName(DIAMOND), 20, 495L, 25L, 99).getString()), answers);
        verify(repository, never()).applySale(any());
    }

    @Test
    void thePenaltyBelongsToTheSellerAndAnotherPlayerSeesTheFullQuote() throws Exception {
        seed(Map.of(new ShopRepository.PriceKey(PLAYER, DIAMOND),
                new ShopRepository.PriceState(10, NOW)));
        assertTrue(shop.load().join().ok());
        grantSell(true);

        assertEquals(1, execute("shop quote minecraft:diamond 20"));
        assertTrue(answers.getFirst().contains("445 Scrip"), answers.getFirst());

        answers.clear();
        ServerPlayer other = mockPlayer();
        when(other.getUUID()).thenReturn(OTHER);
        assertEquals(1, execute("shop quote minecraft:diamond 20", other));
        assertTrue(answers.getFirst().contains("495 Scrip"), answers.getFirst());
        verify(repository, never()).applySale(any());
    }

    @Test
    void anItemTheShopDoesNotBuyIsNamedAndAQuoteThatRoundsToZeroIsRefused() throws Exception {
        seed(Map.of(new ShopRepository.PriceKey(PLAYER, "minecraft:coal"),
                new ShopRepository.PriceState(60, NOW)));
        assertTrue(shop.load().join().ok());
        grantSell(true);

        assertEquals(0, execute("shop quote minecraft:bread 1"));
        assertEquals(List.of(MessageText.component(Messages.SHOP_ITEM_NOT_BUYABLE, "Bread").getString()), answers);

        answers.clear();
        assertEquals(0, execute("shop quote minecraft:coal 1"));
        assertEquals(List.of(MessageText.component(Messages.SHOP_QUOTE_TOO_SMALL, "Coal").getString()), answers);
    }

    @Test
    void theQuoteCommandChecksPermissionAndShopReadiness() throws Exception {
        seed(Map.of());
        assertTrue(shop.load().join().ok());
        grantSell(false);
        assertEquals(0, execute("shop quote minecraft:diamond 1"));
        assertEquals(List.of(Messages.noPermission().getString()), answers);

        answers.clear();
        grantSell(true);
        storage.when(ShopStorageLifecycle::service).thenReturn(Optional.empty());
        assertEquals(0, execute("shop quote minecraft:diamond 1"));
        assertEquals(List.of(MessageText.component(Messages.SHOP_STORAGE_UNAVAILABLE).getString()), answers);

        answers.clear();
        ShopService loading = new ShopService(repository, null, Clock.fixed(NOW, ZoneOffset.UTC));
        storage.when(ShopStorageLifecycle::service).thenReturn(Optional.of(loading));
        assertEquals(0, execute("shop quote minecraft:diamond 1"));
        assertEquals(List.of(MessageText.component(Messages.SHOP_STORAGE_LOADING).getString()), answers);
    }

    @Test
    void completionSuggestsOnlyItemsTheShopBuys() throws Exception {
        seed(Map.of());
        assertTrue(shop.load().join().ok());
        grantSell(true);

        var parsed = dispatcher.parse("shop quote minecraft:d", stack(player));
        List<String> suggested = dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
        assertEquals(List.of(DIAMOND), suggested);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void seed(Map<ShopRepository.PriceKey, ShopRepository.PriceState> prices) {
        when(repository.loadAll()).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.success(new ShopRepository.ShopSnapshot(prices, List.of()))));
    }

    private void grantSell(boolean allowed) {
        permissions.when(() -> PermissionNodes.check(any(CommandSourceStack.class), eq(PermissionNodes.SHOP_SELL)))
                .thenReturn(allowed);
    }

    private int execute(String command) throws Exception {
        return execute(command, player);
    }

    private int execute(String command, ServerPlayer source) throws Exception {
        return dispatcher.execute(command, stack(source));
    }

    private CommandSourceStack stack(ServerPlayer source) {
        return new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0, "test",
                Component.literal("test"), server, source);
    }

    @SuppressWarnings("unchecked")
    private ServerPlayer mockPlayer() {
        ServerPlayer actor = mock(ServerPlayer.class);
        when(actor.getUUID()).thenReturn(PLAYER);
        when(actor.getServer()).thenReturn(server);
        when(actor.acceptsSuccess()).thenReturn(true);
        when(actor.acceptsFailure()).thenReturn(true);
        when(actor.shouldInformAdmins()).thenReturn(false);
        doAnswer(call -> {
            answers.add(call.<Component>getArgument(0).getString());
            return null;
        }).when(actor).sendSystemMessage(any(Component.class));
        return actor;
    }
}