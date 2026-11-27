package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyBalanceSink;
import com.dave.nusacore.core.currency.CurrencyBalanceSink.CommittedBalance;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.tax.TaxInvoice;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxPolicy;
import com.dave.nusacore.core.tax.TaxRepository;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxResult;
import com.dave.nusacore.core.tax.TaxRules;
import com.dave.nusacore.core.tax.TaxState;
import com.dave.nusacore.core.tax.TaxableObject;
import org.sqlite.SQLiteDataSource;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * SQLite implementation of tax over the economy database.
 *
 * <p>Like the guild and quest repositories, this class owns the decision rather than only the write. Inside one
 * {@code IMMEDIATE} transaction it reads the invoices, decides what has come due, prices it, debits the wallet, and
 * writes the ledger row. That is what makes "this invoice was issued once", "the payer really had the Scrip", and "a
 * retried payment does not charge twice" true at the moment of the write.
 *
 * <p>The claims themselves are not in this file. The caller supplies the billable objects from the claim cache, and
 * suspension is published to protection by the service after the commit. A crash between those two steps leaves an
 * invoice that is correct and a projection that is stale; the projection is rebuilt on the next load, and protection
 * fails closed in the meantime because the claim view itself is not ready.
 */
public final class SqliteTaxRepository implements TaxRepository {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    private final ExecutorService executor;
    private final Clock clock;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final Object shutdownLock = new Object();
    private final Set<Pending<?>> pending = ConcurrentHashMap.newKeySet();
    private final CurrencyBalanceSink currencyBalances;
    private volatile SQLiteDataSource source;
    private final CompletableFuture<StorageResult<Path>> openFuture = new CompletableFuture<>();

    private SqliteTaxRepository(Clock clock, ExecutorService executor, CurrencyBalanceSink currencyBalances) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.currencyBalances = Objects.requireNonNull(currencyBalances, "currencyBalances");
    }

    /** Opens the database on a dedicated worker thread and waits for the schema. */
    public static SqliteTaxRepository open(Path database, Clock clock, String threadName) throws SQLException {
        return open(database, clock, threadName, CurrencyBalanceSink.NONE);
    }

    /** Opens the database on a dedicated worker thread, reporting each committed wallet leg to {@code currencyBalances}. */
    public static SqliteTaxRepository open(Path database, Clock clock, String threadName,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteTaxRepository repository = new SqliteTaxRepository(clock, newSingleWorker(threadName),
                currencyBalances);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    /** Opens the database on a caller-supplied worker, for tests and for the server session. */
    public static SqliteTaxRepository open(Path database, Clock clock, ExecutorService executor)
            throws SQLException {
        return open(database, clock, executor, CurrencyBalanceSink.NONE);
    }

    public static SqliteTaxRepository open(Path database, Clock clock, ExecutorService executor,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteTaxRepository repository = new SqliteTaxRepository(clock, executor, currencyBalances);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    /** Opens the database without blocking the caller. */
    public static SqliteTaxRepository openAsync(Path database, Clock clock, String threadName) {
        return openAsync(database, clock, threadName, CurrencyBalanceSink.NONE);
    }

    public static SqliteTaxRepository openAsync(Path database, Clock clock, String threadName,
            CurrencyBalanceSink currencyBalances) {
        Objects.requireNonNull(database, "database");
        SqliteTaxRepository repository = new SqliteTaxRepository(clock, newSingleWorker(threadName),
                currencyBalances);
        repository.submit(() -> {
            try {
                repository.prepare(database);
                return StorageResult.success(database);
            } catch (SQLException | RuntimeException failure) {
                StorageResult<Path> result = StorageResult.failure(StorageFailure.FAILURE,
                        failure.getMessage() == null ? failure.toString() : failure.getMessage());
                repository.failInitialization();
                return result;
            }
        }, repository.openFuture);
        return repository;
    }

    private static ExecutorService newSingleWorker(String threadName) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
    }

    public CompletableFuture<StorageResult<Path>> openFuture() {
        return openFuture;
    }

    public boolean ready() {
        return ready.get();
    }

    private void failInitialization() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdown();
        }
    }

    @Override
    public CompletableFuture<StorageResult<TaxSnapshot>> loadAll() {
        return submit(this::loadAllNow).thenApply(result -> {
            if (result.ok()) ready.set(true);
            return result;
        });
    }

    @Override
    public CompletableFuture<StorageResult<TaxApplyResult>> apply(TaxRequest request, List<TaxableObject> candidates,
            TaxPolicy policy) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(policy, "policy");
        return submit(() -> applyNow(request, candidates, policy));
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        List<Runnable> queued;
        synchronized (shutdownLock) {
            queued = executor.shutdownNow();
        }
        for (Runnable task : queued) {
            if (task instanceof Pending<?> pendingTask) pendingTask.cancel();
        }
        try {
            if (!executor.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                for (Pending<?> task : pending) task.cancel();
                executor.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            for (Pending<?> task : pending) task.cancel();
            executor.shutdownNow();
        }
    }

    private void prepare(Path database) throws SQLException {
        Path parent = database.toAbsolutePath().getParent();
        if (parent != null) {
            File directory = parent.toFile();
            if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
                throw new SQLException("cannot create economy database directory: " + directory);
            }
        }
        SQLiteDataSource prepared = SqliteDataSourceFactory.create(database);
        try (Connection connection = prepared.getConnection()) {
            TaxSchema.apply(connection);
        }
        source = prepared;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Read
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<TaxSnapshot> loadAllNow() throws SQLException {
        try (Connection connection = source.getConnection()) {
            Loaded loaded = readState(connection);
            return StorageResult.success(new TaxSnapshot(loaded.state(), loaded.unreadable()));
        }
    }

    private record Loaded(TaxState state, List<String> unreadable) {
    }

    private static Loaded readState(Connection connection) throws SQLException {
        List<String> unreadable = new ArrayList<>();
        List<TaxInvoice> invoices = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT id, kind, object_key, payer_uuid, cycle, principal, paid, issued_at, due_at"
                                + " FROM tax_invoices")) {
            while (rows.next()) {
                String id = rows.getString(1);
                try {
                    invoices.add(new TaxInvoice(
                            UUID.fromString(id),
                            TaxKind.valueOf(rows.getString(2)),
                            rows.getString(3),
                            UUID.fromString(rows.getString(4)),
                            rows.getInt(5),
                            rows.getLong(6),
                            rows.getLong(7),
                            Instant.parse(rows.getString(8)),
                            Instant.parse(rows.getString(9))));
                } catch (RuntimeException invalid) {
                    unreadable.add("tax invoice row " + id + ": " + invalid.getMessage());
                }
            }
        }

        Set<TaxState.AutodebitKey> autodebit = new HashSet<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT payer_uuid, kind FROM tax_autodebit")) {
            while (rows.next()) {
                try {
                    autodebit.add(new TaxState.AutodebitKey(
                            UUID.fromString(rows.getString(1)),
                            TaxKind.valueOf(rows.getString(2))));
                } catch (RuntimeException invalid) {
                    unreadable.add("tax autodebit row: " + invalid.getMessage());
                }
            }
        }

        try {
            return new Loaded(TaxState.of(invoices, autodebit), List.copyOf(unreadable));
        } catch (RuntimeException corrupt) {
            List<String> failures = new ArrayList<>(unreadable);
            failures.add(corrupt.getMessage());
            return new Loaded(TaxState.empty(), List.copyOf(failures));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Write
    // ---------------------------------------------------------------------------------------------------------

    private StorageResult<TaxApplyResult> applyNow(TaxRequest request, List<TaxableObject> candidates,
            TaxPolicy policy) throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Loaded loaded = readState(connection);
                if (!loaded.unreadable().isEmpty()) {
                    connection.rollback();
                    return StorageResult.failure(StorageFailure.CORRUPT_ROW, loaded.unreadable().get(0));
                }
                TaxState state = loaded.state();
                Instant now = clock.instant();
                List<CommittedBalance> debits = new ArrayList<>();

                Decision decision = switch (request) {
                    case TaxRequest.IssueDue issue ->
                            issueNow(connection, state, candidates, policy, issue.now());
                    case TaxRequest.Pay pay -> payNow(connection, state, pay, debits);
                    case TaxRequest.SetAutodebit setting -> setAutodebitNow(connection, setting);
                    case TaxRequest.RunAutodebit run -> autodebitNow(connection, state, run.now(), debits);
                };

                Loaded after = readState(connection);
                connection.commit();
                for (CommittedBalance debit : debits) currencyBalances.committed(debit);
                return StorageResult.success(new TaxApplyResult(decision.result(), after.state(), decision.issued()));
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private record Decision(TaxResult result, int issued) {
        static Decision of(TaxResult result) {
            return new Decision(result, 0);
        }
    }

    private static Decision issueNow(Connection connection, TaxState state, List<TaxableObject> candidates,
            TaxPolicy policy, Instant now) throws SQLException {
        if (policy.unconfigured()) {
            return Decision.of(TaxResult.of(TaxResult.Status.NOT_CONFIGURED, "assetTaxCorePrice"));
        }
        int issued = 0;
        for (TaxableObject candidate : candidates) {
            int cycle = TaxRules.cycleAt(candidate.createdAt(), now);
            if (cycle < 1) {
                continue;
            }
            if (state.issued(candidate.kind(), candidate.objectKey(), cycle)) {
                continue;
            }
            long principal = candidate.kind() == TaxKind.ASSET
                    ? candidate.pricing() == TaxableObject.Pricing.BELT
                            ? policy.beltPrice()
                            : policy.assetPriceAt(candidate.distanceBlocks())
                    : policy.clanPrice();
            if (principal <= 0) {
                continue;
            }
            Instant dueAt = TaxRules.dueAt(candidate.createdAt(), cycle);
            // Issued when it fell due, not when the server happened to notice. A server that was stopped for a month
            // comes back and issues an invoice that is already late, which is what GQ-046 wants: tax runs while the
            // owner is offline. Using `now` here would reset the clock and hand out a free month of grace.
            insertInvoice(connection, new TaxInvoice(
                    UUID.randomUUID(),
                    candidate.kind(),
                    candidate.objectKey(),
                    candidate.payer(),
                    cycle,
                    principal,
                    0L,
                    dueAt,
                    dueAt));
            issued++;
        }
        return new Decision(TaxResult.count(issued > 0 ? TaxResult.Status.ISSUED : TaxResult.Status.ALREADY_ISSUED,
                issued), issued);
    }

    private static Decision payNow(Connection connection, TaxState state, TaxRequest.Pay pay,
            List<CommittedBalance> debits) throws SQLException {
        TaxInvoice invoice = state.invoice(pay.invoiceId()).orElse(null);
        if (invoice == null) {
            return Decision.of(TaxResult.of(TaxResult.Status.UNKNOWN_INVOICE));
        }
        if (!invoice.payer().equals(pay.actor())) {
            return Decision.of(TaxResult.of(TaxResult.Status.NOT_PAYER));
        }
        if (invoice.settled()) {
            return Decision.of(TaxResult.invoice(TaxResult.Status.ALREADY_PAID, invoice, 0L));
        }
        long amount = Math.min(pay.amount(), invoice.outstanding());
        if (amount <= 0) {
            return Decision.of(TaxResult.of(TaxResult.Status.AMOUNT_INVALID));
        }
        if (ledgerHas(connection, pay.operationId())) {
            return Decision.of(TaxResult.invoice(TaxResult.Status.ALREADY_PAID, invoice, 0L));
        }
        if (!debit(connection, invoice.payer(), amount, pay.operationId(), reasonFor(invoice.kind()),
                invoice.id().toString(), Instant.now(), debits)) {
            return Decision.of(TaxResult.invoice(TaxResult.Status.INSUFFICIENT_FUNDS, invoice,
                    invoice.outstanding()));
        }
        TaxInvoice settled = invoice.withPayment(amount);
        writePaid(connection, settled);
        return Decision.of(TaxResult.invoice(
                settled.settled() ? TaxResult.Status.SETTLED : TaxResult.Status.PAID, settled, amount));
    }

    private static Decision setAutodebitNow(Connection connection, TaxRequest.SetAutodebit setting)
            throws SQLException {
        if (setting.enabled()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO tax_autodebit (payer_uuid, kind) VALUES (?, ?)"
                            + " ON CONFLICT(payer_uuid, kind) DO NOTHING")) {
                statement.setString(1, setting.actor().toString());
                statement.setString(2, setting.kind().name());
                statement.executeUpdate();
            }
            return Decision.of(TaxResult.of(TaxResult.Status.AUTODEBIT_ENABLED, setting.kind().name()));
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM tax_autodebit WHERE payer_uuid = ? AND kind = ?")) {
            statement.setString(1, setting.actor().toString());
            statement.setString(2, setting.kind().name());
            statement.executeUpdate();
        }
        return Decision.of(TaxResult.of(TaxResult.Status.AUTODEBIT_DISABLED, setting.kind().name()));
    }

    /**
     * Attempts every invoice whose payer opted in.
     *
     * <p>GQ-045 and GQ-049: an enabled autodebit is attempted at due time even when the payer is offline, and
     * insufficient funds leave the invoice unpaid rather than creating a negative balance. A skipped invoice is not an
     * error, so the answer counts what was paid.
     */
    private static Decision autodebitNow(Connection connection, TaxState state, Instant now,
            List<CommittedBalance> debits) throws SQLException {
        int paid = 0;
        for (TaxInvoice invoice : state.invoices()) {
            if (invoice.settled() || !state.autodebit(invoice.payer(), invoice.kind())) {
                continue;
            }
            if (now.isBefore(invoice.dueAt())) {
                continue;
            }
            long amount = invoice.outstanding();
            UUID operationId = TaxRules.paymentOperationId(invoice.id(), invoice.paid() + amount);
            if (ledgerHas(connection, operationId)) {
                continue;
            }
            if (!debit(connection, invoice.payer(), amount, operationId, reasonFor(invoice.kind()),
                    invoice.id().toString(), now, debits)) {
                continue;
            }
            writePaid(connection, invoice.withPayment(amount));
            paid++;
        }
        return new Decision(TaxResult.count(paid > 0 ? TaxResult.Status.AUTODEBIT_RAN : TaxResult.Status.ALREADY_PAID,
                paid), 0);
    }

    private static void insertInvoice(Connection connection, TaxInvoice invoice) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO tax_invoices (id, kind, object_key, payer_uuid, cycle, principal, paid, issued_at,"
                        + " due_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, invoice.id().toString());
            statement.setString(2, invoice.kind().name());
            statement.setString(3, invoice.objectKey());
            statement.setString(4, invoice.payer().toString());
            statement.setInt(5, invoice.cycle());
            statement.setLong(6, invoice.principal());
            statement.setLong(7, invoice.paid());
            statement.setString(8, invoice.issuedAt().toString());
            statement.setString(9, invoice.dueAt().toString());
            statement.executeUpdate();
        }
    }

    private static void writePaid(Connection connection, TaxInvoice invoice) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE tax_invoices SET paid = ? WHERE id = ?")) {
            statement.setLong(1, invoice.paid());
            statement.setString(2, invoice.id().toString());
            statement.executeUpdate();
        }
    }

    private static CurrencyReason reasonFor(TaxKind kind) {
        return kind == TaxKind.ASSET ? CurrencyReason.TAX_CLAIM : CurrencyReason.TAX_GUILD;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Wallet, inside the tax transaction
    // ---------------------------------------------------------------------------------------------------------

    private static boolean ledgerHas(Connection connection, UUID operationId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM currency_transactions WHERE operation_id = ?")) {
            statement.setString(1, operationId.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private static boolean debit(Connection connection, UUID player, long amount, UUID operationId,
            CurrencyReason reason, String reference, Instant now, List<CommittedBalance> debits) throws SQLException {
        if (amount == 0) {
            return true;
        }
        long before = wallet(connection, player);
        if (before < amount) {
            return false;
        }
        long after = before - amount;
        writeWallet(connection, player, after);
        long ledgerId = writeLedger(connection, operationId, player, -amount, before, after, reason, reference, now);
        debits.add(new CommittedBalance(player, after, ledgerId));
        return true;
    }

    private static long wallet(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    private static void writeWallet(Connection connection, UUID player, long balance) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_wallets (player_uuid, balance) VALUES (?, ?)"
                        + " ON CONFLICT(player_uuid) DO UPDATE SET balance = excluded.balance")) {
            statement.setString(1, player.toString());
            statement.setLong(2, balance);
            statement.executeUpdate();
        }
    }

    private static long writeLedger(Connection connection, UUID operationId, UUID player, long delta, long before,
            long after, CurrencyReason reason, String reference, Instant now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_transactions (operation_id, player_uuid, delta, balance_before, balance_after,"
                        + " reason, reference, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, operationId.toString());
            statement.setString(2, player.toString());
            statement.setLong(3, delta);
            statement.setLong(4, before);
            statement.setLong(5, after);
            statement.setString(6, reason.name());
            statement.setString(7, reference);
            statement.setString(8, now.toString());
            statement.executeUpdate();
        }
        return LedgerIds.lastInserted(connection);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Worker
    // ---------------------------------------------------------------------------------------------------------

    private <T> CompletableFuture<StorageResult<T>> submit(SqlOperation<T> operation) {
        CompletableFuture<StorageResult<T>> future = new CompletableFuture<>();
        if (closed.get()) {
            future.complete(StorageResult.failure(StorageFailure.CLOSED, "tax storage is closed"));
            return future;
        }
        submit(operation, future);
        return future;
    }

    private <T> void submit(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
        Pending<T> task = new Pending<>(operation, future);
        synchronized (shutdownLock) {
            if (closed.get()) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "tax storage is closed"));
                return;
            }
            pending.add(task);
            try {
                executor.execute(task);
            } catch (RejectedExecutionException rejected) {
                pending.remove(task);
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "tax storage is closed"));
            }
        }
    }

    private final class Pending<T> implements Runnable {
        private final SqlOperation<T> operation;
        private final CompletableFuture<StorageResult<T>> future;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private volatile boolean started;

        private Pending(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
            this.operation = operation;
            this.future = future;
        }

        @Override
        public void run() {
            synchronized (shutdownLock) {
                if (cancelled.get() || future.isDone()) {
                    pending.remove(this);
                    return;
                }
                started = true;
            }
            try {
                if (closed.get()) {
                    future.complete(StorageResult.failure(StorageFailure.CLOSED, "tax storage is closed"));
                } else {
                    future.complete(operation.run());
                }
            } catch (SQLException failure) {
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.getMessage()));
            } catch (RuntimeException failure) {
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
            } finally {
                pending.remove(this);
            }
        }

        private void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, started
                        ? "tax storage closed while operation was running; outcome may be unknown"
                        : "tax operation cancelled before it ran"));
                pending.remove(this);
            }
        }
    }

    @FunctionalInterface
    private interface SqlOperation<T> {
        StorageResult<T> run() throws SQLException;
    }
}
