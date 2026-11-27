package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyBalanceSink;
import com.dave.nusacore.core.currency.CurrencyBalanceSink.CommittedBalance;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.shop.ShopRepository;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * SQLite implementation of the shop over the economy database.
 *
 * <p>The repository owns the decision rather than only the write. Inside one {@code IMMEDIATE} transaction it checks
 * whether this operation was already paid, credits the wallet, writes the ledger row, and stores the seller's new
 * price penalty. That is what makes "a retried sale does not pay twice" and "a paid sale always leaves the price
 * behind" true at the moment of the write, instead of being repaired afterwards.
 *
 * <p>The inventory is not here. The caller removes the items from the player before asking, and gives them back when
 * this answers with a failure.
 */
public final class SqliteShopRepository implements ShopRepository {
    private static final long CLOSE_TIMEOUT_SECONDS = 10;

    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final Object shutdownLock = new Object();
    private final java.util.Set<Pending<?>> pending = ConcurrentHashMap.newKeySet();
    private final CurrencyBalanceSink currencyBalances;
    private volatile SQLiteDataSource source;
    private final CompletableFuture<StorageResult<Path>> openFuture = new CompletableFuture<>();

    private SqliteShopRepository(ExecutorService executor, CurrencyBalanceSink currencyBalances) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.currencyBalances = Objects.requireNonNull(currencyBalances, "currencyBalances");
    }

    /** Opens the database on a dedicated worker thread and waits for the schema. */
    public static SqliteShopRepository open(Path database, String threadName) throws SQLException {
        return open(database, threadName, CurrencyBalanceSink.NONE);
    }

    /** Opens the database on a dedicated worker thread, reporting each committed wallet leg to {@code currencyBalances}. */
    public static SqliteShopRepository open(Path database, String threadName, CurrencyBalanceSink currencyBalances)
            throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteShopRepository repository = new SqliteShopRepository(
                Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, threadName);
                    thread.setDaemon(true);
                    return thread;
                }), currencyBalances);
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
    public static SqliteShopRepository open(Path database, ExecutorService executor) throws SQLException {
        return open(database, executor, CurrencyBalanceSink.NONE);
    }

    public static SqliteShopRepository open(Path database, ExecutorService executor,
            CurrencyBalanceSink currencyBalances) throws SQLException {
        Objects.requireNonNull(database, "database");
        SqliteShopRepository repository = new SqliteShopRepository(executor, currencyBalances);
        try {
            repository.prepare(database);
        } catch (SQLException | RuntimeException failure) {
            repository.close();
            throw failure;
        }
        repository.openFuture.complete(StorageResult.success(database));
        return repository;
    }

    public static SqliteShopRepository openAsync(Path database, String threadName) {
        return openAsync(database, threadName, CurrencyBalanceSink.NONE);
    }

    public static SqliteShopRepository openAsync(Path database, String threadName, CurrencyBalanceSink currencyBalances) {
        Objects.requireNonNull(database, "database");
        SqliteShopRepository repository = new SqliteShopRepository(
                Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, threadName);
                    thread.setDaemon(true);
                    return thread;
                }), currencyBalances);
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
    public CompletableFuture<StorageResult<ShopSnapshot>> loadAll() {
        return submit(this::loadAllNow).thenApply(result -> {
            if (result.ok()) ready.set(true);
            return result;
        });
    }

    @Override
    public CompletableFuture<StorageResult<SaleOutcome>> applySale(SaleRecord sale) {
        Objects.requireNonNull(sale, "sale");
        return submit(() -> applySaleNow(sale));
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
                throw new SQLException("cannot create shop database directory: " + directory);
            }
        }
        SQLiteDataSource prepared = SqliteDataSourceFactory.create(database);
        try (Connection connection = prepared.getConnection()) {
            ShopSchema.apply(connection);
        }
        source = prepared;
    }

    private StorageResult<ShopSnapshot> loadAllNow() throws SQLException {
        Map<PriceKey, PriceState> prices = new HashMap<>();
        List<String> unreadable = new ArrayList<>();
        try (Connection connection = source.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "SELECT player_uuid, item_id, penalty_percent, updated_at FROM shop_price_state")) {
            while (result.next()) {
                try {
                    UUID player = UUID.fromString(result.getString(1));
                    String item = result.getString(2);
                    int penalty = result.getInt(3);
                    Instant updated = Instant.parse(result.getString(4));
                    if (penalty < 0) throw new IllegalArgumentException("negative penalty");
                    prices.put(new PriceKey(player, item), new PriceState(penalty, updated));
                } catch (RuntimeException invalid) {
                    unreadable.add("price row " + result.getString(1) + "/" + result.getString(2) + ": "
                            + invalid.getMessage());
                }
            }
        }
        return StorageResult.success(new ShopSnapshot(prices, unreadable));
    }

    private StorageResult<SaleOutcome> applySaleNow(SaleRecord sale) throws SQLException {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                if (ledgerHas(connection, sale.operationId())) {
                    long balance = wallet(connection, sale.playerId());
                    connection.rollback();
                    return StorageResult.success(new SaleOutcome(false, balance));
                }
                long before = wallet(connection, sale.playerId());
                long after;
                try {
                    after = Math.addExact(before, sale.amount());
                } catch (ArithmeticException overflow) {
                    connection.rollback();
                    return StorageResult.failure(StorageFailure.FAILURE, "wallet would overflow");
                }
                writeWallet(connection, sale.playerId(), after);
                long ledgerId = writeLedger(connection, sale, before, after);
                writePrice(connection, sale);
                connection.commit();
                currencyBalances.committed(new CommittedBalance(sale.playerId(), after, ledgerId));
                return StorageResult.success(new SaleOutcome(true, after));
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static boolean ledgerHas(Connection connection, UUID operationId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM currency_transactions WHERE operation_id = ?")) {
            statement.setString(1, operationId.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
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

    private static long writeLedger(Connection connection, SaleRecord sale, long before, long after)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO currency_transactions (operation_id, player_uuid, delta, balance_before,"
                        + " balance_after, reason, reference, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, sale.operationId().toString());
            statement.setString(2, sale.playerId().toString());
            statement.setLong(3, sale.amount());
            statement.setLong(4, before);
            statement.setLong(5, after);
            statement.setString(6, CurrencyReason.SHOP_SALE.name());
            statement.setString(7, sale.reference());
            statement.setString(8, sale.occurredAt().toString());
            statement.executeUpdate();
        }
        return LedgerIds.lastInserted(connection);
    }

    private static void writePrice(Connection connection, SaleRecord sale) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO shop_price_state (player_uuid, item_id, penalty_percent, updated_at)"
                        + " VALUES (?, ?, ?, ?)"
                        + " ON CONFLICT(player_uuid, item_id) DO UPDATE SET"
                        + " penalty_percent = excluded.penalty_percent, updated_at = excluded.updated_at")) {
            statement.setString(1, sale.playerId().toString());
            statement.setString(2, sale.itemId());
            statement.setInt(3, sale.penaltyAfter());
            statement.setString(4, sale.occurredAt().toString());
            statement.executeUpdate();
        }
    }

    private <T> CompletableFuture<StorageResult<T>> submit(SqlOperation<T> operation) {
        CompletableFuture<StorageResult<T>> future = new CompletableFuture<>();
        if (closed.get()) {
            future.complete(StorageResult.failure(StorageFailure.CLOSED, "shop storage is closed"));
            return future;
        }
        submit(operation, future);
        return future;
    }

    private <T> void submit(SqlOperation<T> operation, CompletableFuture<StorageResult<T>> future) {
        Pending<T> task = new Pending<>(operation, future);
        synchronized (shutdownLock) {
            if (closed.get()) {
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "shop storage is closed"));
                return;
            }
            pending.add(task);
            try {
                executor.execute(task);
            } catch (RejectedExecutionException rejected) {
                pending.remove(task);
                future.complete(StorageResult.failure(StorageFailure.CLOSED, "shop storage is closed"));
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
                    future.complete(StorageResult.failure(StorageFailure.CLOSED, "shop storage is closed"));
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
                        ? "shop storage closed while operation was running; outcome may be unknown"
                        : "shop operation cancelled before it ran"));
                pending.remove(this);
            }
        }
    }

    @FunctionalInterface
    private interface SqlOperation<T> {
        StorageResult<T> run() throws SQLException;
    }
}
