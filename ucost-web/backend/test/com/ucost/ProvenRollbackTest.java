package com.ucost;

import java.sql.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class ProvenRollbackTest {
    AtomicSavePreflightTest f;

    @BeforeEach
    void setup() throws Exception {
        f = new AtomicSavePreflightTest();
        f.setup();
    }

    @AfterEach
    void stop() {
        f.stop();
    }

    ProvenRollback known() {
        return (ProvenRollback)
                ProvenRollback.classify(
                        new SQLException("secret sql/payload", "40000", 3101), "PHYSICAL_COMMIT");
    }

    Connection failCommit(Connection c, SQLException failure, boolean closeFails) {
        return (Connection)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class[] {Connection.class},
                        (p, m, a) -> {
                            if (m.getName().equals("commit")) {
                                c.rollback();
                                throw failure;
                            }
                            if (m.getName().equals("close") && closeFails) {
                                c.close();
                                throw new SQLException("private close detail", "08006");
                            }
                            try {
                                return m.invoke(c, a);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
    }

    @Test
    void exactPairsOnlyAndNoChainedOrSuppressedAmbiguity() {
        assertInstanceOf(
                ProvenRollback.class,
                ProvenRollback.classify(new SQLException("x", "40001", 1213), "STATEMENT_SQL"));
        for (SQLException e :
                List.of(
                        new SQLException("x", "08007", 3101),
                        new SQLException("x", "40001", 3101),
                        new SQLException("x", "40000", 1213),
                        new SQLException("x", "40001", 1205),
                        new SQLTransactionRollbackException("x", "40000", 0)))
            assertSame(e, ProvenRollback.classify(e, "PHYSICAL_COMMIT"));
        SQLException chain = new SQLException("x", "40000", 3101);
        chain.setNextException(new SQLException("x", "08007"));
        assertSame(chain, ProvenRollback.classify(chain, "PHYSICAL_COMMIT"));
        SQLException suppressed = new SQLException("x", "40000", 3101);
        suppressed.addSuppressed(new SQLException("x"));
        assertSame(suppressed, ProvenRollback.classify(suppressed, "PHYSICAL_COMMIT"));
    }

    @Test
    void saveReopensWholeTransactionKeepsOriginalIdAndRevision() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            Connection c = f.fixture.open();
                            return opens.incrementAndGet() == 1 ? failCommit(c, known(), false) : c;
                        });
        String id = UUID.randomUUID().toString();
        assertEquals(200, f.fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(2, opens.get());
        assertEquals(1, f.count("ucost_operations"));
        assertEquals(1, f.count("snapshots"));
        assertEquals(200, f.fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(1, f.count("ucost_operations"));
    }

    @Test
    void repeatedKnownRollbackIsBoundedAndStructured() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            opens.incrementAndGet();
                            return failCommit(f.fixture.open(), known(), false);
                        });
        String id = UUID.randomUUID().toString();
        HttpFixture.Response r = f.fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD);
        assertEquals(503, r.status);
        assertEquals(2, opens.get());
        assertEquals("ROLLED_BACK", r.json().path("operationState").asText());
        assertEquals(id, r.json().path("operationId").asText());
        assertEquals(0, f.count("ucost_operations"));
    }

    @Test
    void suppressedCloseOrRollbackAndCommittedResponseNeverRetry() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            opens.incrementAndGet();
                            return failCommit(f.fixture.open(), known(), true);
                        });
        assertEquals(503, f.fixture.save(api, 1, 0).status);
        assertEquals(1, opens.get());
        ProvenRollback k = known();
        k.addSuppressed(new SQLException("rollback failed", "08006"));
        assertFalse(ProvenRollback.retry(k, 0, System.nanoTime(), false));
        assertFalse(ProvenRollback.retry(known(), 0, System.nanoTime(), true));
        assertFalse(ProvenRollback.retry(known(), 1, System.nanoTime(), false));
        assertFalse(ProvenRollback.retry(known(), 0, System.nanoTime() - 6_000_000_000L, false));
    }

    @Test
    void unknownPostCommitCannotRetryOrClaimRollback() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            opens.incrementAndGet();
                            Connection c = f.fixture.open();
                            return (Connection)
                                    Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Connection.class},
                                            (p, m, a) -> {
                                                if (m.getName().equals("commit")) {
                                                    c.commit();
                                                    throw new SQLException(
                                                            "confirm unavailable", "08007");
                                                }
                                                try {
                                                    return m.invoke(c, a);
                                                } catch (InvocationTargetException e) {
                                                    throw e.getCause();
                                                }
                                            });
                        });
        String id = UUID.randomUUID().toString();
        var r = f.fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD);
        assertEquals(503, r.status);
        assertEquals(1, opens.get());
        assertFalse(r.json().has("operationState"));
        assertEquals(1, f.count("ucost_operations"));
    }

    @Test
    void freshAttemptRechecksDatabaseGeneration() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            Connection c = f.fixture.open();
                            if (opens.incrementAndGet() == 1) return failCommit(c, known(), false);
                            try (Connection other = f.fixture.open()) {
                                other.createStatement()
                                        .executeUpdate(
                                                "UPDATE users SET session_version=2 WHERE id=1");
                            }
                            return c;
                        });
        assertEquals(401, f.fixture.save(api, 1, 0).status);
        assertEquals(2, opens.get());
        assertEquals(0, f.count("ucost_operations"));
    }

    @Test
    void getDataRetriesOnlyTheDataTransaction() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            Connection c = f.fixture.open();
                            return opens.incrementAndGet() == 1 ? failCommit(c, known(), false) : c;
                        });
        HttpFixture.Response r = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/data", new HttpFixture.Session(1)).value, r.value);
        assertEquals(200, r.status);
        assertEquals(2, opens.get());
        assertEquals(0, r.json().path("revision").asInt());
    }

    @Test
    void alreadyCommittedResponseIsNotRetriedOrOverwritten() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                f.api(
                        () -> {
                            opens.incrementAndGet();
                            return failCommit(f.fixture.open(), known(), false);
                        });
        HttpFixture.Response response = new HttpFixture.Response();
        response.body.write("already-written".getBytes());
        var wrapped =
                (jakarta.servlet.http.HttpServletResponse)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class[] {jakarta.servlet.http.HttpServletResponse.class},
                                (p, m, a) -> {
                                    if (m.getName().equals("isCommitted")) return true;
                                    try {
                                        return m.invoke(response.value, a);
                                    } catch (InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        api.doPost(
                f.fixture.command(1, 0, UUID.randomUUID().toString(), TransactionTest.PAYLOAD)
                        .value,
                wrapped);
        assertEquals(1, opens.get());
        assertEquals("already-written", response.body.toString());
    }

    @Test
    void changedServletSessionPreventsSecondAttempt() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        HttpFixture.Request request =
                f.fixture.command(1, 0, UUID.randomUUID().toString(), TransactionTest.PAYLOAD);
        ApiServlet api =
                f.api(
                        () -> {
                            opens.incrementAndGet();
                            Connection c = f.fixture.open();
                            return (Connection)
                                    Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Connection.class},
                                            (p, m, a) -> {
                                                if (m.getName().equals("commit")) {
                                                    c.rollback();
                                                    request.session.attributes.put(
                                                            "generation",
                                                            UUID.randomUUID().toString());
                                                    throw known();
                                                }
                                                try {
                                                    return m.invoke(c, a);
                                                } catch (InvocationTargetException e) {
                                                    throw e.getCause();
                                                }
                                            });
                        });
        HttpFixture.Response response = new HttpFixture.Response();
        api.doPost(request.value, response.value);
        assertEquals(401, response.status);
        assertEquals(1, opens.get());
        assertEquals(0, f.count("ucost_operations"));
    }

    @Test
    void diagnosticsContainOnlySanitizedCodeAndStage() {
        assertEquals(
                "UCost transaction retry: sqlState=40000 vendorCode=3101 stage=PHYSICAL_COMMIT attempt=1",
                ApiServlet.retrySummary(known()));
        ReplicatedTransaction.failure(new SQLException(), "PHYSICAL_COMMIT");
        ReplicatedTransaction.startDataAttempt();
        assertEquals("UNCLASSIFIED", ReplicatedTransaction.failureStage());
        String summary = ApiServlet.failureSummary(known());
        assertTrue(summary.contains("sqlState=40000 vendorCode=3101 stage=PHYSICAL_COMMIT"));
        assertFalse(summary.contains("secret"));
        assertTrue(
                ApiServlet.failureSummary(
                                new SQLException("sensitive user payload", "DROP TABLE user", 3101))
                        .contains("sqlState=UNKNOWN"));
        assertFalse(
                ApiServlet.failureSummary(new SQLException("secret sql", "08007"))
                        .contains("secret"));
    }

    @Test
    void concurrentAdvanceBetweenAttemptsRetainsOriginalExpectedRevision() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        String original = UUID.randomUUID().toString();
        String competitor = UUID.randomUUID().toString();
        String newer =
                TransactionTest.PAYLOAD.replace(
                        "\"products\":[]",
                        "\"products\":[{\"id\":\"winner\",\"productRef\":\"00000000-0000-4000-8000-000000000003\"}]");
        ApiServlet api =
                f.api(
                        () -> {
                            Connection c = f.fixture.open();
                            if (opens.incrementAndGet() > 1) return c;
                            return (Connection)
                                    Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Connection.class},
                                            (p, m, a) -> {
                                                if (m.getName().equals("commit")) {
                                                    c.rollback();
                                                    assertEquals(
                                                            200,
                                                            f.fixture.save(
                                                                            f.api(f.fixture::open),
                                                                            1,
                                                                            0,
                                                                            competitor,
                                                                            newer)
                                                                    .status);
                                                    throw known();
                                                }
                                                try {
                                                    return m.invoke(c, a);
                                                } catch (InvocationTargetException e) {
                                                    throw e.getCause();
                                                }
                                            });
                        });
        assertEquals(409, f.fixture.save(api, 1, 0, original, TransactionTest.PAYLOAD).status);
        assertEquals(2, opens.get());
        assertEquals(1, f.count("ucost_operations"));
        try (Connection c = f.fixture.open();
                ResultSet r =
                        c.createStatement()
                                .executeQuery(
                                        "SELECT revision,payload FROM snapshots WHERE user_id=1")) {
            assertTrue(r.next());
            assertEquals(1, r.getLong(1));
            assertTrue(r.getString(2).contains("winner"));
        }
        try (Connection c = f.fixture.open();
                PreparedStatement q =
                        c.prepareStatement(
                                "SELECT COUNT(*) FROM ucost_operations WHERE operation_id=?")) {
            q.setString(1, original);
            try (ResultSet r = q.executeQuery()) {
                r.next();
                assertEquals(0, r.getInt(1));
            }
        }
    }
}
