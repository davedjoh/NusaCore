package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.shop.BulkPricing;
import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopConfig;
import com.dave.nusacore.core.shop.ShopLine;
import com.dave.nusacore.core.shop.ShopRepository;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.network.ShopActionRequest;
import com.dave.nusacore.network.ShopActionResultPayload;
import com.dave.nusacore.network.ShopPayload;
import com.dave.nusacore.network.ShopPreviewPayload;
import com.dave.nusacore.network.ShopPreviewRequest;
import com.dave.nusacore.network.ShopProtocol;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShopMenuCatalogTest {
    private static final String DIAMOND = "minecraft:diamond";
    private static final String IRON = "minecraft:raw_iron";
    private static final List<ShopLine> ONE = List.of(new ShopLine(DIAMOND, 2));
    private final List<CustomPacketPayload> packets = new ArrayList<>();
    private final List<ShopRepository.SaleRecord> writes = new ArrayList<>();
    private final ShopMenuRuntime menus = new ShopMenuRuntime();
    private final ShopRepository repo = mock(ShopRepository.class);
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final ServerPlayer player = mock(ServerPlayer.class);
    private MockedStatic<PermissionNodes> permissions;
    private MockedStatic<ServerPlayNetworking> net;
    private MockedStatic<ShopStorageLifecycle> storage;
    private ShopService shop;
    private Inventory bag;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setup() {
        UUID seller = UUID.randomUUID();
        var playerList = mock(PlayerList.class);
        when(server.getPlayerList()).thenReturn(playerList);
        when(playerList.getPlayer(seller)).thenReturn(player);
        when(player.getServer()).thenReturn(server);
        when(player.getUUID()).thenReturn(seller);
        doAnswer(call -> { call.<Runnable>getArgument(0).run(); return null; }).when(server).execute(any());
        bag = new Inventory(player);
        bag.items.set(0, new ItemStack(Items.DIAMOND, 2));
        bag.items.set(1, new ItemStack(Items.RAW_IRON, 3));
        when(player.getInventory()).thenReturn(bag);
        when(repo.loadAll()).thenReturn(CompletableFuture.completedFuture(
                StorageResult.success(new ShopRepository.ShopSnapshot(Map.of(), List.of()))));
        var initial = new ShopConfig.Configured(new ShopCatalog(Map.of(DIAMOND, 25L, IRON, 8L)),
                new BulkPricing(16, 2, 40, 1));
        shop = new ShopService(repo, initial, Clock.systemUTC());
        assertTrue(shop.load().join().ok());
        permissions = mockStatic(PermissionNodes.class);
        net = mockStatic(ServerPlayNetworking.class);
        storage = mockStatic(ShopStorageLifecycle.class);
        storage.when(ShopStorageLifecycle::service).thenReturn(Optional.of(shop));
        permissions.when(() -> PermissionNodes.check(player, PermissionNodes.SHOP_SELL)).thenReturn(true);
        net.when(() -> ServerPlayNetworking.canSend(eq(player), any(CustomPacketPayload.Type.class))).thenReturn(true);
        net.when(() -> ServerPlayNetworking.send(eq(player), any(CustomPacketPayload.class))).thenAnswer(call -> {
            packets.add(call.getArgument(1));
            return null;
        });
        assertTrue(menus.open(player));
    }

    @AfterEach
    void closeMocks() {
        if (storage != null) storage.close();
        if (net != null) net.close();
        if (permissions != null) permissions.close();
    }

    @Test
    void changingAQuotedPriceRequiresAQuoteAtTheNewPriceBeforeItemsCanBeTaken() {
        preview(1, ONE);
        assertEquals(50, last(ShopPreviewPayload.class).total());
        var quotedAt = last(ShopPayload.class);
        shop.publishCatalog(new ShopCatalog(Map.of(DIAMOND, 30L, IRON, 8L)));
        menus.catalogChanged(server);
        assertTrue(last(ShopPayload.class).revision() > quotedAt.revision());

        sell(1, ONE);
        assertEquals(ShopActionResultPayload.STALE_MENU, last(ShopActionResultPayload.class).messageKey());
        assertEquals(2, bag.items.getFirst().getCount());
        verify(repo, never()).applySale(any());

        preview(2, ONE);
        assertEquals(60, last(ShopPreviewPayload.class).total());
        when(repo.applySale(any())).thenAnswer(call -> {
            writes.add(call.getArgument(0));
            return CompletableFuture.completedFuture(StorageResult.success(new ShopRepository.SaleOutcome(true, 60)));
        });
        sell(2, ONE);
        assertEquals(Messages.SHOP_SOLD_BATCH, last(ShopActionResultPayload.class).messageKey());
        assertEquals(60, writes.getFirst().amount());
        assertTrue(bag.items.getFirst().isEmpty());
    }

    @Test
    void aBatchAlreadyAcceptedKeepsItsBasePricesEvenIfAnItemIsRemovedFromTheCatalog() {
        List<ShopLine> box = List.of(ONE.getFirst(), new ShopLine(IRON, 3));
        var firstCommit = new CompletableFuture<StorageResult<ShopRepository.SaleOutcome>>();
        when(repo.applySale(any())).thenAnswer(call -> {
            writes.add(call.getArgument(0));
            return writes.size() == 1 ? firstCommit : CompletableFuture.completedFuture(
                    StorageResult.success(new ShopRepository.SaleOutcome(true, 74)));
        });
        preview(1, box);
        assertEquals(74, last(ShopPreviewPayload.class).total());
        sell(1, box);
        assertEquals(1, writes.size());
        assertEquals(3, bag.items.get(1).getCount());
        shop.publishCatalog(new ShopCatalog(Map.of(DIAMOND, 30L)));
        menus.catalogChanged(server);
        firstCommit.complete(StorageResult.success(new ShopRepository.SaleOutcome(true, 50)));
        assertEquals(List.of(50L, 24L), writes.stream().map(ShopRepository.SaleRecord::amount).toList());
        assertTrue(bag.items.get(1).isEmpty());
        assertEquals(Messages.SHOP_SOLD_BATCH, last(ShopActionResultPayload.class).messageKey());
        assertFalse(shop.catalog().orElseThrow().buys(IRON));
    }

    private void preview(long request, List<ShopLine> lines) {
        var snapshot = last(ShopPayload.class);
        menus.preview(player, new ShopPreviewRequest(ShopProtocol.PREVIEW_VERSION, snapshot.menuId(),
                snapshot.revision(), request, lines));
    }

    private void sell(long request, List<ShopLine> lines) {
        var snapshot = last(ShopPayload.class);
        menus.sell(player, new ShopActionRequest(ShopProtocol.ACTION_VERSION, snapshot.menuId(), snapshot.revision(),
                request, lines));
    }

    private <T> T last(Class<T> type) {
        return packets.reversed().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }
}
