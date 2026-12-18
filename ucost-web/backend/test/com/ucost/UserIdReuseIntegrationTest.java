package com.ucost;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic H2 transactions with explicit fake MySQL transport evidence, not live MySQL proof. */
class UserIdReuseIntegrationTest {
    static final String MYSQL = "11111111-1111-4111-8111-111111111111",
            MIGRATION = "22222222-2222-4222-8222-222222222222",
            PASSWORD = "synthetic-private-password";
    String url;
    ServerConfiguration config;

    @BeforeEach
    void setup() throws Exception {
        url =
                "jdbc:h2:mem:reuse_"
                        + UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000";
        Properties p = new Properties();
        p.setProperty("db.deployment", "single-database");
        p.setProperty("db.userIdReuse.enabled", "true");
        p.setProperty("db.mysqlUuid", MYSQL);
        p.setProperty("db.single.transport", "local-or-verified-ssh-tunnel");
        p.setProperty("db.single.mysqlPort", "332");
        p.setProperty("url", "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("replication.enabled", "true");
        p.setProperty("atomic.migrationId", MIGRATION);
        p.setProperty("idempotency.secret", "synthetic-idempotency-secret-at-least-32");
        p.setProperty("cluster.health.token", "synthetic-health-token-at-least-32-characters");
        config = new ServerConfiguration(p);
        try (Connection c = raw();
                Statement q = c.createStatement()) {
            q.execute(
                    "CREATE TABLE users(id BIGINT AUTO_INCREMENT PRIMARY KEY,username VARCHAR(32) UNIQUE,password_salt VARBINARY(16),password_hash VARBINARY(32),password_iterations INT,failed_attempts INT DEFAULT 0,locked_until TIMESTAMP,session_version BIGINT DEFAULT 1,identity_shard SMALLINT,generation CHAR(36))");
            q.execute(
                    "CREATE TABLE snapshots(user_id BIGINT PRIMARY KEY,user_shard SMALLINT,user_generation CHAR(36),revision BIGINT,payload VARCHAR)");
            q.execute(
                    "CREATE TABLE ucost_operations(user_id BIGINT,user_generation CHAR(36),operation_id CHAR(36),PRIMARY KEY(user_id,user_generation,operation_id))");
            q.execute(
                    "CREATE TABLE ucost_auth_operations(operation_id CHAR(36) PRIMARY KEY,action VARCHAR(16),actor_key VARCHAR(100),request_hash CHAR(64),status_code INT,result_json VARCHAR)");
            q.execute(
                    "CREATE TABLE ucost_atomic_guard(id INT PRIMARY KEY,version BIGINT NOT NULL)");
            q.execute("INSERT INTO ucost_atomic_guard VALUES(1,0)");
            q.execute(
                    "CREATE TABLE ucost_atomic_config(id INT PRIMARY KEY,protocol_version INT,migration_id CHAR(36))");
            q.execute("INSERT INTO ucost_atomic_config VALUES(1,1,'" + MIGRATION + "')");
        }
    }

    Connection raw() throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    Connection adapted() throws SQLException {
        return adapted(null);
    }

    Connection adapted(AtomicBoolean receiptFailure) throws SQLException {
        Connection c = raw();
        return (Connection)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (p, m, a) -> {
                            try {
                                if (receiptFailure != null
                                        && m.getName().equals("prepareStatement")
                                        && ((String) a[0])
                                                .startsWith("INSERT INTO ucost_auth_operations")
                                        && receiptFailure.getAndSet(false))
                                    throw new SQLException("synthetic receipt failure");
                                if (m.getName().equals("prepareStatement")
                                        && ((String) a[0]).contains("information_schema.TABLES")) {
                                    Object[] v = a.clone();
                                    v[0] = "SELECT 0";
                                    return m.invoke(c, v);
                                }
                                Object value = m.invoke(c, a);
                                if (m.getName().equals("createStatement")
                                        && value instanceof Statement st)
                                    return Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class<?>[] {Statement.class},
                                            (x, method, arguments) -> {
                                                try {
                                                    if (arguments != null
                                                            && arguments.length > 0
                                                            && arguments[0] instanceof String sql) {
                                                        if (sql.startsWith("SELECT @@server_uuid"))
                                                            return st.executeQuery(
                                                                    "SELECT '"
                                                                            + MYSQL
                                                                            + "',1,1,0,0,1,1,'ON','ON','UTC',0");
                                                        if (sql.startsWith(
                                                                "SHOW SESSION STATUS LIKE 'Ssl_cipher'"))
                                                            return st.executeQuery(
                                                                    "SELECT 'Ssl_cipher','TLS_AES_256_GCM_SHA384'");
                                                    }
                                                    return method.invoke(st, arguments);
                                                } catch (InvocationTargetException ex) {
                                                    throw ex.getCause();
                                                }
                                            });
                                return value;
                            } catch (InvocationTargetException ex) {
                                throw ex.getCause();
                            }
                        });
    }

    Connection guarded() throws SQLException {
        return ReplicatedTransaction.openSingle(adapted(), MYSQL, MIGRATION);
    }

    AtomicAccountService service() {
        return new AtomicAccountService(config, this::guarded);
    }

    ObjectNode req(String name, String id) {
        return AtomicAccountService.JSON
                .createObjectNode()
                .put("operationId", id)
                .put("username", name)
                .put("password", PASSWORD);
    }

    long id(String name) throws SQLException {
        try (Connection c = raw();
                PreparedStatement q = c.prepareStatement("SELECT id FROM users WHERE username=?")) {
            q.setString(1, name);
            try (ResultSet r = q.executeQuery()) {
                assertTrue(r.next());
                return r.getLong(1);
            }
        }
    }

    void removeSyntheticUser(long id) throws SQLException {
        try (Connection c = raw();
                PreparedStatement q = c.prepareStatement("DELETE FROM users WHERE id=?")) {
            q.setLong(1, id);
            assertEquals(1, q.executeUpdate());
        }
    }

    @AfterEach
    void clear() {
        ReplicatedTransaction.clear();
    }

    @Test
    void recycledIdHasNewGenerationAndOldLoginReceiptCannotResurrectSession() throws Exception {
        var service = service();
        String oldRegister = UUID.randomUUID().toString(), oldLogin = UUID.randomUUID().toString();
        assertEquals(
                201, service.run("register", req("old-synthetic", oldRegister), null).status());
        var old = service.run("login", req("old-synthetic", oldLogin), null);
        assertEquals(200, old.status());
        assertEquals(1, old.principal().id());
        removeSyntheticUser(old.principal().id());
        assertEquals(
                201,
                service.run("register", req("new-synthetic", UUID.randomUUID().toString()), null)
                        .status());
        assertEquals(1, id("new-synthetic"));
        var replacement =
                service.run("login", req("new-synthetic", UUID.randomUUID().toString()), null);
        assertNotEquals(old.principal().generation(), replacement.principal().generation());
        var replay = service.run("login", req("old-synthetic", oldLogin), null);
        assertEquals(401, replay.status());
        assertNull(replay.principal());
        ObjectNode password =
                AtomicAccountService.JSON
                        .createObjectNode()
                        .put("operationId", UUID.randomUUID().toString())
                        .put("currentPassword", PASSWORD)
                        .put("newPassword", "synthetic-new-password");
        assertEquals(401, service.run("password", password, old.principal()).status());
        assertEquals(
                409,
                service.run("register", req("different-synthetic", oldRegister), null).status());
    }

    @Test
    void unguardedConnectionRefusesNewReuseBeforeMutation() throws Exception {
        var unguarded = new AtomicAccountService(config, this::raw);
        assertThrows(
                SQLException.class,
                () -> unguarded.run("register", req("unsafe", UUID.randomUUID().toString()), null));
        try (Connection c = raw();
                ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM users")) {
            r.next();
            assertEquals(0, r.getInt(1));
        }
    }

    @Test
    void independentThreadsHoldSameGuardAndNeverChooseSameId() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> a =
                    pool.submit(
                            () -> {
                                start.await();
                                return service()
                                        .run(
                                                "register",
                                                req("one-synthetic", UUID.randomUUID().toString()),
                                                null)
                                        .status();
                            });
            Future<Integer> b =
                    pool.submit(
                            () -> {
                                start.await();
                                return service()
                                        .run(
                                                "register",
                                                req("two-synthetic", UUID.randomUUID().toString()),
                                                null)
                                        .status();
                            });
            start.countDown();
            assertEquals(201, a.get(15, TimeUnit.SECONDS));
            assertEquals(201, b.get(15, TimeUnit.SECONDS));
            assertEquals(Set.of(1L, 2L), Set.of(id("one-synthetic"), id("two-synthetic")));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rolledBackIdCanBeReusedAndMissingReceiptDoesNotCommitUser() throws Exception {
        AtomicBoolean fail = new AtomicBoolean(true);
        var failure =
                new AtomicAccountService(
                        config,
                        () -> ReplicatedTransaction.openSingle(adapted(fail), MYSQL, MIGRATION));
        assertThrows(
                SQLException.class,
                () ->
                        failure.run(
                                "register",
                                req("will-rollback", UUID.randomUUID().toString()),
                                null));
        try (Connection c = raw();
                Statement q = c.createStatement();
                ResultSet r = q.executeQuery("SELECT COUNT(*) FROM users")) {
            r.next();
            assertEquals(0, r.getInt(1));
        }
        assertEquals(
                201,
                service()
                        .run("register", req("later-synthetic", UUID.randomUUID().toString()), null)
                        .status());
        assertEquals(1, id("later-synthetic"));
    }

    @Test
    void uncertainCommitRetryKeepsOriginalResultAndDoesNotCreateSecondUser() throws Exception {
        AtomicBoolean lost = new AtomicBoolean(true);
        String operation = UUID.randomUUID().toString();
        var uncertain =
                new AtomicAccountService(
                        config,
                        () -> {
                            Connection physical = adapted();
                            Connection fault =
                                    (Connection)
                                            Proxy.newProxyInstance(
                                                    getClass().getClassLoader(),
                                                    new Class<?>[] {Connection.class},
                                                    (p, m, a) -> {
                                                        try {
                                                            Object value = m.invoke(physical, a);
                                                            if (m.getName().equals("commit")
                                                                    && lost.getAndSet(false))
                                                                throw new SQLTransientConnectionException(
                                                                        "synthetic acknowledgement loss",
                                                                        "08007");
                                                            return value;
                                                        } catch (InvocationTargetException ex) {
                                                            throw ex.getCause();
                                                        }
                                                    });
                            return ReplicatedTransaction.openSingle(fault, MYSQL, MIGRATION);
                        });
        assertThrows(
                SQLException.class,
                () -> uncertain.run("register", req("uncertain-synthetic", operation), null));
        assertEquals(
                201,
                service().run("register", req("uncertain-synthetic", operation), null).status());
        try (Connection c = raw();
                Statement q = c.createStatement();
                ResultSet r = q.executeQuery("SELECT COUNT(*) FROM users")) {
            r.next();
            assertEquals(1, r.getInt(1));
        }
        assertEquals(1, id("uncertain-synthetic"));
    }

    @Test
    void historicalRegistrationReceiptWithReusedUsernameRemainsHistorical() throws Exception {
        var svc = service();
        String register = UUID.randomUUID().toString(), login = UUID.randomUUID().toString();
        assertEquals(201, svc.run("register", req("same-synthetic", register), null).status());
        var old = svc.run("login", req("same-synthetic", login), null);
        removeSyntheticUser(old.principal().id());
        assertEquals(
                201,
                svc.run("register", req("same-synthetic", UUID.randomUUID().toString()), null)
                        .status());
        var replacement =
                svc.run("login", req("same-synthetic", UUID.randomUUID().toString()), null);
        assertEquals(old.principal().id(), replacement.principal().id());
        assertNotEquals(old.principal().generation(), replacement.principal().generation());
        assertEquals(
                201,
                svc.run("register", req("same-synthetic", register), null)
                        .status()); // original receipt only
        var stale = svc.run("login", req("same-synthetic", login), null);
        assertEquals(401, stale.status());
        assertNull(stale.principal());
        try (Connection c = raw();
                Statement q = c.createStatement();
                ResultSet r = q.executeQuery("SELECT COUNT(*) FROM users")) {
            r.next();
            assertEquals(1, r.getInt(1));
        }
    }
}
