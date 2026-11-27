package com.dave.nusacore.server.tax;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.sqlite.CurrencySchema;
import com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory;
import com.dave.nusacore.core.storage.sqlite.SqliteTaxRepository;
import com.dave.nusacore.core.storage.sqlite.TaxSchema;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxPolicy;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxService;
import com.dave.nusacore.core.tax.TaxableObject;

import com.mojang.brigadier.CommandDispatcher;

import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;

import net.fabricmc.fabric.api.util.TriState;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code /tax} through a real Brigadier dispatcher, the real permission gate, the real {@link TaxService}, and the real
 * SQLite repository.
 *
 * <p>Only the command source and the invoice candidates are replaced. Everything between the typed command and the
 * database is production code, so a command that reports success has genuinely committed and the wallet really moved.
 */
class TaxCommandsTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = CREATED.plus(Duration.ofDays(31));

    private static final TaxPolicy POLICY = new TaxPolicy(1_000, 200, 5_000, 2, 300);

    /** Answers only NusaCore tax nodes, so this test cannot mask the no-provider fallback of other packages. */
    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            if (!permission.startsWith("nusacore.tax.")) {
                return TriState.DEFAULT;
            }
            return GRANTED.get().contains(permission) ? TriState.TRUE : TriState.FALSE;
        });
    }

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @TempDir
    Path temp;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private UUID actor = OWNER;
    private Path database;
    private TaxService service;
    private TaxCommands commands;
    private final List<TaxableObject> candidates = new ArrayList<>();
    private final AtomicReference<Set<ClaimKey>> published = new AtomicReference<>(Set.of());
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

    @AfterEach
    void tearDown() {
        GRANTED.set(Set.of());
        if (service != null) service.close();
        worker.shutdownNow();
    }

    @Test
    void theCommandRegistersAndNeverTakesOverAnExistingName() {
        setUp();

        assertNotNull(dispatcher.getRoot().getChild(TaxCommands.COMMAND));

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal(TaxCommands.COMMAND).executes(context -> 7));
        new TaxCommands(() -> service, source -> actor, source -> null).register(occupied);
        assertSame(existing, occupied.getRoot().getChild(TaxCommands.COMMAND));
    }

    @Test
    void everyTaxCommandIsDeniedWithoutItsNode() throws Exception {
        setUp();

        for (String command : List.of("tax", "tax list", "tax pay 1 10", "tax autodebit asset on", "tax issue")) {
            RecordingSource each = new RecordingSource();
            assertEquals(0, execute(command, each), command);
            assertEquals(List.of(text(Messages.NO_PERMISSION)), each.messages, command);
        }
    }

    @Test
    void anEmptyListSaysSo() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_VIEW);

        RecordingSource source = run("tax");

        assertEquals(List.of(text(Messages.TAX_NONE)), source.messages);
    }

    @Test
    void issuingThenListingShowsOneNumberedInvoice() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_ADMIN, PermissionNodes.TAX_VIEW);
        candidates.add(new TaxableObject(TaxKind.ASSET, "minecraft:overworld@0,0", OWNER, CREATED, 0L));

        RecordingSource issued = run("tax issue");
        assertEquals(List.of(text(Messages.TAX_ISSUED, 1L)), issued.messages);

        RecordingSource listed = run("tax list");
        assertEquals(2, listed.messages.size(), listed.messages.toString());
        assertTrue(listed.messages.get(0).startsWith("#1 claim"), listed.messages.get(0));
        assertTrue(listed.messages.get(0).contains("1000 Scrip owed"), listed.messages.get(0));
        assertTrue(listed.messages.get(1).startsWith("You owe 1000 Scrip"), listed.messages.get(1));
    }

    @Test
    void payingByListNumberSettlesTheInvoice() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_ADMIN, PermissionNodes.TAX_PAY, PermissionNodes.TAX_VIEW);
        candidates.add(new TaxableObject(TaxKind.ASSET, "minecraft:overworld@0,0", OWNER, CREATED, 0L));
        run("tax issue");

        RecordingSource paid = run("tax pay 1 1000");

        assertEquals(List.of(text(Messages.TAX_SETTLED, 1_000L, 1)), paid.messages);
        assertEquals(0, wallet(OWNER), "the wallet started at 1000 and the whole invoice was paid");
    }

    @Test
    void anInvoiceNumberOutOfRangeIsRefused() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_ADMIN, PermissionNodes.TAX_PAY);
        candidates.add(new TaxableObject(TaxKind.ASSET, "minecraft:overworld@0,0", OWNER, CREATED, 0L));
        run("tax issue");

        RecordingSource refused = run("tax pay 5 10");

        assertEquals(List.of(text(Messages.TAX_UNKNOWN_INVOICE)), refused.messages);
    }

    @Test
    void autodebitCanBeTurnedOnAndOff() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_PAY);

        RecordingSource on = run("tax autodebit asset on");
        assertEquals(List.of(text(Messages.TAX_AUTODEBIT_ON, "claim")), on.messages);
        assertTrue(service.autodebit(OWNER, TaxKind.ASSET));

        RecordingSource off = run("tax autodebit asset off");
        assertEquals(List.of(text(Messages.TAX_AUTODEBIT_OFF, "claim")), off.messages);
        assertFalse(service.autodebit(OWNER, TaxKind.ASSET));
    }

    @Test
    void anOverdueInvoicePublishesItsClaimAsSuspended() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_ADMIN, PermissionNodes.TAX_PAY);
        candidates.add(new TaxableObject(TaxKind.ASSET, "minecraft:overworld@0,0", OWNER, CREATED, 0L));
        run("tax issue");

        // The invoice fell due 30 days after creation; NOW is 31 days, so it is inside grace and not suspended yet.
        assertTrue(published.get().isEmpty(), "grace has not expired");

        // Pay nothing and move past grace: the next load publishes the suspension.
        service.load().join();
        assertTrue(published.get().isEmpty());

        TaxService later = new TaxService(
                SqliteTaxRepository.open(database, Clock.fixed(NOW.plus(Duration.ofDays(5)), ZoneOffset.UTC), worker),
                () -> POLICY, () -> List.of(candidates.get(0)), published::set,
                Clock.fixed(NOW.plus(Duration.ofDays(5)), ZoneOffset.UTC));
        try {
            assertTrue(later.load().join().ok());
            assertEquals(Set.of(ClaimKey.fromChunk("minecraft:overworld", 0, 0)), published.get(),
                    "GQ-047: arrears past grace suspend the claim");
        } finally {
            later.close();
        }
    }

    @Test
    void everyArgumentWithAKnownValueSetSuggestsIt() throws Exception {
        setUp();
        grant(PermissionNodes.TAX_ADMIN, PermissionNodes.TAX_PAY, PermissionNodes.TAX_VIEW);
        candidates.add(new TaxableObject(TaxKind.ASSET, "minecraft:overworld@0,0", OWNER, CREATED, 0L));
        run("tax issue");

        assertEquals(List.of("asset", "clan"), suggestions("tax autodebit "));
        assertEquals(List.of("1"), suggestions("tax pay "), "the invoice number is suggested");
        assertEquals(List.of("off", "on"), suggestions("tax autodebit asset "));
    }

    // ---------------------------------------------------------------------------------------------------------

    private void setUp() {
        try {
            database = temp.resolve("economy.db");
            try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
                CurrencySchema.apply(connection);
                TaxSchema.apply(connection);
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO currency_wallets (player_uuid, balance) VALUES (?, ?)")) {
                    statement.setString(1, OWNER.toString());
                    statement.setLong(2, 1_000);
                    statement.executeUpdate();
                }
            }

            service = new TaxService(
                    SqliteTaxRepository.open(database, Clock.fixed(NOW, ZoneOffset.UTC), worker),
                    () -> POLICY,
                    () -> List.copyOf(candidates),
                    published::set,
                    Clock.fixed(NOW, ZoneOffset.UTC));
            assertTrue(service.load().join().ok());
            assertTrue(service.ready());
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }

        MinecraftServer server = null;
        commands = new TaxCommands(() -> service, source -> actor, source -> server);
        commands.register(dispatcher);
    }

    /** Runs one command with a fresh recorder and waits for its answer, so the next step sees the committed state. */
    private RecordingSource run(String command) throws Exception {
        RecordingSource source = new RecordingSource();
        assertEquals(1, execute(command, source), command);
        await(source);
        return source;
    }

    private long wallet(UUID player) {
        try (Connection connection = SqliteDataSourceFactory.create(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static void await(RecordingSource source) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (source.messages.isEmpty() && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertFalse(source.messages.isEmpty(), "the command never answered");
    }

    private int execute(String command, RecordingSource source) throws Exception {
        return dispatcher.execute(command, stack(source));
    }

    /** The tab-completion the client would show after typing {@code command}. */
    private List<String> suggestions(String command) throws Exception {
        var parsed = dispatcher.parse(command, stack(new RecordingSource()));
        return dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(com.mojang.brigadier.suggestion.Suggestion::getText)
                .toList();
    }

    private static void grant(String... nodes) {
        GRANTED.set(Set.of(nodes));
    }

    private static String text(String key, Object... arguments) {
        return MessageText.component(key, arguments).getString();
    }

    private static CommandSourceStack stack(CommandSource source) {
        return new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0, "test",
                Component.literal("test"), null, null);
    }

    private static final class RecordingSource implements CommandSource {
        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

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
