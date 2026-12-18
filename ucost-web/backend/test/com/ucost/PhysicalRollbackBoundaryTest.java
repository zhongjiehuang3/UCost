package com.ucost;

import java.sql.*;
import java.lang.reflect.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class PhysicalRollbackBoundaryTest {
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

    Connection inject(Connection base, String stage) {
        return (Connection)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class[] {Connection.class},
                        (p, m, a) -> {
                            if (stage.equals("commit") && m.getName().equals("commit")) {
                                base.rollback();
                                throw new SQLException("secret physical sql", "40000", 3101);
                            }
                            try {
                                Object result = m.invoke(base, a);
                                if (result instanceof PreparedStatement statement
                                        && stage.equals("statement")
                                        && ((String) a[0]).contains("INSERT INTO users"))
                                    return Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {PreparedStatement.class},
                                            (x, n, b) -> {
                                                if (n.getName().equals("executeUpdate")) {
                                                    base.rollback();
                                                    throw new SQLException("secret", "40001", 1213);
                                                }
                                                try {
                                                    return n.invoke(statement, b);
                                                } catch (InvocationTargetException e) {
                                                    throw e.getCause();
                                                }
                                            });
                                if (result instanceof Statement statement
                                        && m.getName().equals("createStatement")
                                        && stage.equals("gtid"))
                                    return Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Statement.class},
                                            (x, n, b) -> {
                                                if (n.getName().equals("executeQuery")
                                                        && b[0].equals(
                                                                "SELECT @@global.gtid_executed"))
                                                    throw new SQLException(
                                                            "aftercommit", "40000", 3101);
                                                try {
                                                    return n.invoke(statement, b);
                                                } catch (InvocationTargetException e) {
                                                    throw e.getCause();
                                                }
                                            });
                                return result;
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
    }

    @Test
    void physicalCommitRollbackFreshOpenAcquiresAndConfirmsNewPermit() throws Exception {
        try (Connection c =
                ReplicatedTransaction.open(
                        inject(f.adapted(), "commit"), f.authority, f.TOKEN, f.MIGRATION)) {
            c.prepareStatement("INSERT INTO users VALUES(1,'x')").executeUpdate();
            ProvenRollback e = assertThrows(ProvenRollback.class, c::commit);
            assertEquals("PHYSICAL_COMMIT", e.stage);
            c.rollback();
        }
        try (Connection c = f.guarded()) {
            c.prepareStatement("INSERT INTO users VALUES(1,'x')").executeUpdate();
            c.commit();
        }
        assertEquals(4, f.authorityReads.get());
        assertEquals(1, f.confirmations.get());
        assertEquals(1, f.count("SELECT COUNT(*) FROM users"));
    }

    @Test
    void onlyPhysicalStatementWholeRollbackGetsTyped() throws Exception {
        try (Connection c =
                ReplicatedTransaction.open(
                        inject(f.adapted(), "statement"), f.authority, f.TOKEN, f.MIGRATION)) {
            ProvenRollback e =
                    assertThrows(
                            ProvenRollback.class,
                            () ->
                                    c.prepareStatement("INSERT INTO users VALUES(1,'x')")
                                            .executeUpdate());
            assertEquals("STATEMENT_SQL", e.stage);
        }
        assertEquals(0, f.count("SELECT COUNT(*) FROM users"));
        assertEquals(0, f.confirmations.get());
    }

    @Test
    void postCommitGtidFailureWithSameNumbersStillNotTyped() throws Exception {
        try (Connection c =
                ReplicatedTransaction.open(
                        inject(f.adapted(), "gtid"), f.authority, f.TOKEN, f.MIGRATION)) {
            c.prepareStatement("INSERT INTO users VALUES(1,'x')").executeUpdate();
            SQLException e = assertThrows(SQLException.class, c::commit);
            assertFalse(e instanceof ProvenRollback);
            assertEquals(3101, e.getErrorCode());
        }
        assertEquals(1, f.count("SELECT COUNT(*) FROM users"));
    }

    @Test
    void permitAndConfirmFailureStayUnknown() throws Exception {
        try (Connection c = f.guarded()) {
            f.authorityAvailable.set(false);
            SQLException e = assertThrows(SQLException.class, c::commit);
            assertEquals("08007", e.getSQLState());
            assertFalse(e instanceof ProvenRollback);
        }
        f.authorityAvailable.set(true);
        f.confirmAvailable.set(false);
        try (Connection c = f.guarded()) {
            c.prepareStatement("INSERT INTO users VALUES(1,'x')").executeUpdate();
            SQLException e = assertThrows(SQLException.class, c::commit);
            assertEquals("08007", e.getSQLState());
            assertFalse(e instanceof ProvenRollback);
        }
        assertEquals(1, f.count("SELECT COUNT(*) FROM users"));
    }
}
