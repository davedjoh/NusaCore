package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyMutationResult;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyTransfer;
import com.dave.nusacore.core.currency.CurrencyTransferResult;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import org.sqlite.SQLiteDataSource;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** SQLite implementation of the integer Scrip wallet and idempotent transaction ledger. */
public final class SqliteCurrencyRepository implements CurrencyRepository {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;
    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final Object shutdownLock = new Object();
    private final Set<Pending<?>> pending = ConcurrentHashMap.newKeySet();
    private volatile SQLiteDataSource source;
    private final CompletableFuture<StorageResult<Path>> openFuture = new CompletableFuture<>();

    private SqliteCurrencyRepository(String threadName) {
        this(Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        }));
    }

    private SqliteCurrencyRepository(ExecutorService executor) {
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    public static SqliteCurrencyRepository open(Path database, String threadName) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteCurrencyRepository repository = new SqliteCurrencyRepository(threadName);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    static SqliteCurrencyRepository open(Path database, ExecutorService executor) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteCurrencyRepository repository = new SqliteCurrencyRepository(executor);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    public static SqliteCurrencyRepository openAsync(Path database, String threadName) {
        Objects.requireNonNull(database, "database");
        SqliteCurrencyRepository repository = new SqliteCurrencyRepository(threadName);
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

    public CompletableFuture<StorageResult<Path>> openFuture() { return openFuture; }
    public boolean ready() { return ready.get(); }

    /** Stops the worker after asynchronous initialisation failed, without waiting from that worker on itself. */
    private void failInitialization() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdown();
        }
    }

    @Override
    public CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> loadAll() {
        return submit(this::loadAllNow).thenApply(result -> {
            if (result.ok()) ready.set(true);
            return result;
        });
    }

    @Override
    public CompletableFuture<StorageResult<CurrencyMutationResult>> apply(CurrencyMutation mutation) {
        Objects.requireNonNull(mutation, "mutation");
        return submit(() -> applyNow(mutation));
    }

    @Override
    public CompletableFuture<StorageResult<CurrencyTransferResult>> transfer(CurrencyTransfer transfer) {
        Objects.requireNonNull(transfer, "transfer");
        return submit(() -> transferNow(transfer));
    }

    @Override
    public CompletableFuture<StorageResult<List<CurrencyRepository.ReasonTotal>>> reasonTotals(Instant since) {
        Objects.requireNonNull(since, "since");
        return submit(() -> reasonTotalsNow(since));
    }

    @Override
    public CompletableFuture<StorageResult<Integer>> recordPlayerDay(CurrencyRepository.PlayerDay row) {
        Objects.requireNonNull(row, "row");
        return submit(() -> recordPlayerDayNow(row));
    }

    @Override
    public CompletableFuture<StorageResult<List<CurrencyRepository.PlayerDay>>> playerDaysSince(String day) {
        Objects.requireNonNull(day, "day");
        return submit(() -> playerDaysSinceNow(day));
    }

    private StorageResult<Integer> recordPlayerDayNow(CurrencyRepository.PlayerDay row) throws SQLException {
        try (Connection connection = source.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO currency_player_days (day, player_uuid, balance, play_ticks)"
                                + " VALUES (?, ?, ?, ?)"
                                + " ON CONFLICT(day, player_uuid) DO UPDATE SET"
                                + " balance = excluded.balance, play_ticks = excluded.play_ticks")) {
            statement.setString(1, row.day());
            statement.setString(2, row.playerId().toString());
            statement.setLong(3, row.balance());
            statement.setLong(4, row.playTicks());
            return StorageResult.success(statement.executeUpdate());
        }
    }

    private StorageResult<List<CurrencyRepository.PlayerDay>> playerDaysSinceNow(String day) throws SQLException {
        List<CurrencyRepository.PlayerDay> rows = new ArrayList<>();
        try (Connection connection = source.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT day, player_uuid, balance, play_ticks FROM currency_player_days"
                                + " WHERE day >= ? ORDER BY day, player_uuid")) {
            statement.setString(1, day);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    rows.add(new CurrencyRepository.PlayerDay(result.getString(1),
                            UUID.fromString(result.getString(2)), result.getLong(3), result.getLong(4)));
                }
            }
        }
        return StorageResult.success(rows);
    }

    /** Reads the ledger only. {@code occurred_at} is stored as an ISO instant, so a string compare orders it. */
    private StorageResult<List<CurrencyRepository.ReasonTotal>> reasonTotalsNow(Instant since) throws SQLException {
        List<CurrencyRepository.ReasonTotal> totals = new ArrayList<>();
        try (Connection connection = source.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT reason, SUM(delta) FROM currency_transactions WHERE occurred_at >= ?"
                                + " GROUP BY reason ORDER BY reason")) {
            statement.setString(1, since.toString());
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    totals.add(new CurrencyRepository.ReasonTotal(result.getString(1), result.getLong(2)));
                }
            }
        }
        return StorageResult.success(totals);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        java.util.List<Runnable> queued;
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
                throw new SQLException("cannot create currency database directory: " + directory);
            }
        }
        SQLiteDataSource prepared = SqliteDataSourceFactory.create(database);
        try (Connection connection = prepared.getConnection()) {
            CurrencySchema.apply(connection);
        }
        source = prepared;
    }

    private StorageResult<CurrencyRepository.CurrencySnapshot> loadAllNow() throws SQLException {
        Map<UUID, Long> balances = new HashMap<>();
        List<String> unreadable = new ArrayList<>();
        try (Connection connection = source.getConnection()) {
            // Read the watermark before the wallets: any commit at or below it is already reflected below, so a
            // buffered report from that commit can be skipped instead of rolling a wallet back.
            long lastLedgerId = maxLedgerId(connection);
            try (Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery("SELECT player_uuid, balance FROM currency_wallets")) {
                while (result.next()) {
                    try {
                        UUID player = UUID.fromString(result.getString(1));
                        long balance = result.getLong(2);
                        if (balance < 0) throw new IllegalArgumentException("negative balance");
                        balances.put(player, balance);
                    } catch (RuntimeException invalid) {
                        unreadable.add("wallet row " + result.getString(1) + ": " + invalid.getMessage());
                    }
                }
            }
            return StorageResult.success(
                    new CurrencyRepository.CurrencySnapshot(balances, unreadable, lastLedgerId));
        }
    }

    private static long maxLedgerId(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT COALESCE(MAX(id), 0) FROM currency_transactions")) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }

    private StorageResult<CurrencyMutationResult> applyNow(CurrencyMutation mutation) throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                CurrencyMutationResult replay = existing(connection, mutation);
                if (replay != null) {
                    connection.rollback();
                    return StorageResult.success(replay);
                }
                long before = balance(connection, mutation.playerId());
                long after;
                try {
                    after = Math.addExact(before, mutation.delta());
                } catch (ArithmeticException overflow) {
                    connection.rollback();
                    return StorageResult.success(new CurrencyMutationResult(CurrencyMutationResult.Status.OVERFLOW,
                            mutation.operationId(), mutation.playerId(), mutation.delta(), before, before, 0L));
                }
                if (after < 0) {
                    connection.rollback();
                    return StorageResult.success(new CurrencyMutationResult(CurrencyMutationResult.Status.INSUFFICIENT_FUNDS,
                            mutation.operationId(), mutation.playerId(), mutation.delta(), before, before, 0L));
                }
                upsertBalance(connection, mutation.playerId(), after);
                long ledgerId = insertTransaction(connection, mutation, before, after);
                connection.commit();
                return StorageResult.success(new CurrencyMutationResult(CurrencyMutationResult.Status.APPLIED,
                        mutation.operationId(), mutation.playerId(), mutation.delta(), before, after, ledgerId));
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private StorageResult<CurrencyTransferResult> transferNow(CurrencyTransfer transfer) throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                CurrencyTransferResult replay = existingTransfer(connection, transfer);
                if (replay != null) {
                    connection.rollback();
                    return StorageResult.success(replay);
                }
                long fromBefore = balance(connection, transfer.fromPlayerId());
                long toBefore = balance(connection, transfer.toPlayerId());
                if (fromBefore < transfer.amount()) {
                    connection.rollback();
                    return StorageResult.success(new CurrencyTransferResult(
                            CurrencyTransferResult.Status.INSUFFICIENT_FUNDS, transfer.operationId(),
                            transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                            fromBefore, fromBefore, toBefore, toBefore, 0L, 0L));
                }
                long fromAfter = fromBefore - transfer.amount();
                long toAfter;
                try {
                    toAfter = Math.addExact(toBefore, transfer.amount());
                } catch (ArithmeticException overflow) {
                    connection.rollback();
                    return StorageResult.success(new CurrencyTransferResult(
                            CurrencyTransferResult.Status.OVERFLOW, transfer.operationId(),
                            transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                            fromBefore, fromBefore, toBefore, toBefore, 0L, 0L));
                }
                upsertBalance(connection, transfer.fromPlayerId(), fromAfter);
                upsertBalance(connection, transfer.toPlayerId(), toAfter);
                long outLedgerId = insertTransaction(connection, transfer.outbound(), fromBefore, fromAfter);
                long inLedgerId = insertTransaction(connection, transfer.inbound(), toBefore, toAfter);
                connection.commit();
                return StorageResult.success(new CurrencyTransferResult(CurrencyTransferResult.Status.APPLIED,
                        transfer.operationId(), transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                        fromBefore, fromAfter, toBefore, toAfter, outLedgerId, inLedgerId));
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    /**
     * The original result of a transfer already in the ledger, or {@code null} when it has never run.
     *
     * <p>Both rows are read here, not just the sender's: the pair is one intent, and a stored pair whose receiver row
     * disagrees must be reported as a conflict rather than silently replayed.
     */
    private static CurrencyTransferResult existingTransfer(Connection connection, CurrencyTransfer transfer)
            throws SQLException {
        CurrencyMutationResult out = existing(connection, transfer.outbound());
        if (out == null) return null;
        if (out.status() == CurrencyMutationResult.Status.IDEMPOTENCY_CONFLICT) {
            return new CurrencyTransferResult(CurrencyTransferResult.Status.IDEMPOTENCY_CONFLICT,
                    transfer.operationId(), transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                    out.balanceBefore(), out.balanceAfter(), 0L, 0L, 0L, 0L);
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT player_uuid, delta, reason, reference, balance_before, balance_after"
                        + " FROM currency_transactions"
                        + " WHERE operation_id = ?")) {
            statement.setString(1, transfer.inboundOperationId().toString());
            try (ResultSet result = statement.executeQuery()) {
                // The two rows were committed together, so a missing receiver row means the pair was edited outside
                // this repository. Replaying it would claim money that is not there.
                if (!result.next()) {
                    return new CurrencyTransferResult(CurrencyTransferResult.Status.IDEMPOTENCY_CONFLICT,
                            transfer.operationId(), transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                            out.balanceBefore(), out.balanceAfter(), 0L, 0L, 0L, 0L);
                }
                boolean same = transfer.toPlayerId().toString().equals(result.getString(1))
                        && transfer.amount() == result.getLong(2)
                        && CurrencyReason.TRANSFER_IN.name().equals(result.getString(3))
                        && Objects.equals(transfer.inbound().reference(), result.getString(4));
                if (!same) {
                    return new CurrencyTransferResult(CurrencyTransferResult.Status.IDEMPOTENCY_CONFLICT,
                            transfer.operationId(), transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                            out.balanceBefore(), out.balanceAfter(), 0L, 0L, 0L, 0L);
                }
                return new CurrencyTransferResult(CurrencyTransferResult.Status.REPLAYED,
                        transfer.operationId(), transfer.fromPlayerId(), transfer.toPlayerId(), transfer.amount(),
                        out.balanceBefore(), out.balanceAfter(), result.getLong(5), result.getLong(6), 0L, 0L);
            }
        }
    }

    private static CurrencyMutationResult existing(Connection connection, CurrencyMutation mutation) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT player_uuid, delta, reason, reference, occurred_at, balance_before, balance_after"
                        + " FROM currency_transactions"
                        + " WHERE operation_id = ?")) {
            statement.setString(1, mutation.operationId().toString());
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return null;
                boolean same = mutation.playerId().toString().equals(result.getString(1))
                        && mutation.delta() == result.getLong(2)
                        && mutation.reason().name().equals(result.getString(3))
                        && Objects.equals(mutation.reference(), result.getString(4));
                long before = result.getLong(6);
                long after = result.getLong(7);
                return new CurrencyMutationResult(same ? CurrencyMutationResult.Status.REPLAYED
                                : CurrencyMutationResult.Status.IDEMPOTENCY_CONFLICT,
                        mutation.operationId(), mutation.playerId(), mutation.delta(), before, after, 0L);
            }
        }
    }

    private static long balance(Connection connection, UUID player) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }

    private static void upsertBalance(Connection connection, UUID player, long balance) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_wallets(player_uuid, balance) VALUES(?, ?)"
                        + " ON CONFLICT(player_uuid) DO UPDATE SET balance = excluded.balance")) {
            statement.setString(1, player.toString());
            statement.setLong(2, balance);
            statement.executeUpdate();
        }
    }

    private static long insertTransaction(Connection connection, CurrencyMutation mutation, long before, long after)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_transactions(operation_id, player_uuid, delta, balance_before, balance_after,"
                        + " reason, reference, occurred_at) VALUES(?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, mutation.operationId().toString());
            statement.setString(2, mutation.playerId().toString());
            statement.setLong(3, mutation.delta());
            statement.setLong(4, before);
            statement.setLong(5, after);
            statement.setString(6, mutation.reason().name());
            statement.setString(7, mutation.reference());
            statement.setString(8, mutation.occurredAt().toString());
            statement.executeUpdate();
        }
        // Read on the same connection and inside the same transaction, so it is this mutation's row and not another's.
        return LedgerIds.lastInserted(connection);
    }

    private <T> CompletableFuture<StorageResult<T>> submit(SqlOperation<T> operation) {
        CompletableFuture<StorageResult<T>> future = new CompletableFuture<>();
        if (closed.get()) {
            future.complete(StorageResult.failure(StorageFailure.CLOSED, "currency storage is closed"));
            return future;
        }
        submit(operation, future);
        return future;
    }

    private <T> void submit(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
        Pending<T> task = new Pending<>(operation, future);
        synchronized (shutdownLock) {
            if (closed.get()) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "currency storage is closed"));
                return;
            }
            pending.add(task);
            try {
                executor.execute(task);
            } catch (RejectedExecutionException rejected) {
                pending.remove(task);
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "currency storage is closed"));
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
                    future.complete(StorageResult.failure(StorageFailure.CLOSED, "currency storage is closed"));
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
                        ? "currency storage closed while operation was running; outcome may be unknown"
                        : "currency operation cancelled before it ran"));
                pending.remove(this);
            }
        }
    }

    @FunctionalInterface
    private interface SqlOperation<T> { StorageResult<T> run() throws SQLException; }
}
