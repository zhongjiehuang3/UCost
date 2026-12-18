package com.ucost;

import java.sql.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SingleDatabasePoolTest {
    private static long session(Connection c) throws SQLException {
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT SESSION_ID()")) {
            assertTrue(r.next());
            return r.getLong(1);
        }
    }

    @Test
    void reusesCleanSessionAndRollsBackUncommittedChanges() throws Exception {
        try (SingleDatabasePool pool =
                new SingleDatabasePool(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")) {
            long first;
            try (Connection c = pool.open();
                    Statement s = c.createStatement()) {
                assertFalse(c.getAutoCommit());
                first = session(c);
                s.execute("CREATE TABLE T(ID INT)");
                c.commit();
                c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
                s.execute("INSERT INTO T VALUES(1)");
            }
            try (Connection c = pool.open();
                    Statement s = c.createStatement();
                    ResultSet r = s.executeQuery("SELECT COUNT(*) FROM T")) {
                assertEquals(first, session(c));
                assertTrue(r.next());
                assertEquals(0, r.getInt(1));
                assertFalse(c.getAutoCommit());
                assertEquals(Connection.TRANSACTION_READ_COMMITTED, c.getTransactionIsolation());
            }
        }
    }

    @Test
    void boundedAcquisitionAndExplicitDiscard() throws Exception {
        try (SingleDatabasePool pool =
                new SingleDatabasePool(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")) {
            try (Connection a = pool.open();
                    Connection b = pool.open();
                    Connection c = pool.open();
                    Connection d = pool.open()) {
                long start = System.nanoTime();
                assertThrows(SQLException.class, pool::open);
                long elapsed = (System.nanoTime() - start) / 1_000_000;
                assertTrue(elapsed >= 350 && elapsed < 3000);
            }
            long old;
            try (Connection c = pool.open()) {
                old = session(c);
                pool.discard(c);
            }
            try (Connection c = pool.open()) {
                assertNotEquals(old, session(c));
            }
        }
    }
}
