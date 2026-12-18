package com.ucost;

import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.*;
import java.net.URI;
import java.net.InetSocketAddress;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real H2 transactions; MySQL variables/GTID/authority are explicit synthetic test adapters. */
class ReplicatedTransactionTest {
    static final String MYSQL = "11111111-1111-4111-8111-111111111111",
            MIGRATION = "22222222-2222-4222-8222-222222222222",
            TOKEN = "test-only-replicated-transaction-authority-at-least32";
    String jdbc;
    HttpServer server;
    URI authority;
    final AtomicReference<String> view = new AtomicReference<>("synthetic-view-1");
    final AtomicBoolean confirmAvailable = new AtomicBoolean(true);
    final AtomicInteger confirmations = new AtomicInteger();
    final AtomicInteger authorityReads = new AtomicInteger();
    final AtomicBoolean authorityAvailable = new AtomicBoolean(true);
    final List<String> unsafeDriverTouches = Collections.synchronizedList(new ArrayList<>());
    static final List<String> BLOCKED_SQL =
            List.of(
                    "CREATE TABLE escaped(id INT)",
                    "SET autocommit=1",
                    "COMMIT",
                    "ROLLBACK",
                    "XA START 'x'",
                    "SELECT 1; COMMIT",
                    "/* comment */ SELECT 1",
                    "SELECT /* comment */ 1",
                    "SELECT GET_LOCK('test',1)",
                    "SELECT @session_value:=1");

    @BeforeEach
    void setup() throws Exception {
        jdbc =
                "jdbc:h2:mem:guard_"
                        + UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000";
        try (Connection c = raw();
                Statement s = c.createStatement()) {
            for (String table :
                    List.of("users", "snapshots", "ucost_operations", "ucost_auth_operations"))
                s.execute("CREATE TABLE " + table + "(id INT PRIMARY KEY,value_text VARCHAR(100))");
            s.execute(
                    "CREATE TABLE ucost_atomic_config(id INT PRIMARY KEY,protocol_version INT,migration_id CHAR(36))");
            s.execute("INSERT INTO ucost_atomic_config VALUES(1,1,'" + MIGRATION + "')");
            s.execute(
                    "CREATE TABLE ucost_atomic_guard(id INT PRIMARY KEY,version BIGINT NOT NULL)");
            s.execute("INSERT INTO ucost_atomic_guard VALUES(1,0)");
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/authority",
                e -> {
                    authorityReads.incrementAndGet();
                    if (!("Bearer " + TOKEN)
                            .equals(e.getRequestHeaders().getFirst("Authorization"))) {
                        e.sendResponseHeaders(403, -1);
                        e.close();
                        return;
                    }
                    if (!authorityAvailable.get()) {
                        e.sendResponseHeaders(503, -1);
                        e.close();
                        return;
                    }
                    for (var field :
                            Map.of(
                                            "MySQL-UUID",
                                            MYSQL,
                                            "View-ID",
                                            view.get(),
                                            "Epoch",
                                            "7",
                                            "Mode",
                                            "dual",
                                            "Membership",
                                            "a".repeat(64),
                                            "Permit",
                                            "b".repeat(64),
                                            "Controller-Boot-ID",
                                            "33333333-3333-4333-8333-333333333333")
                                    .entrySet())
                        e.getResponseHeaders()
                                .set("X-Four-Project-" + field.getKey(), field.getValue());
                    e.sendResponseHeaders(204, -1);
                    e.close();
                });
        server.createContext(
                "/confirm",
                e -> {
                    e.getRequestBody().readAllBytes();
                    confirmations.incrementAndGet();
                    if (confirmAvailable.get()) {
                        e.getResponseHeaders().set("X-Four-Project-Durability", "dual");
                        for (var field :
                                Map.of(
                                                "MySQL-UUID",
                                                MYSQL,
                                                "View-ID",
                                                view.get(),
                                                "Epoch",
                                                "7",
                                                "Mode",
                                                "dual",
                                                "Membership",
                                                "a".repeat(64),
                                                "Permit",
                                                "b".repeat(64),
                                                "Controller-Boot-ID",
                                                "33333333-3333-4333-8333-333333333333")
                                        .entrySet())
                            e.getResponseHeaders()
                                    .set("X-Four-Project-" + field.getKey(), field.getValue());
                    }
                    e.sendResponseHeaders(confirmAvailable.get() ? 204 : 503, -1);
                    e.close();
                });
        server.start();
        authority = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/authority");
    }

    @AfterEach
    void stop() {
        ReplicatedTransaction.clear();
        server.stop(0);
    }

    Connection raw() throws SQLException {
        return DriverManager.getConnection(jdbc, "sa", "");
    }

    Connection adapted() throws SQLException {
        Connection actual = raw();
        return (Connection)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            try {
                                if (Set.of("prepareCall", "nativeSQL", "abort")
                                        .contains(method.getName())) {
                                    unsafeDriverTouches.add(method.getName());
                                    throw new SQLException(
                                            "Unsafe connection method reached the synthetic physical adapter");
                                }
                                if (method.getName().equals("prepareStatement")
                                        && BLOCKED_SQL.contains((String) args[0])) {
                                    unsafeDriverTouches.add("prepare:" + args[0]);
                                    throw new SQLException(
                                            "Unsafe SQL reached the synthetic physical adapter");
                                }
                                if (method.getName().equals("prepareStatement")
                                        && ((String) args[0])
                                                .contains("information_schema.TABLES")) {
                                    Object[] translated = args.clone();
                                    translated[0] = "SELECT 0";
                                    return method.invoke(actual, translated);
                                }
                                Object result = method.invoke(actual, args);
                                if (method.getName().equals("createStatement")
                                        && result instanceof Statement statement)
                                    return Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class<?>[] {Statement.class},
                                            (p, m, a) -> {
                                                try {
                                                    if (a != null
                                                            && a.length > 0
                                                            && a[0] instanceof String sql) {
                                                        if (BLOCKED_SQL.contains(sql)) {
                                                            unsafeDriverTouches.add(
                                                                    m.getName() + ":" + sql);
                                                            throw new SQLException(
                                                                    "Unsafe SQL reached the synthetic physical adapter");
                                                        }
                                                        if (sql.startsWith(
                                                                "SET SESSION group_replication_consistency="))
                                                            return false;
                                                        if (sql.startsWith("SELECT @@server_uuid")
                                                                && sql.contains("@@global.log_bin"))
                                                            return statement.executeQuery(
                                                                    "SELECT '"
                                                                            + MYSQL
                                                                            + "',1,1,0,0,1,1,'ON','ON','UTC',0");
                                                        if (sql.startsWith(
                                                                "SHOW SESSION STATUS LIKE 'Ssl_cipher'"))
                                                            return statement.executeQuery(
                                                                    "SELECT 'Ssl_cipher','TLS_AES_256_GCM_SHA384'");
                                                        if (sql.startsWith("SELECT @@server_uuid"))
                                                            return statement.executeQuery(
                                                                    "SELECT '"
                                                                            + MYSQL
                                                                            + "',1,'BEFORE_AND_AFTER',1,1,'ON','ON',0,1");
                                                        if (sql.equals(
                                                                "SELECT @@global.gtid_executed"))
                                                            return statement.executeQuery(
                                                                    "SELECT '" + MYSQL + ":1-20'");
                                                    }
                                                    return m.invoke(statement, a);
                                                } catch (InvocationTargetException failed) {
                                                    throw failed.getCause();
                                                }
                                            });
                                return result;
                            } catch (InvocationTargetException failed) {
                                throw failed.getCause();
                            }
                        });
    }

    Connection guarded() throws SQLException {
        return ReplicatedTransaction.open(adapted(), authority, TOKEN, MIGRATION);
    }

    long count(String sql) throws SQLException {
        try (Connection c = raw();
                ResultSet r = c.createStatement().executeQuery(sql)) {
            r.next();
            return r.getLong(1);
        }
    }

    void blocked(org.junit.jupiter.api.function.Executable action, String label) {
        int before = unsafeDriverTouches.size();
        assertThrows(SQLException.class, action, label);
        assertEquals(
                before,
                unsafeDriverTouches.size(),
                "Guard allowed physical driver access: " + label);
    }

    @Test
    void singleDatabaseUsesOneDurableCommitAndNoReplicationController() throws Exception {
        authorityAvailable.set(false);
        ReplicatedTransaction.operation(UUID.randomUUID().toString());
        try (Connection c = ReplicatedTransaction.openSingle(adapted(), MYSQL, MIGRATION)) {
            c.createStatement().executeUpdate("INSERT INTO users VALUES(7,'single')");
            c.commit();
        }
        assertEquals(1, count("SELECT COUNT(*) FROM users"));
        assertEquals(1, count("SELECT version FROM ucost_atomic_guard"));
        assertEquals("single", ReplicatedTransaction.durability());
        assertEquals(0, authorityReads.get());
        assertEquals(0, confirmations.get());
        assertThrows(
                SQLException.class,
                () ->
                        ReplicatedTransaction.openSingle(
                                adapted(), "22222222-2222-4222-8222-222222222222", MIGRATION));
        assertEquals(1, count("SELECT version FROM ucost_atomic_guard"));
    }

    @Test
    void singleLostPostCommitConfirmationLeavesOriginalReceiptAvailable() throws Exception {
        AtomicBoolean committed = new AtomicBoolean(false);
        Connection underlying = adapted();
        Connection unstable =
                (Connection)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Connection.class},
                                (p, m, a) -> {
                                    try {
                                        Object value = m.invoke(underlying, a);
                                        if (m.getName().equals("commit")) committed.set(true);
                                        if (m.getName().equals("createStatement")
                                                && value instanceof Statement st)
                                            return Proxy.newProxyInstance(
                                                    getClass().getClassLoader(),
                                                    new Class<?>[] {Statement.class},
                                                    (sp, sm, sa) -> {
                                                        if (committed.get()
                                                                && sm.getName()
                                                                        .equals("executeQuery"))
                                                            throw new SQLException(
                                                                    "Synthetic post-commit disconnect",
                                                                    "08006");
                                                        try {
                                                            return sm.invoke(st, sa);
                                                        } catch (
                                                                InvocationTargetException failure) {
                                                            throw failure.getCause();
                                                        }
                                                    });
                                        return value;
                                    } catch (InvocationTargetException failure) {
                                        throw failure.getCause();
                                    }
                                });
        String operation = UUID.randomUUID().toString();
        ReplicatedTransaction.operation(operation);
        try (Connection c = ReplicatedTransaction.openSingle(unstable, MYSQL, MIGRATION)) {
            c.createStatement()
                    .executeUpdate(
                            "INSERT INTO ucost_operations VALUES(8,'original-committed-result')");
            assertThrows(SQLException.class, c::commit);
        }
        assertNull(ReplicatedTransaction.durability());
        assertEquals(1, count("SELECT COUNT(*) FROM ucost_operations"));
        try (Connection c = ReplicatedTransaction.openSingle(adapted(), MYSQL, MIGRATION);
                ResultSet r =
                        c.createStatement()
                                .executeQuery(
                                        "SELECT value_text FROM ucost_operations WHERE id=8")) {
            assertTrue(r.next());
            assertEquals("original-committed-result", r.getString(1));
            c.commit();
        }
        assertEquals("single", ReplicatedTransaction.durability());
        assertEquals(1, count("SELECT COUNT(*) FROM ucost_operations"));
    }

    @Test
    void nestedSingleDatabaseRequestIsRejectedBeforeBorrowingAnotherConnection() throws Exception {
        Properties p = new Properties();
        p.setProperty("db.deployment", "single-database");
        p.setProperty("db.mysqlUuid", MYSQL);
        p.setProperty("db.single.transport", "local-or-verified-ssh-tunnel");
        p.setProperty("db.single.mysqlPort", "332");
        p.setProperty("url", "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("replication.enabled", "true");
        p.setProperty("atomic.migrationId", MIGRATION);
        p.setProperty("idempotency.secret", "synthetic-idempotency-secret-with-adequate-length");
        p.setProperty("cluster.health.token", TOKEN);
        p.setProperty("db.single.pool.enabled", "true");
        ServerConfiguration config = new ServerConfiguration(p);
        try (Connection outer = ReplicatedTransaction.openSingle(adapted(), MYSQL, MIGRATION)) {
            assertTrue(ReplicatedTransaction.hasSingleSession());
            SQLException error = assertThrows(SQLException.class, config::openConnection);
            assertTrue(error.getMessage().contains("Nested"));
            assertTrue(ReplicatedTransaction.hasSingleSession());
            outer.commit();
        } finally {
            config.close();
        }
        assertFalse(ReplicatedTransaction.hasSingleSession());
    }

    @Test
    void singleHealthInsideTransactionReusesOnlyPinnedSession() throws Exception {
        Properties p = new Properties();
        p.setProperty("db.deployment", "single-database");
        p.setProperty("db.mysqlUuid", MYSQL);
        p.setProperty("db.single.transport", "local-or-verified-ssh-tunnel");
        p.setProperty("db.single.mysqlPort", "332");
        p.setProperty("url", "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("replication.enabled", "true");
        p.setProperty("atomic.migrationId", MIGRATION);
        p.setProperty("idempotency.secret", "synthetic-idempotency-secret-with-adequate-length");
        p.setProperty("cluster.health.token", TOKEN);
        p.setProperty("cluster.health.required", "true");
        p.setProperty("cluster.health.url", "http://127.0.0.1:1/old");
        ServerConfiguration config = new ServerConfiguration(p);
        try (Connection c = ReplicatedTransaction.openSingle(adapted(), MYSQL, MIGRATION)) {
            assertTrue(ReplicatedTransaction.hasSingleSession());
            assertTrue(ClusterHealth.ready(config));
            c.commit();
            assertTrue(ClusterHealth.ready(config));
        }
        assertFalse(ReplicatedTransaction.hasSingleSession());
        assertFalse(ClusterHealth.ready(config));
        assertEquals(0, authorityReads.get());
    }

    @Test
    void singleModeNeverUsesOldGroupReplicationOnlyRollbackEvidence() throws Exception {
        for (SQLException physicalFailure :
                List.of(
                        new SQLException(Commit149Evidence.SERVER_MESSAGE, "HY000", 1180),
                        new SQLException("synthetic replication certification", "40000", 3101),
                        new SQLException("synthetic transport loss", "08006", 0),
                        new SQLException("synthetic deadlock", "40001", 1213))) {
            Connection underlying = adapted();
            Connection inject =
                    (Connection)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {Connection.class},
                                    (p, m, a) -> {
                                        if (m.getName().equals("commit")) throw physicalFailure;
                                        try {
                                            return m.invoke(underlying, a);
                                        } catch (InvocationTargetException failure) {
                                            throw failure.getCause();
                                        }
                                    });
            try (Connection c = ReplicatedTransaction.openSingle(inject, MYSQL, MIGRATION)) {
                SQLException failure = assertThrows(SQLException.class, c::commit);
                assertEquals(
                        physicalFailure.getErrorCode() == 1213, failure instanceof ProvenRollback);
            }
            assertNull(ReplicatedTransaction.durability());
        }
    }

    @Test
    void eachOpenAndCommitUsesFreshAuthorityAndNeverReusesAPriorView() throws Exception {
        try (Connection c = guarded()) {
            c.createStatement().executeQuery("SELECT COUNT(*) FROM users").close();
            c.commit();
        }
        assertEquals(2, authorityReads.get());
        assertEquals(1, confirmations.get());
        try (Connection c = guarded()) {
            view.set("synthetic-view-2");
            assertThrows(SQLException.class, c::commit);
        }
        assertEquals(4, authorityReads.get());
        assertEquals(1, confirmations.get());
        try (Connection c = guarded()) {
            c.commit();
        }
        assertEquals(6, authorityReads.get());
        assertEquals(2, confirmations.get());
    }

    @Test
    void unavailableAuthorityIsRejectedBeforeAnySessionSchemaOrBusinessStatement()
            throws Exception {
        authorityAvailable.set(false);
        AtomicInteger sqlTouches = new AtomicInteger();
        Connection actual = adapted();
        Connection observed =
                (Connection)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class[] {Connection.class},
                                (p, m, a) -> {
                                    if (Set.of("createStatement", "prepareStatement", "getMetaData")
                                            .contains(m.getName())) sqlTouches.incrementAndGet();
                                    try {
                                        return m.invoke(actual, a);
                                    } catch (InvocationTargetException failure) {
                                        throw failure.getCause();
                                    }
                                });
        assertThrows(
                SQLException.class,
                () -> ReplicatedTransaction.open(observed, authority, TOKEN, MIGRATION));
        assertEquals(0, sqlTouches.get());
        assertTrue(actual.isClosed());
        assertEquals(0, count("SELECT version FROM ucost_atomic_guard"));
        assertEquals(0, confirmations.get());
    }

    @Test
    void guardAndBusinessRowsRollbackTogetherAndSuccessfulCommitIsConfirmed() throws Exception {
        try (Connection c = guarded()) {
            c.createStatement().executeUpdate("INSERT INTO users VALUES(1,'rollback')");
        }
        assertEquals(0, count("SELECT COUNT(*) FROM users"));
        assertEquals(0, count("SELECT version FROM ucost_atomic_guard"));
        ReplicatedTransaction.operation(UUID.randomUUID().toString());
        try (Connection c = guarded()) {
            c.createStatement().executeUpdate("INSERT INTO users VALUES(1,'commit')");
            c.commit();
        }
        assertEquals(1, count("SELECT COUNT(*) FROM users"));
        assertEquals(1, count("SELECT version FROM ucost_atomic_guard"));
        assertEquals(1, confirmations.get());
        assertEquals("dual", ReplicatedTransaction.durability());
    }

    @Test
    void changedGrantCannotCommitAndCloseRollsBackTheGuard() throws Exception {
        try (Connection c = guarded()) {
            c.createStatement().executeUpdate("INSERT INTO users VALUES(1,'must-rollback')");
            view.set("synthetic-view-2");
            assertThrows(SQLException.class, c::commit);
        }
        assertEquals(0, count("SELECT COUNT(*) FROM users"));
        assertEquals(0, count("SELECT version FROM ucost_atomic_guard"));
        assertEquals(0, confirmations.get());
    }

    @Test
    void postCommitConfirmationFailureRetainsCommittedResultForOriginalIdQuery() throws Exception {
        String operation = UUID.randomUUID().toString();
        ReplicatedTransaction.operation(operation);
        confirmAvailable.set(false);
        try (Connection c = guarded()) {
            c.createStatement()
                    .executeUpdate(
                            "INSERT INTO ucost_operations VALUES(1,'original-committed-result')");
            assertThrows(SQLException.class, c::commit);
        }
        assertEquals(1, count("SELECT COUNT(*) FROM ucost_operations"));
        assertEquals(1, count("SELECT version FROM ucost_atomic_guard"));
        assertNull(ReplicatedTransaction.durability());
        confirmAvailable.set(true);
        try (Connection c = guarded();
                PreparedStatement query =
                        c.prepareStatement("SELECT value_text FROM ucost_operations WHERE id=?")) {
            query.setInt(1, 1);
            try (ResultSet r = query.executeQuery()) {
                assertTrue(r.next());
                assertEquals("original-committed-result", r.getString(1));
            }
            c.commit();
        }
        assertEquals(1, count("SELECT COUNT(*) FROM ucost_operations"));
        assertEquals("dual", ReplicatedTransaction.durability());
    }

    @Test
    void rawPreparedAndBatchSqlCannotIssueDdlOrTransactionControl() throws Exception {
        try (Connection c = guarded();
                Statement s = c.createStatement()) {
            assertAll(
                    BLOCKED_SQL.stream()
                            .map(
                                    sql ->
                                            (org.junit.jupiter.api.function.Executable)
                                                    () ->
                                                            assertAll(
                                                                    sql,
                                                                    () ->
                                                                            blocked(
                                                                                    () ->
                                                                                            s
                                                                                                    .execute(
                                                                                                            sql),
                                                                                    "raw " + sql),
                                                                    () ->
                                                                            blocked(
                                                                                    () ->
                                                                                            s
                                                                                                    .addBatch(
                                                                                                            sql),
                                                                                    "batch " + sql),
                                                                    () ->
                                                                            blocked(
                                                                                    () ->
                                                                                            c
                                                                                                    .prepareStatement(
                                                                                                            sql),
                                                                                    "prepared "
                                                                                            + sql))));
            try (PreparedStatement p = c.prepareStatement("INSERT INTO users VALUES(?,?)")) {
                p.setInt(1, 1);
                p.setString(2, "safe no-arg prepared execute");
                assertFalse(p.execute());
            }
            try (PreparedStatement p = c.prepareStatement("INSERT INTO users VALUES(?,?)")) {
                p.setInt(1, 2);
                p.setString(2, "safe prepared batch");
                p.addBatch();
                assertArrayEquals(new int[] {1}, p.executeBatch());
            }
            c.commit();
        }
        assertEquals(2, count("SELECT COUNT(*) FROM users"));
    }

    @Test
    void metadataRowsAndStatementsReturnGuardedConnectionsAndCannotUnwrap() throws Exception {
        try (Connection c = guarded();
                Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT 1")) {
            assertSame(c, s.getConnection());
            assertSame(c, r.getStatement().getConnection());
            assertSame(c, c.getMetaData().getConnection());
            assertThrows(SQLException.class, () -> c.unwrap(Connection.class));
            assertThrows(SQLException.class, () -> s.unwrap(Statement.class));
            assertThrows(SQLException.class, () -> r.unwrap(ResultSet.class));
            assertThrows(SQLException.class, () -> c.getMetaData().unwrap(DatabaseMetaData.class));
            try (ResultSet columns =
                    c.getMetaData().getTables(c.getCatalog(), null, "users", null)) {
                Statement meta = columns.getStatement();
                if (meta != null) assertSame(c, meta.getConnection());
            }
            assertAll(
                    () -> blocked(() -> c.prepareCall("SELECT 1"), "prepareCall"),
                    () -> blocked(() -> c.nativeSQL("COMMIT"), "nativeSQL"),
                    () -> blocked(() -> c.setSavepoint(), "savepoint"),
                    () -> blocked(() -> c.setAutoCommit(true), "autocommit"),
                    () -> blocked(() -> c.abort(Runnable::run), "abort"));
        }
    }

    @Test
    void twoCoordinatorsSerializeOnRealGateAndDoNotAbortEachOthersLiveTransaction()
            throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch entered = new CountDownLatch(1);
        Connection first = guarded();
        try {
            first.createStatement().executeUpdate("INSERT INTO users VALUES(1,'first')");
            Future<?> waiting =
                    executor.submit(
                            () -> {
                                entered.countDown();
                                try (Connection second = guarded()) {
                                    second.createStatement()
                                            .executeUpdate("INSERT INTO users VALUES(2,'second')");
                                    second.commit();
                                } catch (SQLException failed) {
                                    throw new CompletionException(failed);
                                }
                            });
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            Thread.sleep(100);
            assertFalse(waiting.isDone());
            first.commit();
            waiting.get(5, TimeUnit.SECONDS);
            assertEquals(2, count("SELECT COUNT(*) FROM users"));
        } finally {
            first.close();
            executor.shutdownNow();
        }
    }
}
