package com.dave.nusacore.server.currency;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyMutationResult;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.currency.CurrencyTransfer;
import com.dave.nusacore.core.currency.CurrencyTransferResult;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScripCommandsTest {
    private static final UUID EXECUTOR = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID TARGET = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            // Only the nodes this test manages: another class owns the rest of the currency tree, and answering
            // FALSE for those would deny a grant that class just made.
            if (!permission.equals(PermissionNodes.CURRENCY_BALANCE)
                    && !permission.equals(PermissionNodes.CURRENCY_ADMIN_GRANT)) return TriState.DEFAULT;
            return GRANTED.get().contains(permission) ? TriState.TRUE : TriState.FALSE;
        });
    }

    private final FakeRepository repository = new FakeRepository();
    private final CurrencyService service = new CurrencyService(repository, Runnable::run);
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final ScripCommands commands = new ScripCommands(() -> service,
            source -> EXECUTOR,
            source -> name -> "Alex".equals(name) ? Optional.of(TARGET) : Optional.empty());

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @AfterEach
    void clearPermissions() {
        GRANTED.set(Set.of());
    }

    @Test
    void theGrantPlayerArgumentSuggestsOnlinePlayers() throws Exception {
        commands.register(dispatcher);
        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList players = mock(PlayerList.class);
        ServerPlayer online = mock(ServerPlayer.class);
        when(online.getGameProfile()).thenReturn(new GameProfile(TARGET, "Alex"));
        when(players.getPlayers()).thenReturn(List.of(online));
        when(server.getPlayerList()).thenReturn(players);

        assertEquals(List.of("Alex"), suggestions("scrip grant ", server));
    }

    @Test
    void registersOnlyBalanceAndGrantShapesAndDoesNotReplaceExistingCommand() {
        commands.register(dispatcher);
        var root = dispatcher.getRoot().getChild("scrip");
        assertNotNull(root);
        assertNotNull(root.getCommand(), "/scrip reads the caller balance");
        assertNotNull(root.getChild("grant"));
        assertNull(root.getChild("pay"), "transfer is not in phase one");

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal("scrip").executes(context -> 7));
        commands.register(occupied);
        assertSame(existing, occupied.getRoot().getChild("scrip"));
    }

    @Test
    void balanceAndGrantAreDefaultDenied() throws Exception {
        commands.register(dispatcher);
        load();
        RecordingSource balance = new RecordingSource();
        assertEquals(0, execute("scrip", balance));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), balance.messages);
        RecordingSource grant = new RecordingSource();
        assertEquals(0, execute("scrip grant Alex 5", grant));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), grant.messages);
        assertTrue(repository.mutations.isEmpty());
    }

    @Test
    void balanceRequiresReadyStorageAndReportsZeroOnlyAfterLoad() throws Exception {
        commands.register(dispatcher);
        grant(PermissionNodes.CURRENCY_BALANCE);
        RecordingSource loading = new RecordingSource();
        assertEquals(0, execute("scrip", loading));
        assertEquals(List.of(text(Messages.CURRENCY_STORAGE_LOADING)), loading.messages);

        load();
        RecordingSource ready = new RecordingSource();
        assertEquals(1, execute("scrip", ready));
        assertEquals(List.of(text(Messages.CURRENCY_BALANCE, 0)), ready.messages);
    }

    @Test
    void grantIsOnlineOnlyPositiveAndUsesServiceForOverflow() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_ADMIN_GRANT);

        RecordingSource offline = new RecordingSource();
        assertEquals(0, execute("scrip grant Nobody 5", offline));
        assertEquals(List.of(text(Messages.CURRENCY_TARGET_OFFLINE)), offline.messages);
        assertTrue(repository.mutations.isEmpty());

        RecordingSource invalid = new RecordingSource();
        assertThrows(com.mojang.brigadier.exceptions.CommandSyntaxException.class,
                () -> execute("scrip grant Alex 0", invalid));
        assertTrue(repository.mutations.isEmpty());

        RecordingSource granted = new RecordingSource();
        assertEquals(1, execute("scrip grant Alex 5", granted));
        assertEquals(List.of(text(Messages.CURRENCY_GRANTED, 5, "Alex", 5)), granted.messages);
        CurrencyMutation mutation = repository.mutations.get(0);
        assertEquals(TARGET, mutation.playerId());
        assertEquals(5, mutation.delta());
        assertEquals(CurrencyReason.ADMIN_GRANT, mutation.reason());
    }

    private void load() {
        assertTrue(service.load().join().ok());
    }

    private int execute(String command, RecordingSource source) throws Exception {
        return dispatcher.execute(command, stack(source, null));
    }

    private List<String> suggestions(String command, MinecraftServer server) {
        var parsed = dispatcher.parse(command, stack(new RecordingSource(), server));
        return dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(com.mojang.brigadier.suggestion.Suggestion::getText)
                .toList();
    }

    private static CommandSourceStack stack(CommandSource source, MinecraftServer server) {
        return new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0,
                "test", Component.literal("test"), server, null);
    }

    private static void grant(String... nodes) { GRANTED.set(Set.of(nodes)); }
    private static String text(String key, Object... args) { return MessageText.resolve(key, args); }

    private static final class RecordingSource implements CommandSource {
        final List<String> messages = new ArrayList<>();
        @Override public void sendSystemMessage(Component message) { messages.add(message.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }

    private static final class FakeRepository implements CurrencyRepository {
        final List<CurrencyMutation> mutations = new ArrayList<>();
        long balance;
        long ledgerId;
        @Override public CompletableFuture<StorageResult<CurrencySnapshot>> loadAll() {
            return CompletableFuture.completedFuture(StorageResult.success(
                    new CurrencySnapshot(balance == 0 ? Map.of() : Map.of(TARGET, balance), List.of())));
        }
        @Override public CompletableFuture<StorageResult<CurrencyMutationResult>> apply(CurrencyMutation mutation) {
            mutations.add(mutation);
            long before = balance;
            try {
                balance = Math.addExact(balance, mutation.delta());
            } catch (ArithmeticException overflow) {
                return CompletableFuture.completedFuture(StorageResult.success(new CurrencyMutationResult(
                        CurrencyMutationResult.Status.OVERFLOW, mutation.operationId(), mutation.playerId(),
                        mutation.delta(), before, before, 0L)));
            }
            ledgerId++;
            return CompletableFuture.completedFuture(StorageResult.success(new CurrencyMutationResult(
                    CurrencyMutationResult.Status.APPLIED, mutation.operationId(), mutation.playerId(),
                    mutation.delta(), before, balance, ledgerId)));
        }
        @Override public CompletableFuture<StorageResult<CurrencyTransferResult>> transfer(CurrencyTransfer transfer) {
            return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.FAILURE,
                    "this fake does not implement transfers"));
        }
        @Override public CompletableFuture<StorageResult<java.util.List<CurrencyRepository.ReasonTotal>>> reasonTotals(
                java.time.Instant since) {
            return CompletableFuture.completedFuture(StorageResult.success(java.util.List.of()));
        }
        @Override public CompletableFuture<StorageResult<Integer>> recordPlayerDay(CurrencyRepository.PlayerDay row) {
            return CompletableFuture.completedFuture(StorageResult.success(1));
        }
        @Override public CompletableFuture<StorageResult<java.util.List<CurrencyRepository.PlayerDay>>> playerDaysSince(
                String day) {
            return CompletableFuture.completedFuture(StorageResult.success(java.util.List.of()));
        }
        @Override public void close() { }
    }
}
