package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.identity.PlayerIdentity;
import com.dave.nusacore.core.identity.PlayerIdentityRepository;
import com.dave.nusacore.core.identity.PlayerIdentityService;

import org.sqlite.SQLiteDataSource;

import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * SQLite implementation of {@link PlayerIdentityRepository}.
 *
 * <p>Its own connection, its own single-thread executor, and its own transactions. Identity is not shared state that
 * another module must see instantly: the currency cache is published row by row for a different reason, and nothing in
 * the identity path needs that.
 *
 * <p>{@link #touch} is deliberately one transaction. On a busy server two connections for one UUID can arrive close
 * together, and a read-then-insert would create two identities for one player. {@code BEGIN IMMEDIATE} plus the unique
 * index makes the second one either see the first or fail, never duplicate it.
 */
public final class SqlitePlayerIdentityRepository implements PlayerIdentityRepository, AutoCloseable {
    private static final String UNKNOWN_UUID = PlayerIdentitySchema.UNKNOWN_UUID;

    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile SQLiteDataSource source;

    private SqlitePlayerIdentityRepository(String threadName) {
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Opens the database eagerly, on the calling thread. Used by tests and by an explicit startup path. */
    public static SqlitePlayerIdentityRepository open(Path database, String threadName) throws SQLException {
        SqlitePlayerIdentityRepository repository = new SqlitePlayerIdentityRepository(threadName);
        repository.source = SqliteDataSourceFactory.create(database);
        try (Connection connection = repository.source.getConnection()) {
            PlayerIdentitySchema.apply(connection);
        }
        return repository;
    }

    /** Opens the database on its own thread, so a slow disk does not stall the server start. */
    public static SqlitePlayerIdentityRepository openAsync(Path database, String threadName) {
        SqlitePlayerIdentityRepository repository = new SqlitePlayerIdentityRepository(threadName);
        repository.executor.execute(() -> {
            try {
                repository.source = SqliteDataSourceFactory.create(database);
                try (Connection connection = repository.source.getConnection()) {
                    PlayerIdentitySchema.apply(connection);
                }
            } catch (SQLException failure) {
                LoggerFactory.getLogger("nusacore").error("Identity storage could not be opened at {}", database,
                        failure);
            }
        });
        return repository;
    }

    @Override
    public CompletableFuture<Optional<PlayerIdentity>> find(UUID playerUuid) {
        return submit(() -> findNow(playerUuid));
    }

    @Override
    public CompletableFuture<Optional<PlayerIdentity>> findById(String nusaid) {
        return submit(() -> findByIdNow(nusaid));
    }

    @Override
    public CompletableFuture<Optional<PlayerIdentity>> touch(UUID playerUuid, String name, Instant at,
            String candidate) {
        return submit(() -> touchNow(playerUuid, name, at, candidate));
    }

    @Override
    public CompletableFuture<Optional<PlayerIdentity>> relink(UUID playerUuid, String target, Instant at) {
        return submit(() -> relinkNow(playerUuid, target, at));
    }

    @Override
    public CompletableFuture<Boolean> revoke(String nusaid, Instant at) {
        return submit(() -> revokeNow(nusaid, at));
    }

    @Override
    public CompletableFuture<List<PlayerIdentity>> recent(int limit) {
        int capped = Math.max(1, Math.min(PlayerIdentityService.MAX_RECENT, limit));
        return submit(() -> recentNow(capped));
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException interrupted) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private Optional<PlayerIdentity> findNow(UUID playerUuid) throws SQLException {
        try (Connection connection = connection()) {
            String nusaid = linkOwner(connection, playerUuid.toString());
            if (nusaid == null) return Optional.empty();
            return read(connection, nusaid);
        }
    }

    private Optional<PlayerIdentity> findByIdNow(String nusaid) throws SQLException {
        try (Connection connection = connection()) {
            return read(connection, nusaid);
        }
    }

    private List<PlayerIdentity> recentNow(int limit) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (Connection connection = connection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT nusaid FROM player_identity WHERE revoked_at IS NULL ORDER BY last_seen DESC LIMIT ?")) {
                statement.setInt(1, limit);
                try (ResultSet row = statement.executeQuery()) {
                    while (row.next()) ids.add(row.getString(1));
                }
            }
            List<PlayerIdentity> identities = new ArrayList<>(ids.size());
            for (String id : ids) {
                // One read per row on the worker thread. The list is capped at MAX_RECENT, so this stays a handful of
                // small statements rather than a join that has to be kept in step with read().
                read(connection, id).ifPresent(identities::add);
            }
            return List.copyOf(identities);
        }
    }

    private Optional<PlayerIdentity> touchNow(UUID playerUuid, String name, Instant at, String candidate)
            throws SQLException {
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                String existing = linkOwner(connection, playerUuid.toString());
                String nusaid = existing;
                if (nusaid == null) {
                    nusaid = insertIdentity(connection, candidate, name, at);
                    attach(connection, nusaid, playerUuid.toString(), at);
                } else {
                    touchExisting(connection, nusaid, name, at);
                    touchLink(connection, nusaid, playerUuid.toString(), at);
                }
                if (name != null) recordName(connection, nusaid, name, at);
                connection.commit();
                return read(connection, nusaid);
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private Optional<PlayerIdentity> relinkNow(UUID playerUuid, String target, Instant at) throws SQLException {
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                String uuid = playerUuid.toString();
                if (!identityExists(connection, target)) {
                    connection.rollback();
                    return Optional.empty();
                }
                String previous = linkOwner(connection, uuid);
                boolean alreadyOnTarget = target.equals(previous);
                if (previous != null && !alreadyOnTarget) {
                    detach(connection, previous, uuid);
                }
                if (alreadyOnTarget) {
                    touchLink(connection, target, uuid, at);
                } else {
                    // The link was just detached, or there never was one: either way it has to be inserted, not
                    // updated. Updating a row this method removed would silently drop the account.
                    attach(connection, target, uuid, at);
                }
                touchExisting(connection, target, null, at);
                connection.commit();
                return read(connection, target);
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private boolean revokeNow(String nusaid, Instant at) throws SQLException {
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE player_identity SET revoked_at = ? WHERE nusaid = ? AND revoked_at IS NULL")) {
                    statement.setString(1, at.toString());
                    statement.setString(2, nusaid);
                    if (statement.executeUpdate() == 0) {
                        connection.rollback();
                        return false;
                    }
                }
                // The links go with the revoke: the schema allows one identity per UUID, so keeping them would stop
                // the player from ever getting a fresh identity.
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM player_identity_links WHERE nusaid = ?")) {
                    statement.setString(1, nusaid);
                    statement.executeUpdate();
                }
                connection.commit();
                return true;
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static String linkOwner(Connection connection, String uuid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT nusaid FROM player_identity_links WHERE player_uuid = ?")) {
            statement.setString(1, uuid);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getString(1) : null;
            }
        }
    }

    private static boolean identityExists(Connection connection, String nusaid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM player_identity WHERE nusaid = ?")) {
            statement.setString(1, nusaid);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private static String insertIdentity(Connection connection, String candidate, String name, Instant at)
            throws SQLException {
        String display = name == null ? "unknown" : name;
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO player_identity (nusaid, display_name, first_seen, last_seen) VALUES (?, ?, ?, ?)")) {
            statement.setString(1, candidate);
            statement.setString(2, display);
            statement.setString(3, at.toString());
            statement.setString(4, at.toString());
            statement.executeUpdate();
        }
        return candidate;
    }

    private static void touchExisting(Connection connection, String nusaid, String name, Instant at)
            throws SQLException {
        boolean rename = name != null;
        try (PreparedStatement statement = connection.prepareStatement(rename
                ? "UPDATE player_identity SET display_name = ?, last_seen = ? WHERE nusaid = ?"
                : "UPDATE player_identity SET last_seen = ? WHERE nusaid = ?")) {
            int index = 1;
            if (rename) statement.setString(index++, name);
            statement.setString(index++, at.toString());
            statement.setString(index, nusaid);
            statement.executeUpdate();
        }
    }

    private static void attach(Connection connection, String nusaid, String uuid, Instant at) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO player_identity_links (nusaid, player_uuid, linked_at, last_seen)"
                        + " VALUES (?, ?, ?, ?)")) {
            statement.setString(1, nusaid);
            statement.setString(2, uuid);
            statement.setString(3, at.toString());
            statement.setString(4, at.toString());
            statement.executeUpdate();
        }
    }

    private static void detach(Connection connection, String nusaid, String uuid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM player_identity_links WHERE nusaid = ? AND player_uuid = ?")) {
            statement.setString(1, nusaid);
            statement.setString(2, uuid);
            statement.executeUpdate();
        }
    }

    private static void touchLink(Connection connection, String nusaid, String uuid, Instant at) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE player_identity_links SET last_seen = ? WHERE nusaid = ? AND player_uuid = ?")) {
            statement.setString(1, at.toString());
            statement.setString(2, nusaid);
            statement.setString(3, uuid);
            statement.executeUpdate();
        }
    }

    private static void recordName(Connection connection, String nusaid, String name, Instant at)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO player_identity_names (nusaid, name_key, first_seen, last_seen) VALUES (?, ?, ?, ?)"
                        + " ON CONFLICT(nusaid, name_key) DO UPDATE SET last_seen = excluded.last_seen")) {
            statement.setString(1, nusaid);
            statement.setString(2, name.toLowerCase(java.util.Locale.ROOT));
            statement.setString(3, at.toString());
            statement.setString(4, at.toString());
            statement.executeUpdate();
        }
    }

    private static Optional<PlayerIdentity> read(Connection connection, String nusaid) throws SQLException {
        String display;
        Instant firstSeen;
        Instant lastSeen;
        Instant revokedAt;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT display_name, first_seen, last_seen, revoked_at FROM player_identity WHERE nusaid = ?")) {
            statement.setString(1, nusaid);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) return Optional.empty();
                display = row.getString(1);
                firstSeen = Instant.parse(row.getString(2));
                lastSeen = Instant.parse(row.getString(3));
                String revoked = row.getString(4);
                revokedAt = revoked == null ? null : Instant.parse(revoked);
            }
        }
        List<String> names = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT name_key FROM player_identity_names WHERE nusaid = ? ORDER BY last_seen DESC")) {
            statement.setString(1, nusaid);
            try (ResultSet row = statement.executeQuery()) {
                while (row.next()) names.add(row.getString(1));
            }
        }
        Map<UUID, PlayerIdentity.Link> links = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT player_uuid, linked_at, last_seen FROM player_identity_links WHERE nusaid = ?"
                        + " ORDER BY last_seen DESC")) {
            statement.setString(1, nusaid);
            try (ResultSet row = statement.executeQuery()) {
                while (row.next()) {
                    String uuid = row.getString(1);
                    if (UNKNOWN_UUID.equals(uuid)) continue;
                    UUID parsed;
                    try {
                        parsed = UUID.fromString(uuid);
                    } catch (IllegalArgumentException notAUuid) {
                        // A hand-edited row must not take the whole identity offline.
                        LoggerFactory.getLogger("nusacore").warn(
                                "Identity {} carries a link that is not a UUID: {}", nusaid, uuid);
                        continue;
                    }
                    links.put(parsed, new PlayerIdentity.Link(parsed, Instant.parse(row.getString(2)),
                            Instant.parse(row.getString(3))));
                }
            }
        }
        return Optional.of(new PlayerIdentity(nusaid, display, firstSeen, lastSeen, revokedAt, names,
                new ArrayList<>(links.values())));
    }

    private Connection connection() throws SQLException {
        SQLiteDataSource current = source;
        if (current == null) throw new SQLException("identity storage is not open");
        return current.getConnection();
    }

    private <T> CompletableFuture<T> submit(SqlCall<T> call) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (closed.get()) {
            future.completeExceptionally(new IllegalStateException("identity storage is closed"));
            return future;
        }
        try {
            executor.execute(() -> {
                if (closed.get()) {
                    future.completeExceptionally(new IllegalStateException("identity storage is closed"));
                    return;
                }
                try {
                    future.complete(call.run());
                } catch (Throwable failure) {
                    future.completeExceptionally(failure);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            future.completeExceptionally(rejected);
        }
        return future;
    }

    @FunctionalInterface
    private interface SqlCall<T> {
        T run() throws SQLException;
    }
}
