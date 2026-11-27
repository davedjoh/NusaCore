package com.dave.nusacore.core.storage.sqlite;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Reads the {@code currency_transactions} row a writer just inserted.
 *
 * <p>The id is what tells two wallet commits apart: SQLite serializes writers, so the ledger hands them out in the
 * order the database committed them. A caller must read it on the connection that inserted it and before that
 * transaction ends.
 */
final class LedgerIds {
    private LedgerIds() { }

    static long lastInserted(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT last_insert_rowid()")) {
            if (!result.next()) throw new SQLException("could not read the ledger row id");
            return result.getLong(1);
        }
    }
}
