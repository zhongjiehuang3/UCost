package com.ucost;

import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TransactionTest {
    String url;
    static final String PAYLOAD =
            "{\"meta\":{\"productLinksVersion\":1},\"products\":[],\"materials\":[],\"labor\":[],\"extras\":[],\"pools\":[]}";

    Connection open() throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    ApiServlet api(ApiServlet.Connections connections) {
        return new ApiServlet(new ServerConfiguration(new Properties()), connections);
    }

    @BeforeEach
    void setup() throws Exception {
        url =
                "jdbc:h2:mem:ucost_"
                        + UUID.randomUUID()
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000";
        try (Connection c = open();
                Statement s = c.createStatement()) {
            s.execute(
                    "CREATE TABLE users(id BIGINT PRIMARY KEY,session_version BIGINT NOT NULL,identity_shard SMALLINT NOT NULL,generation CHAR(36) NOT NULL)");
            s.execute(
                    "INSERT INTO users VALUES(1,1,1,'"
                            + new UUID(0, 1)
                            + "'),(2,1,1,'"
                            + new UUID(0, 2)
                            + "')");
            s.execute(
                    "CREATE TABLE snapshots(user_id BIGINT PRIMARY KEY,user_shard SMALLINT NOT NULL,user_generation CHAR(36) NOT NULL,revision BIGINT NOT NULL,payload VARCHAR NOT NULL,updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)");
            s.execute(
                    "CREATE TABLE ucost_operations(user_id BIGINT,user_shard SMALLINT,user_generation CHAR(36),operation_id CHAR(36),request_hash CHAR(64),result_json VARCHAR,PRIMARY KEY(user_id,user_generation,operation_id),FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)");
        }
    }

    HttpFixture.Response save(ApiServlet api, long user, long revision) throws Exception {
        return save(api, user, revision, UUID.randomUUID().toString(), PAYLOAD);
    }

    HttpFixture.Request command(long user, long revision, String operation, String payload) {
        return new HttpFixture.Request("/data", new HttpFixture.Session(user))
                .json(
                        "{\"operationId\":\""
                                + operation
                                + "\",\"revision\":"
                                + revision
                                + ",\"data\":"
                                + payload
                                + "}");
    }

    HttpFixture.Response save(
            ApiServlet api, long user, long revision, String operation, String payload)
            throws Exception {
        HttpFixture.Request request = command(user, revision, operation, payload);
        HttpFixture.Response response = new HttpFixture.Response();
        api.doPost(request.value, response.value);
        return response;
    }

    @Test
    void concurrentSameRevisionHasExactlyOneWinner() throws Exception {
        assertEquals(200, save(api(this::open), 1, 0).status);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Integer> write =
                    () -> {
                        start.await();
                        return save(api(this::open), 1, 1).status;
                    };
            Future<Integer> a = pool.submit(write), b = pool.submit(write);
            start.countDown();
            assertEquals(
                    java.util.Set.of(200, 409),
                    java.util.Set.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS)));
            try (Connection c = open();
                    ResultSet r =
                            c.createStatement()
                                    .executeQuery(
                                            "SELECT revision FROM snapshots WHERE user_id=1")) {
                assertTrue(r.next());
                assertEquals(2, r.getLong(1));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void revocationBetweenInitialAuthenticationAndWriteCannotCommit() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        CountDownLatch writeReady = new CountDownLatch(1), continueWrite = new CountDownLatch(1);
        ApiServlet api =
                api(
                        () -> {
                            if (opened.incrementAndGet() == 2) {
                                writeReady.countDown();
                                try {
                                    if (!continueWrite.await(5, TimeUnit.SECONDS))
                                        throw new SQLException("Test timeout");
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new SQLException(e);
                                }
                            }
                            return open();
                        });
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<HttpFixture.Response> response = pool.submit(() -> save(api, 1, 0));
            assertTrue(writeReady.await(5, TimeUnit.SECONDS));
            try (Connection c = open()) {
                c.createStatement().executeUpdate("UPDATE users SET session_version=2 WHERE id=1");
            }
            continueWrite.countDown();
            assertEquals(401, response.get(5, TimeUnit.SECONDS).status);
            try (Connection c = open();
                    ResultSet r =
                            c.createStatement().executeQuery("SELECT COUNT(*) FROM snapshots")) {
                r.next();
                assertEquals(0, r.getInt(1));
            }
        } finally {
            continueWrite.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void unavailableDatabaseIsNotReportedAsMissingSnapshot() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        ApiServlet api =
                api(
                        () -> {
                            attempts.incrementAndGet();
                            throw new SQLException("do-not-expose-host-or-credentials");
                        });
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(
                new HttpFixture.Request("/data", new HttpFixture.Session(1)).value, response.value);
        assertEquals(503, response.status);
        assertEquals(1, attempts.get());
        assertFalse(response.json().has("data"));
        assertFalse(response.body.toString().contains("credentials"));
    }

    @Test
    void usersKeepSeparateSnapshotsAndOverflowDoesNotWrite() throws Exception {
        assertEquals(200, save(api(this::open), 1, 0).status);
        assertEquals(200, save(api(this::open), 2, 0).status);
        assertEquals(409, save(api(this::open), 1, Long.MAX_VALUE).status);
        try (Connection c = open();
                ResultSet r =
                        c.createStatement()
                                .executeQuery("SELECT COUNT(*),SUM(revision) FROM snapshots")) {
            r.next();
            assertEquals(2, r.getInt(1));
            assertEquals(2, r.getLong(2));
        }
    }

    @Test
    void lostResponseReplayedThroughAnotherEntryReturnsSameCommittedResult() throws Exception {
        String operation = UUID.randomUUID().toString();
        HttpFixture.Response lost = new HttpFixture.Response();
        lost.failWrites = true;
        assertThrows(
                java.io.IOException.class,
                () -> api(this::open).doPost(command(1, 0, operation, PAYLOAD).value, lost.value));
        HttpFixture.Response retry = save(api(this::open), 1, 0, operation, PAYLOAD);
        assertEquals(200, retry.status);
        assertEquals(1, retry.json().get("revision").longValue());
        assertEquals(operation, retry.json().get("operationId").textValue());
        HttpFixture.Response changed =
                save(
                        api(this::open),
                        1,
                        0,
                        operation,
                        PAYLOAD.replace(
                                "\"meta\":{\"productLinksVersion\":1}",
                                "\"meta\":{\"productLinksVersion\":1,\"company\":\"different\"}"));
        assertEquals(409, changed.status);
        try (Connection c = open();
                ResultSet r =
                        c.createStatement()
                                .executeQuery(
                                        "SELECT revision,(SELECT COUNT(*) FROM ucost_operations) FROM snapshots WHERE user_id=1")) {
            r.next();
            assertEquals(1, r.getLong(1));
            assertEquals(1, r.getInt(2));
        }
    }

    @Test
    void lossOfReplicationReadinessAfterCommitReturnsUncertainAndRetryReplays() throws Exception {
        var ready = new java.util.concurrent.atomic.AtomicBoolean(true);
        var flip = new java.util.concurrent.atomic.AtomicBoolean(true);
        String token = UUID.randomUUID() + UUID.randomUUID().toString();
        var server =
                com.sun.net.httpserver.HttpServer.create(
                        new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/ready",
                exchange -> {
                    boolean allowed =
                            ready.get()
                                    && ("Bearer " + token)
                                            .equals(
                                                    exchange.getRequestHeaders()
                                                            .getFirst("Authorization"));
                    exchange.sendResponseHeaders(allowed ? 204 : 503, -1);
                    exchange.close();
                });
        server.start();
        try {
            Properties properties = new Properties();
            properties.setProperty("cluster.health.required", "true");
            properties.setProperty(
                    "cluster.health.url",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/ready");
            properties.setProperty("cluster.health.token", token);
            ApiServlet api =
                    new ApiServlet(
                            new ServerConfiguration(properties),
                            () -> {
                                Connection connection = open();
                                return (Connection)
                                        java.lang.reflect.Proxy.newProxyInstance(
                                                getClass().getClassLoader(),
                                                new Class<?>[] {Connection.class},
                                                (proxy, method, args) -> {
                                                    try {
                                                        Object result =
                                                                method.invoke(connection, args);
                                                        if (method.getName().equals("commit")
                                                                && flip.compareAndSet(true, false))
                                                            ready.set(false);
                                                        return result;
                                                    } catch (
                                                            java.lang.reflect
                                                                            .InvocationTargetException
                                                                    failure) {
                                                        throw failure.getCause();
                                                    }
                                                });
                            });
            String operation = UUID.randomUUID().toString();
            assertEquals(503, save(api, 1, 0, operation, PAYLOAD).status);
            try (Connection c = open();
                    ResultSet r =
                            c.createStatement()
                                    .executeQuery(
                                            "SELECT revision FROM snapshots WHERE user_id=1")) {
                assertTrue(r.next());
                assertEquals(1, r.getLong(1));
            }
            ready.set(true);
            HttpFixture.Response retry = save(api, 1, 0, operation, PAYLOAD);
            assertEquals(200, retry.status);
            assertEquals(1, retry.json().get("revision").longValue());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void operationInsertFailureRollsBackSnapshot() throws Exception {
        ApiServlet failing =
                api(
                        () -> {
                            Connection connection = open();
                            return (Connection)
                                    java.lang.reflect.Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class<?>[] {Connection.class},
                                            (proxy, method, args) -> {
                                                if (method.getName().equals("prepareStatement")
                                                        && ((String) args[0])
                                                                .startsWith(
                                                                        "INSERT INTO ucost_operations"))
                                                    throw new SQLException(
                                                            "Simulated operation storage failure");
                                                try {
                                                    return method.invoke(connection, args);
                                                } catch (
                                                        java.lang.reflect.InvocationTargetException
                                                                failure) {
                                                    throw failure.getCause();
                                                }
                                            });
                        });
        assertEquals(503, save(failing, 1, 0).status);
        try (Connection c = open();
                ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM snapshots")) {
            r.next();
            assertEquals(0, r.getInt(1));
        }
    }

    @Test
    void reusedNumericIdentityDoesNotAuthorizeOldSession() throws Exception {
        try (Connection c = open()) {
            c.createStatement()
                    .executeUpdate(
                            "UPDATE users SET generation='" + UUID.randomUUID() + "' WHERE id=1");
        }
        assertEquals(401, save(api(this::open), 1, 0).status);
        HttpFixture.Response response = new HttpFixture.Response();
        api(this::open)
                .doGet(
                        new HttpFixture.Request("/data", new HttpFixture.Session(1)).value,
                        response.value);
        assertEquals(401, response.status);
    }

    @Test
    void duplicateConcurrentRequestsCommitOnce() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        String operation = UUID.randomUUID().toString();
        try {
            Callable<HttpFixture.Response> write =
                    () -> {
                        start.await();
                        return save(api(this::open), 1, 0, operation, PAYLOAD);
                    };
            Future<HttpFixture.Response> a = pool.submit(write), b = pool.submit(write);
            start.countDown();
            HttpFixture.Response first = a.get(5, TimeUnit.SECONDS),
                    second = b.get(5, TimeUnit.SECONDS);
            assertEquals(200, first.status);
            assertEquals(200, second.status);
            assertEquals(first.json(), second.json());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void staleBrowserTabCannotSaveIntoNewlyLoggedInAccount() throws Exception {
        HttpFixture.Request request = command(2, 0, UUID.randomUUID().toString(), PAYLOAD);
        request.generationOverride = new UUID(0, 1).toString();
        HttpFixture.Response response = new HttpFixture.Response();
        api(this::open).doPost(request.value, response.value);
        assertEquals(401, response.status);
        try (Connection c = open();
                ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM snapshots")) {
            r.next();
            assertEquals(0, r.getInt(1));
        }
    }

    @Test
    void privateRecoveryProbeIsAuthenticatedAndAvoidsRecursiveClusterGate() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("cluster.health.required", "true");
        String token = UUID.randomUUID() + UUID.randomUUID().toString();
        properties.setProperty("cluster.health.token", token);
        ApiServlet api = new ApiServlet(new ServerConfiguration(properties), this::open);
        HttpFixture.Request request = new HttpFixture.Request(null, null);
        request.servletPath = "/internal/recovery-ready";
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(request.value, response.value);
        assertEquals(403, response.status);
        request.authorization = "Bearer " + token;
        response = new HttpFixture.Response();
        api.doGet(request.value, response.value);
        assertEquals(204, response.status);
        assertEquals(0, request.sessionsCreated);
    }

    @Test
    void startupDatabaseOutageRecoversWithoutServletRedeployment() throws Exception {
        Properties properties = new Properties();
        String token = UUID.randomUUID() + UUID.randomUUID().toString();
        properties.setProperty("cluster.health.token", token);
        properties.setProperty("server.id", "1");
        java.util.concurrent.atomic.AtomicBoolean available =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        ApiServlet api =
                new ApiServlet(
                        new ServerConfiguration(properties),
                        () -> {
                            if (!available.get())
                                throw new SQLException("Database is still starting");
                            return open();
                        });
        assertFalse(api.initializeSchema());
        HttpFixture.Request session = new HttpFixture.Request("/session", null);
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(session.value, response.value);
        assertEquals(503, response.status);
        assertEquals(0, session.sessionsCreated);
        response = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/server", null).value, response.value);
        assertEquals(200, response.status);
        HttpFixture.Request recovery = new HttpFixture.Request(null, null);
        recovery.servletPath = "/internal/recovery-ready";
        recovery.authorization = "Bearer " + token;
        response = new HttpFixture.Response();
        api.doGet(recovery.value, response.value);
        assertEquals(503, response.status);
        available.set(true);
        response = new HttpFixture.Response();
        api.doGet(recovery.value, response.value);
        assertEquals(204, response.status);
        assertEquals(200, save(api, 1, 0).status);
    }

    @Test
    void recoveryKeepsUnverifiedSchemaClosedAndNeverCreatesMissingTables() throws Exception {
        Properties properties = new Properties();
        String token = UUID.randomUUID() + UUID.randomUUID().toString();
        properties.setProperty("cluster.health.token", token);
        ApiServlet api = new ApiServlet(new ServerConfiguration(properties), this::open);
        try (Connection c = open()) {
            c.createStatement().execute("DROP TABLE ucost_operations");
        }
        assertFalse(api.initializeSchema());
        assertEquals(503, save(api, 1, 0).status);
        HttpFixture.Request recovery = new HttpFixture.Request(null, null);
        recovery.servletPath = "/internal/recovery-ready";
        recovery.authorization = "Bearer " + token;
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(recovery.value, response.value);
        assertEquals(503, response.status);
        try (Connection c = open()) {
            assertThrows(
                    SQLException.class,
                    () -> c.createStatement().executeQuery("SELECT * FROM ucost_operations"));
            try (ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM snapshots")) {
                r.next();
                assertEquals(0, r.getInt(1));
            }
        }
    }
}
