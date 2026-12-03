package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimService;
import com.dave.nusacore.core.claim.ClaimStore;
import com.dave.nusacore.core.claim.TrustedPermission;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.ClaimRepository;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.util.TriState;
import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;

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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The claim commands driven through a real Brigadier dispatcher, the real permission gate, and the real
 * {@link ClaimService} over a {@link ClaimStore} and {@link ClaimCache}.
 *
 * <p>Only the storage backend and the player/chunk lookup are replaced. Everything between the command and the cache
 * is production code, so a command that reports success has genuinely committed and activated the claim.
 */
class ClaimCommandsTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OTHER = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private static final UUID FRIEND = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");
    private static final ClaimKey KEY = ClaimKey.fromChunk("minecraft:overworld", 4, -9);

    /** Answers only NusaCore claim nodes, so this test cannot mask the no-provider fallback of other packages. */
    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            if (!permission.startsWith("nusacore.claim.") && !permission.startsWith("nusacore.admin.")) {
                return TriState.DEFAULT;
            }
            return GRANTED.get().contains(permission) ? TriState.TRUE : TriState.FALSE;
        });
    }

    private final FakeRepository repository = new FakeRepository();
    private final ClaimCache cache = new ClaimCache();
    private final ClaimStore store = new ClaimStore(repository, cache, Runnable::run);
    private ClaimService service = new ClaimService(
            store, Clock.fixed(CREATED, ZoneOffset.UTC));
    /** The chunk the fake command source stands in, so a test can move to another chunk or dimension. */
    private ClaimKey actorKey = KEY;
    private final ClaimCommands commands = new ClaimCommands(() -> service,
            source -> new ClaimActor(OWNER, actorKey));
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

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
    void playerArgumentsSuggestOnlinePlayers() throws Exception {
        commands.register(dispatcher);
        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList players = mock(PlayerList.class);
        ServerPlayer friend = mock(ServerPlayer.class);
        when(friend.getGameProfile()).thenReturn(new GameProfile(FRIEND, "Budi"));
        when(players.getPlayers()).thenReturn(List.of(friend));
        when(server.getPlayerList()).thenReturn(players);

        assertEquals(List.of("Budi"), suggestions("trust ", server), "trust suggests online players");
        assertEquals(List.of("Budi"), suggestions("untrust ", server), "untrust suggests online players");
    }

    @Test
    void everyClaimCommandRegistersAndNoneTakesOverAnExistingName() {
        commands.register(dispatcher);

        for (String name : List.of(ClaimCommands.CLAIM, ClaimCommands.UNCLAIM, ClaimCommands.TRUST,
                ClaimCommands.UNTRUST)) {
            assertNotNull(dispatcher.getRoot().getChild(name), "/" + name + " is registered");
        }

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal(ClaimCommands.CLAIM).executes(context -> 7));
        new ClaimCommands(() -> service).register(occupied);

        assertSame(existing, occupied.getRoot().getChild(ClaimCommands.CLAIM),
                "an existing /claim must win instead of being replaced");
        assertNotNull(occupied.getRoot().getChild(ClaimCommands.UNCLAIM),
                "the other commands are still registered");
    }

    @Test
    void claimIsDeniedByDefaultAndCreatesNothing() throws Exception {
        commands.register(dispatcher);
        loadEmpty();
        RecordingSource source = new RecordingSource();

        int result = execute("claim", source);

        assertEquals(0, result);
        assertEquals(List.of(text(Messages.NO_PERMISSION)), source.messages);
        assertTrue(cache.get(KEY).isEmpty(), "a denied command must not create a claim");
        assertTrue(repository.stored.isEmpty());
    }

    @Test
    void aPermittedClaimCommitsActivatesAndReportsOnce() throws Exception {
        commands.register(dispatcher);
        loadEmpty();
        grant(PermissionNodes.CLAIM_CREATE);
        RecordingSource source = new RecordingSource();

        int result = execute("claim", source);

        assertEquals(1, result);
        assertEquals(List.of(text(Messages.CLAIM_CREATED_FREE, 256L)), source.messages,
                "one success line and no failure line");
        assertEquals(ClaimOwner.player(OWNER), cache.get(KEY).orElseThrow().owner());
        assertNotNull(repository.stored.get(KEY), "the claim is durable, not cache-only");
    }

    @Test
    void aSecondClaimIsAllowedWhileTheFreeAllowanceLasts() throws Exception {
        commands.register(dispatcher);
        loadEmpty();
        grant(PermissionNodes.CLAIM_CREATE);
        execute("claim", new RecordingSource());

        // Another chunk, and then another dimension: the allowance is an area budget, so both are free.
        actorKey = ClaimKey.fromChunk("minecraft:overworld", 40, -9);
        RecordingSource sameDimension = new RecordingSource();
        assertEquals(1, execute("claim", sameDimension),
                "the request is dispatched; the outcome arrives as a message");
        assertEquals(List.of(text(Messages.CLAIM_CREATED_FREE, 256L)), sameDimension.messages);

        actorKey = ClaimKey.fromChunk("minecraft:the_nether", 40, -9);
        RecordingSource otherDimension = new RecordingSource();
        assertEquals(1, execute("claim", otherDimension));
        assertEquals(List.of(text(Messages.CLAIM_CREATED_FREE, 256L)), otherDimension.messages,
                "one allowance is shared, not one per dimension");

        assertEquals(3, cache.size(), "three separate claims, all inside one free allowance");
    }

    @Test
    void unclaimRemovesTheOwnersClaimAndRefusesANonOwner() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED));
        grant(PermissionNodes.CLAIM_UNCLAIM);

        RecordingSource owner = new RecordingSource();
        assertEquals(1, execute("unclaim", owner));
        assertEquals(List.of(text(Messages.CLAIM_REMOVED)), owner.messages);
        assertTrue(cache.get(KEY).isEmpty());

        // A non-owner reaches the same production path and is refused by the service, not the command.
        seed(Claim.created(KEY, ClaimOwner.player(OTHER), CREATED));
        RecordingSource visitor = new RecordingSource();
        assertEquals(1, execute("unclaim", visitor), "the request is dispatched; the outcome arrives as a message");
        assertEquals(List.of(text(Messages.CLAIM_NOT_OWNER)), visitor.messages);
        assertNotNull(cache.get(KEY).orElseThrow());
    }

    @Test
    void aBareTrustGrantsAllThreeAccessScopes() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED));
        grant(PermissionNodes.CLAIM_TRUST);

        RecordingSource source = new RecordingSource();
        int result = execute("trust " + FRIEND, source);

        assertEquals(1, result);
        assertEquals(List.of(text(Messages.CLAIM_TRUST_ADDED)), source.messages);
        assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS, TrustedPermission.USE),
                cache.get(KEY).orElseThrow().trustedPermissions(FRIEND));
    }

    @Test
    void aScopedTrustAddsOnlyThatScope() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED));
        grant(PermissionNodes.CLAIM_TRUST);

        assertEquals(1, execute("trust " + FRIEND + " build", new RecordingSource()));

        assertEquals(Set.of(TrustedPermission.BUILD), cache.get(KEY).orElseThrow().trustedPermissions(FRIEND));
    }

    @Test
    void anUnknownScopeIsReportedAndChangesNothing() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED));
        grant(PermissionNodes.CLAIM_TRUST);
        RecordingSource source = new RecordingSource();

        int result = execute("trust " + FRIEND + " manage", source);

        assertEquals(0, result);
        assertEquals(List.of(text(Messages.CLAIM_TRUST_SCOPE)), source.messages);
        assertTrue(cache.get(KEY).orElseThrow().trusted().isEmpty(),
                "there is no management scope to grant a trusted player");
    }

    @Test
    void untrustWithAScopeKeepsTheOtherScopesAndBareUntrustRemovesThePlayer() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED)
                .withTrust(FRIEND, Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS)));
        grant(PermissionNodes.CLAIM_TRUST);

        assertEquals(1, execute("untrust " + FRIEND + " build", new RecordingSource()));
        assertEquals(Set.of(TrustedPermission.CONTAINERS),
                cache.get(KEY).orElseThrow().trustedPermissions(FRIEND));

        assertEquals(1, execute("untrust " + FRIEND, new RecordingSource()));
        assertTrue(cache.get(KEY).orElseThrow().trusted().isEmpty());
    }

    @Test
    void anUnknownPlayerIsReportedWithoutTouchingTheClaim() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED));
        grant(PermissionNodes.CLAIM_TRUST);
        RecordingSource source = new RecordingSource();

        int result = execute("trust Notch", source);

        assertEquals(1, result, "the request is dispatched; the outcome arrives as a message");
        assertEquals(List.of(text(Messages.CLAIM_PLAYER_NOT_FOUND, "Notch")), source.messages,
                "a name cannot be resolved without a running server's profile cache");
        assertTrue(cache.get(KEY).orElseThrow().trusted().isEmpty());
    }

    @Test
    void adminClaimNeedsTheAdminNodeAndNotTheBypassNode() throws Exception {
        commands.register(dispatcher);
        loadEmpty();

        RecordingSource bypassOnly = new RecordingSource();
        grant(PermissionNodes.CLAIM_BYPASS);
        assertEquals(0, execute("claim admin", bypassOnly));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), bypassOnly.messages,
                "protection bypass never grants claim management");
        assertTrue(cache.get(KEY).isEmpty());

        grant(PermissionNodes.CLAIM_ADMIN);
        RecordingSource admin = new RecordingSource();
        assertEquals(1, execute("claim admin", admin));
        assertEquals(List.of(text(Messages.CLAIM_ADMIN_CREATED)), admin.messages);
        assertEquals(ClaimOwner.ADMIN, cache.get(KEY).orElseThrow().owner());
    }

    @Test
    void adminRemoveDeletesAnyClaimAtTheChunk() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OTHER), CREATED));
        grant(PermissionNodes.CLAIM_ADMIN);

        RecordingSource source = new RecordingSource();
        assertEquals(1, execute("claim admin remove", source));

        assertEquals(List.of(text(Messages.CLAIM_ADMIN_REMOVED)), source.messages);
        assertTrue(cache.get(KEY).isEmpty());
        assertTrue(repository.stored.isEmpty());
    }

    @Test
    void aNonPlayerSourceIsRefusedBeforeAnyLookup() throws Exception {
        ClaimCommands production = new ClaimCommands(() -> service);
        production.register(dispatcher);
        loadEmpty();
        grant(PermissionNodes.CLAIM_CREATE);
        RecordingSource console = new RecordingSource();

        int result = execute("claim", console);

        assertEquals(0, result);
        assertEquals(List.of(text(Messages.PLAYERS_ONLY)), console.messages);
        assertTrue(cache.get(KEY).isEmpty());
    }

    @Test
    void aCommandExecutedBeforeStorageIsReadySaysSoInsteadOfClaiming() throws Exception {
        commands.register(dispatcher);
        grant(PermissionNodes.CLAIM_CREATE);
        RecordingSource source = new RecordingSource();

        int result = execute("claim", source);

        assertEquals(1, result, "the request is dispatched; the outcome arrives as a message");
        assertEquals(List.of(text(Messages.CLAIM_STORAGE_NOT_READY)), source.messages);
        assertTrue(cache.get(KEY).isEmpty());
    }

    @Test
    void infoReportsReadinessSeparatelyFromWildernessAndListsTrust() throws Exception {
        commands.register(dispatcher);
        grant(PermissionNodes.CLAIM_CREATE);

        RecordingSource loading = new RecordingSource();
        assertEquals(1, execute("claim info", loading));
        assertEquals(List.of(text(Messages.CLAIM_READY_LOADING)), loading.messages,
                "before the load, a chunk is unknown rather than unclaimed");

        loadEmpty();
        RecordingSource wild = new RecordingSource();
        assertEquals(1, execute("claim info", wild));
        assertEquals(List.of(text(Messages.CLAIM_OWNED_NONE)), wild.messages);

        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED)
                .withTrust(FRIEND, Set.of(TrustedPermission.BUILD)));
        RecordingSource owned = new RecordingSource();
        assertEquals(1, execute("claim info", owned));
        assertEquals(List.of(
                        text(Messages.CLAIM_OWNED, OWNER.toString()),
                        text(Messages.CLAIM_OWNED_TRUSTED, FRIEND.toString())),
                owned.messages);

        seed(Claim.created(KEY, ClaimOwner.ADMIN, CREATED));
        RecordingSource admin = new RecordingSource();
        assertEquals(1, execute("claim info", admin));
        assertEquals(List.of(text(Messages.CLAIM_OWNED_ADMIN)), admin.messages);
    }

    @Test
    void infoNamesASuspensionAndUnclaimRefusesArrears() throws Exception {
        commands.register(dispatcher);
        seed(Claim.created(KEY, ClaimOwner.player(OWNER), CREATED));
        grant(PermissionNodes.CLAIM_CREATE, PermissionNodes.CLAIM_UNCLAIM);
        service = new ClaimService(store, Clock.fixed(CREATED, ZoneOffset.UTC), key -> true,
                key -> OptionalLong.of(750));

        RecordingSource info = new RecordingSource();
        assertEquals(1, execute("claim info", info));
        assertEquals(List.of(
                        text(Messages.CLAIM_OWNED, OWNER.toString()),
                        text(Messages.CLAIM_SUSPENDED)),
                info.messages, "the suspension is a second line, not a replacement for the ownership line");

        RecordingSource release = new RecordingSource();
        assertEquals(1, execute("unclaim", release));
        assertEquals(List.of(text(Messages.CLAIM_UNCLAIM_ARREARS, 750L)), release.messages);
        assertNotNull(cache.get(KEY).orElseThrow(), "the claim must survive a refused release");
    }

    @Test
    void borderTogglesPerPlayerAndIsGatedByTheClaimCreateNode() throws Exception {
        commands.register(dispatcher);
        RecordingSource denied = new RecordingSource();
        assertEquals(0, execute("claim border", denied));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), denied.messages);
        assertFalse(ClaimBorderRuntime.enabled(OWNER), "a denied command must not switch anything on");

        grant(PermissionNodes.CLAIM_CREATE);
        try {
            RecordingSource on = new RecordingSource();
            assertEquals(1, execute("claim border", on));
            assertEquals(List.of(text(Messages.CLAIM_BORDER_ON)), on.messages);
            assertTrue(ClaimBorderRuntime.enabled(OWNER));
            assertFalse(ClaimBorderRuntime.enabled(OTHER), "the toggle is per player");

            RecordingSource off = new RecordingSource();
            assertEquals(1, execute("claim border", off));
            assertEquals(List.of(text(Messages.CLAIM_BORDER_OFF)), off.messages);
            assertFalse(ClaimBorderRuntime.enabled(OWNER));
        } finally {
            if (ClaimBorderRuntime.enabled(OWNER)) {
                ClaimBorderRuntime.toggle(OWNER);
            }
        }
    }

    @Test
    void infoIsGatedByTheClaimCreateNode() throws Exception {
        commands.register(dispatcher);
        loadEmpty();
        RecordingSource source = new RecordingSource();

        assertEquals(0, execute("claim info", source));
        assertEquals(List.of(text(Messages.NO_PERMISSION)), source.messages);
    }

    private int execute(String command, RecordingSource source) throws Exception {
        return dispatcher.execute(command, stack(source));
    }

    private List<String> suggestions(String command, MinecraftServer server) throws Exception {
        var parsed = dispatcher.parse(command, stack(new RecordingSource(), server));
        return dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(com.mojang.brigadier.suggestion.Suggestion::getText)
                .toList();
    }

    private void loadEmpty() {
        assertTrue(store.load().join().ok());
        assertTrue(store.ready());
    }

    private void seed(Claim claim) {
        repository.stored.put(claim.key(), claim);
        loadEmpty();
    }

    private static void grant(String... nodes) {
        GRANTED.set(Set.of(nodes));
    }

    private static String text(String key, Object... arguments) {
        return MessageText.component(key, arguments).getString();
    }

    private static CommandSourceStack stack(CommandSource source) {
        return stack(source, null);
    }

    private static CommandSourceStack stack(CommandSource source, MinecraftServer server) {
        return new CommandSourceStack(
                source,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                0,
                "test",
                Component.literal("test"),
                server,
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

    /** An in-memory repository: the storage boundary is the only production part replaced here. */
    private static final class FakeRepository implements ClaimRepository {
        private final Map<ClaimKey, Claim> stored = new ConcurrentHashMap<>();

        @Override
        public java.util.concurrent.CompletableFuture<StorageResult<Claim>> find(ClaimKey key) {
            Claim claim = stored.get(key);
            return java.util.concurrent.CompletableFuture.completedFuture(claim == null
                    ? StorageResult.failure(StorageFailure.NOT_FOUND, "missing")
                    : StorageResult.success(claim));
        }

        @Override
        public java.util.concurrent.CompletableFuture<StorageResult<ClaimSnapshot>> loadAll() {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    StorageResult.success(new ClaimSnapshot(List.copyOf(new LinkedHashMap<>(stored).values()),
                            List.of())));
        }

        @Override
        public java.util.concurrent.CompletableFuture<StorageResult<Void>> create(Claim claim) {
            Claim previous = stored.putIfAbsent(claim.key(), claim);
            return java.util.concurrent.CompletableFuture.completedFuture(previous == null
                    ? StorageResult.done()
                    : StorageResult.failure(StorageFailure.DUPLICATE_KEY, "taken"));
        }

        @Override
        public java.util.concurrent.CompletableFuture<StorageResult<Void>> update(Claim claim) {
            if (!stored.containsKey(claim.key())) {
                return java.util.concurrent.CompletableFuture.completedFuture(
                        StorageResult.failure(StorageFailure.NOT_FOUND, "missing"));
            }
            stored.put(claim.key(), claim);
            return java.util.concurrent.CompletableFuture.completedFuture(StorageResult.done());
        }

        @Override
        public java.util.concurrent.CompletableFuture<StorageResult<Void>> delete(ClaimKey key) {
            return java.util.concurrent.CompletableFuture.completedFuture(stored.remove(key) == null
                    ? StorageResult.failure(StorageFailure.NOT_FOUND, "missing")
                    : StorageResult.done());
        }

        @Override
        public void close() {
        }
    }
}
