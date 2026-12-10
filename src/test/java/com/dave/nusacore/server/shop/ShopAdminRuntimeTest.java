package com.dave.nusacore.server.shop;

import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.shop.ShopCatalogFile;
import com.dave.nusacore.core.shop.ShopRepository;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.network.ShopAdminPayload;
import com.dave.nusacore.network.ShopAdminPayload.Result;
import com.dave.nusacore.network.ShopAdminPayload.State;
import com.dave.nusacore.network.ShopAdminRequest;
import com.dave.nusacore.network.ShopAdminRequest.Operation;
import com.dave.nusacore.server.storage.ShopStorageLifecycle;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShopAdminRuntimeTest {
    private static final String DIAMOND = "minecraft:diamond";
    private static final String SPONGE = "minecraft:sponge";
    private static final String IRON = "minecraft:iron_ingot";

    @TempDir Path dir;
    private final ArrayDeque<Runnable> writes = new ArrayDeque<>();
    private final Map<ServerPlayer, List<ShopAdminPayload>> packets = new HashMap<>();
    private final Map<ServerPlayer, List<String>> chat = new HashMap<>();
    private final ShopAdminRuntime editor = new ShopAdminRuntime(writes::addLast);
    private final MinecraftServer server = mock(MinecraftServer.class);
    private MockedStatic<PermissionNodes> permissions;
    private MockedStatic<ServerPlayNetworking> net;
    private MockedStatic<ShopStorageLifecycle> storage;
    private ShopService shop;
    private Path config;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setup() throws Exception {
        config = Files.writeString(dir.resolve("nusacore-shop.json"), """
                {"bulkThreshold":16,"bulkDropPercentPerUnit":2,"bulkFloorPercent":40,
                 "bulkRecoveryPercentPerHour":1,"prices":{"minecraft:diamond":25}}
                """);
        var file = ShopCatalogFile.load(config);
        var repo = mock(ShopRepository.class);
        when(repo.loadAll()).thenReturn(CompletableFuture.completedFuture(
                StorageResult.success(new ShopRepository.ShopSnapshot(Map.of(), List.of()))));
        shop = new ShopService(repo, file.config().configured().orElseThrow(), Clock.systemUTC());
        assertTrue(shop.load().join().ok());
        permissions = mockStatic(PermissionNodes.class);
        net = mockStatic(ServerPlayNetworking.class);
        storage = mockStatic(ShopStorageLifecycle.class);
        storage.when(ShopStorageLifecycle::service).thenReturn(Optional.of(shop));
        storage.when(ShopStorageLifecycle::catalogFile).thenReturn(Optional.of(file));
        net.when(() -> ServerPlayNetworking.send(any(ServerPlayer.class), any(ShopAdminPayload.class)))
                .thenAnswer(call -> {
                    packets.get(call.<ServerPlayer>getArgument(0)).add(call.getArgument(1));
                    return null;
                });
        doAnswer(call -> { call.<Runnable>getArgument(0).run(); return null; }).when(server).execute(any());
    }

    @AfterEach
    void closeMocks() {
        if (storage != null) storage.close();
        if (net != null) net.close();
        if (permissions != null) permissions.close();
    }

    @Test
    void catalogChangesOnlyAfterCommitAndOtherEditorsDoNotOverwriteANewerRevision() throws Exception {
        var admin = player(true);
        var other = player(true);
        assertTrue(editor.openEditor(admin));
        assertTrue(editor.openEditor(other));
        var opened = last(admin);
        var otherOpened = last(other);
        assertEquals(Result.OPEN, opened.result());
        assertTrue(opened.entries().contains(new ShopAdminPayload.Entry(SPONGE, 0, true)));
        edit(admin, opened, 1, Operation.UPDATE, DIAMOND, 30);
        assertEquals(25, livePrice(DIAMOND));
        assertEquals(25, diskPrice(DIAMOND));
        assertSame(opened, last(admin));

        edit(other, otherOpened, 1, Operation.UPDATE, DIAMOND, 40);
        assertEquals(Result.BUSY, last(other).result());
        assertEquals(1, writes.size());
        writes.removeFirst().run();
        assertEquals(30, livePrice(DIAMOND));
        assertEquals(30, diskPrice(DIAMOND));
        assertEquals(Result.SAVED, last(admin).result());
        assertEquals(Result.SYNC, last(other).result());
        assertEquals(opened.revision() + 1, last(other).revision());

        edit(other, otherOpened, 2, Operation.UPDATE, DIAMOND, 40);
        assertEquals(Result.STALE, last(other).result());
        assertTrue(writes.isEmpty());
        edit(admin, last(admin), 1, Operation.UPDATE, DIAMOND, 40);
        assertTrue(writes.isEmpty(), "replayed request must not write again");

        edit(admin, last(admin), 2, Operation.REMOVE, DIAMOND, 0);
        writes.removeFirst().run();
        assertEquals(0, livePrice(DIAMOND));
        assertEquals(0, diskPrice(DIAMOND));
        assertTrue(last(admin).entries().contains(new ShopAdminPayload.Entry(DIAMOND, 0, true)));
        edit(admin, last(admin), 3, Operation.ADD, SPONGE, 100);
        writes.removeFirst().run();
        assertEquals(100, diskPrice(SPONGE));
        assertEquals(100, livePrice(SPONGE));
    }

    @Test
    void anEditorNeedsItsOwnSessionAndPermissionOnEveryWrite() {
        var admin = player(true);
        var visitor = player(false);
        assertFalse(editor.openEditor(visitor));
        assertTrue(editor.openEditor(admin));
        var opened = last(admin);
        edit(visitor, opened, 1, Operation.UPDATE, DIAMOND, 30);
        assertTrue(packets.get(visitor).isEmpty());
        edit(admin, opened, 1, Operation.ADD, "minecraft:iron_ingot", 500);
        assertEquals(Result.NOT_APPROVED, last(admin).result());

        assertTrue(editor.openEditor(admin));
        var newEditor = last(admin);
        edit(admin, opened, 2, Operation.CLOSE, "", 0);
        edit(admin, opened, 3, Operation.UPDATE, DIAMOND, 30);
        assertSame(newEditor, last(admin));
        permissions.when(() -> PermissionNodes.check(admin, PermissionNodes.SHOP_CATALOG)).thenReturn(false);
        edit(admin, newEditor, 1, Operation.UPDATE, DIAMOND, 30);
        assertEquals(State.DENIED, last(admin).state());
        assertTrue(last(admin).entries().isEmpty());
        assertTrue(writes.isEmpty());
        assertEquals(25, livePrice(DIAMOND));
    }

    @Test
    void anExternalConfigChangeLeavesLivePricesUntouchedAndBlocksFurtherWrites() throws Exception {
        var admin = player(true);
        assertTrue(editor.openEditor(admin));
        var opened = last(admin);
        edit(admin, opened, 1, Operation.UPDATE, DIAMOND, 30);
        var external = Files.readString(config).replace(":25", ":45");
        Files.writeString(config, external);
        writes.removeFirst().run();
        assertEquals(State.FILE_CHANGED, last(admin).state());
        assertEquals(25, livePrice(DIAMOND));
        assertEquals(45, diskPrice(DIAMOND));
        edit(admin, opened, 2, Operation.UPDATE, DIAMOND, 30);
        assertTrue(writes.isEmpty());
    }

    @Test
    void aHeldItemCanBeAddedAndThenUpdatedFromTheCatalog() throws Exception {
        var admin = playerHolding(true, Items.IRON_INGOT);
        assertTrue(editor.openEditor(admin));
        var opened = last(admin);
        edit(admin, opened, 1, Operation.ADD, IRON, 5);
        writes.removeFirst().run();
        assertEquals(Result.SAVED, last(admin).result());
        assertEquals(5, livePrice(IRON));
        assertEquals(5, diskPrice(IRON));
        assertEquals(new ShopAdminPayload.Entry(IRON, 5, true), entry(last(admin), IRON));

        when(admin.getMainHandItem()).thenReturn(ItemStack.EMPTY);
        edit(admin, last(admin), 2, Operation.UPDATE, IRON, 7);
        writes.removeFirst().run();
        assertEquals(Result.SAVED, last(admin).result());
        assertEquals(7, livePrice(IRON));
        assertEquals(7, diskPrice(IRON));
    }

    @Test
    void aSecondAdminCannotAddANonRosterItemWithoutHoldingIt() {
        var first = playerHolding(true, Items.IRON_INGOT);
        var second = player(true);
        assertTrue(editor.openEditor(first));
        assertTrue(editor.openEditor(second));
        edit(first, last(first), 1, Operation.ADD, IRON, 5);
        writes.removeFirst().run();
        var synced = last(second);
        assertEquals(Result.SYNC, synced.result());
        edit(second, synced, 1, Operation.ADD, "minecraft:gold_ingot", 9);
        assertEquals(Result.NOT_APPROVED, last(second).result());
        assertTrue(writes.isEmpty());
    }

    @Test
    void undoingARepriceRestoresTheOldPriceAndThenTheSlotIsEmpty() throws Exception {
        var admin = player(true);
        assertTrue(editor.openEditor(admin));
        edit(admin, last(admin), 1, Operation.UPDATE, DIAMOND, 30);
        writes.removeFirst().run();
        assertEquals(Result.SAVED, last(admin).result());

        assertTrue(editor.previewUndo(admin));
        assertTrue(lastChat(admin).contains("25"), lastChat(admin));
        assertTrue(editor.confirmUndo(admin));
        assertEquals(1, writes.size());
        writes.removeFirst().run();
        assertEquals(25, livePrice(DIAMOND));
        assertEquals(25, diskPrice(DIAMOND));
        assertTrue(lastChat(admin).contains("25"), lastChat(admin));

        assertFalse(editor.previewUndo(admin));
        assertEquals(MessageText.component(Messages.SHOP_UNDO_NONE).getString(), lastChat(admin));
    }

    @Test
    void undoingAnAddRemovesItAndUndoingARemoveRestoresThePrice() throws Exception {
        var admin = player(true);
        assertTrue(editor.openEditor(admin));
        edit(admin, last(admin), 1, Operation.ADD, SPONGE, 100);
        writes.removeFirst().run();
        assertEquals(100, livePrice(SPONGE));

        assertTrue(editor.previewUndo(admin));
        assertTrue(editor.confirmUndo(admin));
        writes.removeFirst().run();
        assertEquals(0, livePrice(SPONGE));
        assertEquals(0, diskPrice(SPONGE));
        assertTrue(lastChat(admin).startsWith("Undo saved"), lastChat(admin));

        edit(admin, last(admin), 2, Operation.REMOVE, DIAMOND, 0);
        writes.removeFirst().run();
        assertEquals(0, livePrice(DIAMOND));

        assertTrue(editor.previewUndo(admin));
        assertTrue(editor.confirmUndo(admin));
        writes.removeFirst().run();
        assertEquals(25, livePrice(DIAMOND));
        assertEquals(25, diskPrice(DIAMOND));
    }

    @Test
    void undoWillNotPriceAnUnapprovedLegacyItemAgain() throws Exception {
        var admin = playerHolding(true, Items.IRON_INGOT);
        assertTrue(editor.openEditor(admin));
        edit(admin, last(admin), 1, Operation.ADD, IRON, 5);
        writes.removeFirst().run();
        when(admin.getMainHandItem()).thenReturn(ItemStack.EMPTY);
        edit(admin, last(admin), 2, Operation.REMOVE, IRON, 0);
        writes.removeFirst().run();

        assertTrue(editor.previewUndo(admin));
        assertTrue(lastChat(admin).contains("5"), lastChat(admin));
        assertFalse(editor.confirmUndo(admin));
        assertTrue(writes.isEmpty(), "an unapproved legacy item must not be priced again");
        assertEquals(MessageText.component(Messages.SHOP_UNDO_LEGACY,
                ShopInventory.displayName(IRON)).getString(), lastChat(admin));
        assertEquals(0, diskPrice(IRON));
    }

    @Test
    void aDelayedConfirmationCannotUndoANewerEdit() throws Exception {
        var admin = player(true);
        assertTrue(editor.openEditor(admin));
        edit(admin, last(admin), 1, Operation.UPDATE, DIAMOND, 30);
        writes.removeFirst().run();
        assertTrue(editor.previewUndo(admin));

        edit(admin, last(admin), 2, Operation.UPDATE, DIAMOND, 40);
        assertFalse(editor.confirmUndo(admin));
        assertEquals(MessageText.component(Messages.SHOP_UNDO_BUSY).getString(), lastChat(admin));
        writes.removeFirst().run();
        assertEquals(40, livePrice(DIAMOND));

        assertFalse(editor.confirmUndo(admin));
        assertEquals(MessageText.component(Messages.SHOP_UNDO_STALE).getString(), lastChat(admin));
        assertEquals(40, livePrice(DIAMOND));

        assertTrue(editor.previewUndo(admin));
        assertTrue(editor.confirmUndo(admin));
        writes.removeFirst().run();
        assertEquals(30, livePrice(DIAMOND));
        assertEquals(30, diskPrice(DIAMOND));
    }

    @Test
    void anExternalConfigEditRefusesTheUndoAndKeepsTheLivePrice() throws Exception {
        var admin = player(true);
        assertTrue(editor.openEditor(admin));
        edit(admin, last(admin), 1, Operation.UPDATE, DIAMOND, 30);
        writes.removeFirst().run();
        assertTrue(editor.previewUndo(admin));

        Files.writeString(config, Files.readString(config).replace(": 30", ": 45"));
        assertTrue(editor.confirmUndo(admin));
        writes.removeFirst().run();
        assertEquals(30, livePrice(DIAMOND), "a refused undo must not publish");
        assertEquals(45, diskPrice(DIAMOND));
        assertEquals(MessageText.component(Messages.SHOP_UNDO_FILE_CHANGED).getString(), lastChat(admin));
    }

    @Test
    void theUndoChecksPermissionAgainAtConfirmation() throws Exception {
        var admin = player(true);
        assertTrue(editor.openEditor(admin));
        edit(admin, last(admin), 1, Operation.UPDATE, DIAMOND, 30);
        writes.removeFirst().run();
        assertTrue(editor.previewUndo(admin));

        permissions.when(() -> PermissionNodes.check(admin, PermissionNodes.SHOP_CATALOG)).thenReturn(false);
        assertFalse(editor.confirmUndo(admin));
        assertEquals(Messages.noPermission().getString(), lastChat(admin));
        assertTrue(writes.isEmpty());
    }

    @Test
    void aConfirmationWithoutAPreviewNamesThePreviewCommand() {
        var admin = player(true);
        assertFalse(editor.confirmUndo(admin));
        assertEquals(MessageText.component(Messages.SHOP_UNDO_NO_PENDING).getString(), lastChat(admin));
    }

    private String lastChat(ServerPlayer player) { return chat.get(player).getLast(); }

    private ShopAdminPayload.Entry entry(ShopAdminPayload payload, String item) {
        return payload.entries().stream().filter(entry -> entry.itemId().equals(item)).findFirst().orElseThrow();
    }

    private ServerPlayer playerHolding(boolean allowed, Item item) {
        var player = player(allowed);
        when(player.getMainHandItem()).thenReturn(new ItemStack(item));
        return player;
    }

    private ServerPlayer player(boolean allowed) {
        var player = mock(ServerPlayer.class);
        when(player.getUUID()).thenReturn(UUID.randomUUID());
        when(player.getServer()).thenReturn(server);
        permissions.when(() -> PermissionNodes.check(player, PermissionNodes.SHOP_CATALOG)).thenReturn(allowed);
        net.when(() -> ServerPlayNetworking.canSend(player, ShopAdminPayload.TYPE)).thenReturn(true);
        packets.put(player, new ArrayList<>());
        chat.put(player, new ArrayList<>());
        doAnswer(call -> {
            chat.get(player).add(call.<Component>getArgument(0).getString());
            return null;
        }).when(player).sendSystemMessage(any(Component.class));
        return player;
    }

    private void edit(ServerPlayer player, ShopAdminPayload basis, long id, Operation action, String item, long price) {
        editor.handle(server, player, new ShopAdminRequest(basis.menuId(), basis.revision(), id, action, item, price));
    }

    private ShopAdminPayload last(ServerPlayer player) { return packets.get(player).getLast(); }

    private long livePrice(String item) { return shop.catalog().orElseThrow().price(item).orElse(0); }

    private long diskPrice(String item) throws Exception {
        return ShopCatalogFile.load(config).config().catalog().orElseThrow().price(item).orElse(0);
    }
}
