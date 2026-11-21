package com.dave.nusacore.core.storage.sqlite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.*;

class CurrencySchemaTest {
    @TempDir
    Path directory;

    @Test
    void applyingTheSchemaRecordsTheCurrentVersion() throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(directory.resolve("currency.db")).getConnection()) {
            CurrencySchema.apply(connection);
            assertEquals(CurrencySchema.CURRENT_VERSION, CurrencySchema.readVersion(connection));
        }
    }

    @Test
    void applyingTwiceIsANoOp() throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(directory.resolve("currency.db")).getConnection()) {
            CurrencySchema.apply(connection);
            CurrencySchema.apply(connection);
            assertEquals(CurrencySchema.CURRENT_VERSION, CurrencySchema.readVersion(connection));
        }
    }

    @Test
    void futureSchemaIsRefused() throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(directory.resolve("currency.db")).getConnection()) {
            try (var statement = connection.createStatement()) {
                statement.execute("PRAGMA user_version = " + (CurrencySchema.CURRENT_VERSION + 1));
            }
            var failure = assertThrows(java.sql.SQLException.class, () -> CurrencySchema.apply(connection));
            assertTrue(failure.getMessage().contains("newer"));
        }
    }

    @Test
    void currencyNumericFieldsRejectFractionalValues() throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(directory.resolve("strict-integers.db"))
                .getConnection()) {
            CurrencySchema.apply(connection);
            try (var statement = connection.createStatement()) {
                assertThrows(java.sql.SQLException.class,
                        () -> statement.executeUpdate("INSERT INTO currency_wallets(player_uuid, balance)"
                                + " VALUES('11111111-2222-3333-4444-555555555555', 1.5)"));
                statement.executeUpdate("INSERT INTO currency_wallets(player_uuid, balance)"
                        + " VALUES('11111111-2222-3333-4444-555555555555', 10)");
                assertThrows(java.sql.SQLException.class,
                        () -> statement.executeUpdate("INSERT INTO currency_transactions"
                                + "(operation_id, player_uuid, delta, balance_before, balance_after, reason, occurred_at)"
                                + " VALUES('aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',"
                                + " '11111111-2222-3333-4444-555555555555', 1.5, 0, 1, 'ADMIN_GRANT',"
                                + " '2026-01-02T03:04:05Z')"));
                assertThrows(java.sql.SQLException.class,
                        () -> statement.executeUpdate("INSERT INTO currency_transactions"
                                + "(operation_id, player_uuid, delta, balance_before, balance_after, reason, occurred_at)"
                                + " VALUES('bbbbbbbb-bbbb-cccc-dddd-eeeeeeeeeeee',"
                                + " '11111111-2222-3333-4444-555555555555', 1, 0.5, 1, 'ADMIN_GRANT',"
                                + " '2026-01-02T03:04:05Z')"));
                assertThrows(java.sql.SQLException.class,
                        () -> statement.executeUpdate("INSERT INTO currency_transactions"
                                + "(operation_id, player_uuid, delta, balance_before, balance_after, reason, occurred_at)"
                                + " VALUES('cccccccc-bbbb-cccc-dddd-eeeeeeeeeeee',"
                                + " '11111111-2222-3333-4444-555555555555', 1, 0, 1.5, 'ADMIN_GRANT',"
                                + " '2026-01-02T03:04:05Z')"));
            }
        }
    }
}
