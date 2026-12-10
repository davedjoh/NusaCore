package com.dave.nusacore.server.currency;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyMutationResult;
import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.currency.CurrencyTransfer;
import com.dave.nusacore.core.currency.CurrencyTransferResult;
import com.dave.nusacore.core.identity.PlayerIdentity;
import com.dave.nusacore.core.identity.PlayerIdentityRepository;
import com.dave.nusacore.core.identity.PlayerIdentityService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.StorageResult;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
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

class PayCommandsTest {
    private static final UUID SENDER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID RECEIVER = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final String OPERATION = "0f0f0f0f-1111-2222-3333-444444444444";
    private static final String NUSAID = "NUSA-AAAA-BBBB";
    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            // Only the node this test manages: ScripCommandsTest owns the other currency nodes.
            if (!permission.equals(PermissionNodes.CURRENCY_PAY)) return TriState.DEFAULT;
            return GRANTED.get().contains(permission) ? TriState.TRUE : TriState.FALSE;
        });
    }

    private final FakeRepository repository = new FakeRepository();
    private final CurrencyService service = new CurrencyService(repository, Runnable::run);
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final PayCommands commands = new PayCommands(() -> service, () -> identityService(),
            () -> null, source -> SENDER,
            source -> name -> "Alex".equals(name) ? Optional.of(RECEIVER) : Optional.empty(),
            source -> id -> RECEIVER.equals(id) ? Optional.of(RECEIVER) : Optional.empty());

    @AfterEach
    void clearPermissions() {
        GRANTED.set(Set.of());
    }

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void registersPromptAndConfirmShapesAndDoesNotReplaceAnExistingCommand() {
        commands.register(dispatcher);
        CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("pay");
        assertNotNull(root);
        assertNull(root.getCommand(), "/pay alone must not run");
        CommandNode<CommandSourceStack> player = root.getChild("player");
        assertNotNull(player);
        assertNull(player.getCommand(), "a name alone must not run");
        CommandNode<CommandSourceStack> amount = player.getChild("amount");
        assertNotNull(amount);
        assertNotNull(amount.getCommand(), "name and amount show the confirmation");
        CommandNode<CommandSourceStack> confirm = amount.getChild("confirm");
        assertNotNull(confirm);
        assertNull(confirm.getCommand(), "confirm needs the operation id the prompt printed");
        CommandNode<CommandSourceStack> operation = confirm.getChild("operation");
        assertNotNull(operation);
        assertNull(operation.getCommand(), "the operation id alone must not run");
        assertNotNull(operation.getChild("receiver"));
        assertNotNull(operation.getChild("receiver").getCommand(), "confirm plus both ids is the writing form");

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal("pay").executes(context -> 7));
        commands.register(occupied);
        assertSame(existing, occupied.getRoot().getChild("pay"));
    }

    @Test
    void payIsDefaultDenied() throws Exception {
        commands.register(dispatcher);
        load();
        RecordingSource source = new RecordingSource();
        assertEquals(0, execute("pay Alex 5 confirm " + OPERATION + " " + RECEIVER, source));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), source.texts());
        assertTrue(repository.transfers.isEmpty());
    }

    @Test
    void thePromptShowsWhoIsPaidAndDoesNotWrite() throws Exception {
        commands.register(dispatcher);
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = 100;
        load();

        RecordingSource source = new RecordingSource();
        assertEquals(1, execute("pay Alex 40", source));
        assertTrue(repository.transfers.isEmpty(), "the prompt must not move Scrip");
        String prompt = source.texts().get(0);
        assertTrue(prompt.contains(MessageText.resolve(Messages.CURRENCY_PAY_PROMPT, 40L, "Alex")), prompt);
        assertTrue(prompt.contains(NUSAID), prompt);
        assertTrue(prompt.contains(MessageText.resolve(Messages.CURRENCY_PAY_SEND)), prompt);
        String click = clickCommand(source.messages.get(0));
        assertNotNull(click, "the confirmation must carry a run_command click");
        String prefix = "/pay Alex 40 confirm ";
        assertTrue(click.startsWith(prefix), click);
        String[] ids = click.substring(prefix.length()).split(" ");
        assertEquals(2, ids.length, click);
        UUID.fromString(ids[0]);
        assertEquals(RECEIVER, UUID.fromString(ids[1]), "the click must pin the receiver's UUID, not just the name");
    }

    @Test
    void confirmWritesOneTransferAndReportsTheNewBalance() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = 100;
        repository.answer(new CurrencyTransferResult(CurrencyTransferResult.Status.APPLIED, UUID.randomUUID(),
                SENDER, RECEIVER, 40, 100, 60, 0, 40, 11L, 12L));

        RecordingSource source = new RecordingSource();
        assertEquals(1, execute("pay Alex 40 confirm " + OPERATION + " " + RECEIVER, source));
        assertEquals(1, repository.transfers.size());
        CurrencyTransfer transfer = repository.transfers.get(0);
        assertEquals(UUID.fromString(OPERATION), transfer.operationId());
        assertEquals(SENDER, transfer.fromPlayerId());
        assertEquals(RECEIVER, transfer.toPlayerId());
        assertEquals(40, transfer.amount());
        assertEquals(List.of(text(Messages.CURRENCY_PAY_SENT, 40L, "Alex", 60L)), source.texts());
    }

    @Test
    void aReplayedClickReportsSuccessWithoutASecondWrite() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = 60;
        repository.answer(new CurrencyTransferResult(CurrencyTransferResult.Status.REPLAYED, UUID.randomUUID(),
                SENDER, RECEIVER, 40, 100, 60, 0, 40, 0L, 0L));

        RecordingSource source = new RecordingSource();
        assertEquals(1, execute("pay Alex 40 confirm " + OPERATION + " " + RECEIVER, source));
        assertEquals(List.of(text(Messages.CURRENCY_PAY_SENT, 40L, "Alex", 60L)), source.texts());
    }

    @Test
    void thePromptRefusesMoreThanTheWalletHolds() throws Exception {
        commands.register(dispatcher);
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = 10;
        load();

        RecordingSource source = new RecordingSource();
        assertEquals(0, execute("pay Alex 40", source));
        assertEquals(List.of(text(Messages.CURRENCY_PAY_NOT_ENOUGH, 40L, 10L)), source.texts());
        assertTrue(repository.transfers.isEmpty());
    }

    @Test
    void confirmRefusesWhenTheWalletMovedBetweenPromptAndClick() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = 100;
        repository.answer(new CurrencyTransferResult(CurrencyTransferResult.Status.INSUFFICIENT_FUNDS,
                UUID.randomUUID(), SENDER, RECEIVER, 40, 10, 10, 0, 0, 0L, 0L));

        RecordingSource source = new RecordingSource();
        assertEquals(1, execute("pay Alex 40 confirm " + OPERATION + " " + RECEIVER, source));
        assertEquals(List.of(text(Messages.CURRENCY_PAY_NOT_ENOUGH, 40L, 10L)), source.texts());
    }

    @Test
    void payingYourselfAndPayingAnOfflinePlayerAreBothRefused() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = 100;

        PayCommands self = new PayCommands(() -> service, () -> null, () -> null, source -> SENDER,
                source -> name -> "Me".equals(name) ? Optional.of(SENDER) : Optional.empty(),
                source -> id -> SENDER.equals(id) ? Optional.of(SENDER) : Optional.empty());
        CommandDispatcher<CommandSourceStack> selfDispatcher = new CommandDispatcher<>();
        self.register(selfDispatcher);
        RecordingSource mine = new RecordingSource();
        assertEquals(0, selfDispatcher.execute("pay Me 5", new CommandSourceStack(mine, Vec3.ZERO, Vec2.ZERO,
                null, 0, "test", Component.literal("test"), null, null)));
        assertEquals(List.of(text(Messages.CURRENCY_PAY_SELF)), mine.texts());

        RecordingSource offline = new RecordingSource();
        assertEquals(0, execute("pay Nobody 5", offline));
        assertEquals(List.of(text(Messages.CURRENCY_TARGET_OFFLINE)), offline.texts());
        assertTrue(repository.transfers.isEmpty());
    }

    @Test
    void aMalformedConfirmationIdIsRefusedBeforeWriting() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_PAY);
        RecordingSource source = new RecordingSource();
        assertEquals(0, execute("pay Alex 40 confirm not-a-uuid " + RECEIVER, source));
        assertEquals(List.of(text(Messages.CURRENCY_PAY_INVALID_CONFIRM)), source.texts());
        assertTrue(repository.transfers.isEmpty());
    }

    @Test
    void thePlayerArgumentSuggestsOnlinePlayers() throws Exception {
        commands.register(dispatcher);
        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList playerList = mock(PlayerList.class);
        ServerPlayer online = mock(ServerPlayer.class);
        when(online.getGameProfile()).thenReturn(new GameProfile(RECEIVER, "Alex"));
        when(playerList.getPlayers()).thenReturn(List.of(online));
        when(server.getPlayerList()).thenReturn(playerList);

        CommandSourceStack stack = new CommandSourceStack(new RecordingSource(), Vec3.ZERO, Vec2.ZERO, null, 0,
                "test", Component.literal("test"), server, null);
        var parsed = dispatcher.parse("pay ", stack);
        List<String> suggested = dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(Suggestion::getText).toList();
        assertEquals(List.of("Alex"), suggested);
    }

    @Test
    void confirmFollowsTheIdLookupEvenWhenTheNameStillResolves() throws Exception {
        // The prompt resolved "Alex" to RECEIVER, but nobody is online under that UUID now. The confirm must trust the
        // id, not fall back to the name.
        PayCommands pinned = new PayCommands(() -> service, () -> null, () -> null, source -> SENDER,
                source -> name -> "Alex".equals(name) ? Optional.of(RECEIVER) : Optional.empty(),
                source -> id -> Optional.empty());
        CommandDispatcher<CommandSourceStack> own = new CommandDispatcher<>();
        pinned.register(own);
        load();
        grant(PermissionNodes.CURRENCY_PAY);

        RecordingSource source = new RecordingSource();
        assertEquals(0, own.execute("pay Alex 40 confirm " + OPERATION + " " + RECEIVER,
                new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0, "test",
                        Component.literal("test"), null, null)));
        assertEquals(List.of(text(Messages.CURRENCY_TARGET_OFFLINE)), source.texts());
        assertTrue(repository.transfers.isEmpty());
    }

    @Test
    void anUnusualAmountReachesTheServiceUnclamped() throws Exception {
        commands.register(dispatcher);
        load();
        grant(PermissionNodes.CURRENCY_PAY);
        repository.balance = Long.MAX_VALUE;
        repository.answer(new CurrencyTransferResult(CurrencyTransferResult.Status.OVERFLOW, UUID.randomUUID(),
                SENDER, RECEIVER, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, 1, 1, 0L, 0L));

        RecordingSource source = new RecordingSource();
        assertEquals(1, execute("pay Alex 9223372036854775807 confirm " + OPERATION + " " + RECEIVER, source));
        assertEquals(Long.MAX_VALUE, repository.transfers.get(0).amount());
        assertEquals(List.of(text(Messages.CURRENCY_PAY_OVERFLOW)), source.texts());
    }

    private void load() {
        assertTrue(service.load().join().ok());
    }

    private int execute(String command, RecordingSource source) throws Exception {
        return dispatcher.execute(command, new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0,
                "test", Component.literal("test"), null, null));
    }

    private static void grant(String... nodes) { GRANTED.set(Set.of(nodes)); }
    private static String text(String key, Object... args) { return MessageText.resolve(key, args); }

    private static String clickCommand(Component component) {
        ClickEvent click = component.getStyle().getClickEvent();
        if (click != null && click.getAction() == ClickEvent.Action.RUN_COMMAND) return click.getValue();
        for (Component sibling : component.getSiblings()) {
            String found = clickCommand(sibling);
            if (found != null) return found;
        }
        return null;
    }

    private static PlayerIdentityService identityService() {
        PlayerIdentity identity = new PlayerIdentity(NUSAID, "Alex", Instant.EPOCH, Instant.EPOCH, null,
                List.of("Alex"), List.of(new PlayerIdentity.Link(RECEIVER, Instant.EPOCH, Instant.EPOCH)));
        return new PlayerIdentityService(new PlayerIdentityRepository() {
            @Override public CompletableFuture<Optional<PlayerIdentity>> find(UUID playerUuid) {
                return CompletableFuture.completedFuture(
                        playerUuid.equals(RECEIVER) ? Optional.of(identity) : Optional.empty());
            }
            @Override public CompletableFuture<Optional<PlayerIdentity>> findById(String nusaid) {
                return CompletableFuture.completedFuture(Optional.empty());
            }
            @Override public CompletableFuture<Optional<PlayerIdentity>> touch(UUID playerUuid, String name,
                    Instant at, String candidate) {
                return CompletableFuture.completedFuture(Optional.empty());
            }
            @Override public CompletableFuture<Optional<PlayerIdentity>> relink(UUID playerUuid, String target,
                    Instant at) {
                return CompletableFuture.completedFuture(Optional.empty());
            }
            @Override public CompletableFuture<Boolean> revoke(String nusaid, Instant at) {
                return CompletableFuture.completedFuture(false);
            }
            @Override public CompletableFuture<List<PlayerIdentity>> recent(int limit) {
                return CompletableFuture.completedFuture(List.of(identity));
            }
        });
    }

    private static final class RecordingSource implements CommandSource {
        final List<Component> messages = new ArrayList<>();
        @Override public void sendSystemMessage(Component message) { messages.add(message); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
        List<String> texts() { return messages.stream().map(Component::getString).toList(); }
    }

    private static final class FakeRepository implements CurrencyRepository {
        final List<CurrencyTransfer> transfers = new ArrayList<>();
        long balance;
        CompletableFuture<StorageResult<CurrencyTransferResult>> answer = new CompletableFuture<>();

        void answer(CurrencyTransferResult result) {
            answer = CompletableFuture.completedFuture(StorageResult.success(result));
        }

        @Override public CompletableFuture<StorageResult<CurrencySnapshot>> loadAll() {
            return CompletableFuture.completedFuture(StorageResult.success(
                    new CurrencySnapshot(balance == 0 ? Map.of() : Map.of(SENDER, balance), List.of())));
        }
        @Override public CompletableFuture<StorageResult<CurrencyMutationResult>> apply(CurrencyMutation mutation) {
            return CompletableFuture.completedFuture(StorageResult.failure(
                    com.dave.nusacore.core.storage.StorageFailure.FAILURE, "not part of this test"));
        }
        @Override public CompletableFuture<StorageResult<CurrencyTransferResult>> transfer(CurrencyTransfer transfer) {
            transfers.add(transfer);
            return answer;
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
