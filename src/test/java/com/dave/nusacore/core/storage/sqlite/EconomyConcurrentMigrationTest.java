package com.dave.nusacore.core.storage.sqlite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The economy modules opening one fresh database at the same time.
 *
 * <p>This is the shape a brand-new world has: five modules, five threads, one empty file. Before the fix each module
 * read its schema version before taking any lock, so several saw version 0 and all ran the same {@code CREATE TABLE};
 * the losers failed with "table already exists" and their module stayed offline for the whole session.
 *
 * <p>The test is worth keeping because the failure only appears on an empty database. Every test that opens an
 * already-migrated file passes either way, which is why it reached a live server.
 */
class EconomyConcurrentMigrationTest {

    private static final int ROUNDS = 8;

    @Test
    void everyModuleMigratesAnEmptyDatabaseWhenTheyStartTogether(@TempDir Path directory) throws Exception {
        for (int i = 0; i < ROUNDS; i++) {
            int round = i;
            Path database = directory.resolve("round-" + round + ".db");
            List<Throwable> failures = migrateInParallel(database);
            assertTrue(failures.isEmpty(),
                    () -> "round " + round + " failed: " + failures);
            assertAllModulesAreCurrent(database);
        }
    }

    private static List<Throwable> migrateInParallel(Path database) throws Exception {
        List<Runnable> work = List.of(
                () -> migrate(database, CurrencySchema::apply),
                () -> migrate(database, GuildSchema::apply),
                () -> migrate(database, QuestSchema::apply),
                () -> migrate(database, ShopSchema::apply),
                () -> migrate(database, TaxSchema::apply));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(work.size(), runnable -> {
            Thread thread = new Thread(runnable, "migration-test");
            thread.setDaemon(true);
            return thread;
        });
        List<Throwable> failures = new ArrayList<>();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (Runnable task : work) {
                futures.add(pool.submit(() -> {
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        task.run();
                    } catch (Throwable failure) {
                        synchronized (failures) {
                            failures.add(failure);
                        }
                    }
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        return failures;
    }

    private interface Migration {
        void apply(Connection connection) throws Exception;
    }

    private static void migrate(Path database, Migration migration) {
        try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
            migration.apply(connection);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void assertAllModulesAreCurrent(Path database) throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
            assertEquals(CurrencySchema.CURRENT_VERSION, CurrencySchema.readVersion(connection),
                    "the wallet and ledger must be at the current version");
            assertEquals(GuildSchema.CURRENT_VERSION, GuildSchema.readVersion(connection), "guilds");
            assertEquals(QuestSchema.CURRENT_VERSION, QuestSchema.readVersion(connection), "quests");
            assertEquals(ShopSchema.CURRENT_VERSION, ShopSchema.readVersion(connection), "shop");
            assertEquals(TaxSchema.CURRENT_VERSION, TaxSchema.readVersion(connection), "tax");
        }
    }
}
