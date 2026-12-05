package com.example.salaryadvance.support;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;

/** Observes InnoDB lock waits, so concurrency tests can wait for a known interleaving instead of sleeping. */
public final class MySqlLocks {

    private MySqlLocks() {
    }

    public static void awaitLockWaits(int expected, Duration timeout) throws SQLException, InterruptedException {
        awaitLockWaits(expected, timeout, () -> { });
    }

    /** Like {@link #awaitLockWaits(int, Duration)}, calling {@code failFast} each poll (e.g. to detect early completion). */
    public static void awaitLockWaits(int expected, Duration timeout, Runnable failFast)
            throws SQLException, InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        try (Connection root = AbstractMySqlIntegrationTest.rootConnection();
                Statement statement = root.createStatement()) {
            while (true) {
                int waiting;
                try (ResultSet rs = statement.executeQuery(
                        // performance_schema, not information_schema.innodb_trx: the latter is served from a cache
                        // that is only refreshed when not read for ~0.1s, so tight polling keeps it stale.
                        "SELECT COUNT(DISTINCT REQUESTING_ENGINE_TRANSACTION_ID) FROM performance_schema.data_lock_waits")) {
                    rs.next();
                    waiting = rs.getInt(1);
                }
                if (waiting >= expected) {
                    return;
                }
                failFast.run();
                if (Instant.now().isAfter(deadline)) {
                    throw new AssertionError(
                            "Expected " + expected + " InnoDB lock waits, saw " + waiting + System.lineSeparator()
                                    + snapshot(root));
                }
                Thread.sleep(50);
            }
        }
    }

    private static String snapshot(Connection root) throws SQLException {
        String nl = System.lineSeparator();
        StringBuilder out = new StringBuilder("innodb_trx:");
        try (Statement st = root.createStatement();
                ResultSet rs = st.executeQuery(
                        "SELECT trx_mysql_thread_id, trx_state, trx_query FROM information_schema.innodb_trx")) {
            while (rs.next()) {
                out.append(nl).append("  thread ").append(rs.getLong(1)).append(' ').append(rs.getString(2))
                        .append(" | ").append(rs.getString(3));
            }
        }
        out.append(nl).append("processlist:");
        try (Statement st = root.createStatement(); ResultSet rs = st.executeQuery("SHOW FULL PROCESSLIST")) {
            while (rs.next()) {
                out.append(nl).append("  ").append(rs.getLong("Id")).append(' ').append(rs.getString("Command"))
                        .append(' ').append(rs.getString("State")).append(" | ").append(rs.getString("Info"));
            }
        }
        return out.toString();
    }
}
