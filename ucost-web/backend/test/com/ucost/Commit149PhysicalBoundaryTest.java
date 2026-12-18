package com.ucost;

import java.sql.*;
import java.lang.reflect.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class Commit149PhysicalBoundaryTest {
    ReplicatedTransactionTest f;

    @BeforeEach
    void setup() throws Exception {
        f = new ReplicatedTransactionTest();
        f.setup();
    }

    @AfterEach
    void stop() {
        f.stop();
    }

    SQLException exact() {
        return new SQLException(Commit149Evidence.SERVER_MESSAGE, "HY000", 1180);
    }

    Connection injected(boolean commit) throws Exception {
        Connection base = f.adapted();
        return (Connection)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class[] {Connection.class},
                        (p, m, a) -> {
                            if (commit && m.getName().equals("commit")) {
                                base.rollback();
                                throw exact();
                            }
                            try {
                                Object value = m.invoke(base, a);
                                if (!commit
                                        && m.getName().equals("createStatement")
                                        && value instanceof Statement statement)
                                    return Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Statement.class},
                                            (x, n, b) -> {
                                                if (n.getName().equals("executeQuery")
                                                        && b[0].equals(
                                                                "SELECT @@global.gtid_executed"))
                                                    throw exact();
                                                try {
                                                    return n.invoke(statement, b);
                                                } catch (InvocationTargetException e) {
                                                    throw e.getCause();
                                                }
                                            });
                                return value;
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
    }

    @Test
    void precisePhysicalCommitRollbackIsTypedAndNoReceiptConfirmed() throws Exception {
        try (Connection c =
                ReplicatedTransaction.open(injected(true), f.authority, f.TOKEN, f.MIGRATION)) {
            c.prepareStatement("INSERT INTO users VALUES(1,'synthetic')").executeUpdate();
            ProvenRollback known = assertThrows(ProvenRollback.class, c::commit);
            assertEquals("PHYSICAL_COMMIT", known.stage);
            assertEquals(1180, known.getErrorCode());
            assertTrue(ProvenRollback.retry(known, 0, System.nanoTime(), false));
        }
        assertEquals(0, f.count("SELECT COUNT(*) FROM users"));
        assertEquals(0, f.confirmations.get());
    }

    @Test
    void identicalPostCommitErrorIsNotTypedOrRetried() throws Exception {
        try (Connection c =
                ReplicatedTransaction.open(injected(false), f.authority, f.TOKEN, f.MIGRATION)) {
            c.prepareStatement("INSERT INTO users VALUES(1,'synthetic')").executeUpdate();
            SQLException failure = assertThrows(SQLException.class, c::commit);
            assertFalse(failure instanceof ProvenRollback);
            assertEquals(1180, failure.getErrorCode());
        }
        assertEquals(1, f.count("SELECT COUNT(*) FROM users"));
    }
}
