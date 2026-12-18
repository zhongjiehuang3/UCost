package com.ucost;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual servlet/SQL with isolated rows; the GR wrapper has its own protocol tests. */
class AtomicSavePreflightTest {
    TransactionTest fixture;
    HttpServer health;
    ServerConfiguration configuration;

    @BeforeEach
    void setup() throws Exception {
        ReplicatedTransaction.clear();
        fixture = new TransactionTest();
        fixture.setup();
        health = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        health.createContext(
                "/ready",
                e -> {
                    e.sendResponseHeaders(204, -1);
                    e.close();
                });
        health.start();
        Properties p = new Properties();
        p.setProperty("replication.enabled", "true");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("atomic.migrationId", UUID.randomUUID().toString());
        p.setProperty("idempotency.secret", "synthetic-only-idempotency-secret-at-least32");
        p.setProperty("cluster.health.required", "true");
        p.setProperty("cluster.health.token", "synthetic-only-authority-token-at-least32");
        p.setProperty(
                "cluster.health.url",
                "http://127.0.0.1:" + health.getAddress().getPort() + "/ready");
        p.setProperty(
                "cluster.authority.url",
                "http://127.0.0.1:" + health.getAddress().getPort() + "/authority");
        configuration = new ServerConfiguration(p);
    }

    @AfterEach
    void stop() {
        health.stop(0);
        ReplicatedTransaction.clear();
    }

    ApiServlet api(ApiServlet.Connections source) {
        return new ApiServlet(configuration, source);
    }

    long count(String table) throws Exception {
        try (Connection c = fixture.open();
                ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM " + table)) {
            r.next();
            return r.getLong(1);
        }
    }

    @Test
    void atomicSaveOpensOneTransactionAndReplayStillChecksTheCurrentSession() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                api(
                        () -> {
                            opens.incrementAndGet();
                            return fixture.open();
                        });
        String id = UUID.randomUUID().toString();
        assertEquals(200, fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(1, opens.get());
        assertEquals(200, fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(2, opens.get());
        assertEquals(1, count("ucost_operations"));
        try (Connection c = fixture.open()) {
            c.createStatement().executeUpdate("UPDATE users SET session_version=2 WHERE id=1");
        }
        assertEquals(401, fixture.save(api, 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(3, opens.get());
        assertEquals(1, count("snapshots"));
    }

    @Test
    void revocationBeforeTheSingleWriteConnectionCannotCommit() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        ApiServlet api =
                api(
                        () -> {
                            opens.incrementAndGet();
                            try (Connection c = fixture.open()) {
                                c.createStatement()
                                        .executeUpdate(
                                                "UPDATE users SET session_version=2 WHERE id=1");
                            }
                            return fixture.open();
                        });
        assertEquals(401, fixture.save(api, 1, 0).status);
        assertEquals(1, opens.get());
        assertEquals(0, count("snapshots"));
        assertEquals(0, count("ucost_operations"));
    }

    @Test
    void createEditDeleteSnapshotCasAndReadKeepTheOriginalIdentityAndRevisionRules()
            throws Exception {
        ApiServlet api = api(fixture::open);
        String created =
                TransactionTest.PAYLOAD.replace(
                        "\"products\":[]",
                        "\"products\":[{\"id\":\"synthetic\",\"productRef\":\"00000000-0000-4000-8000-000000000003\",\"name\":\"created\"}]");
        assertEquals(200, fixture.save(api, 1, 0, UUID.randomUUID().toString(), created).status);
        assertEquals(409, fixture.save(api, 1, 0).status);
        assertEquals(
                200,
                fixture.save(
                                api,
                                1,
                                1,
                                UUID.randomUUID().toString(),
                                created.replace("created", "edited"))
                        .status);
        assertEquals(200, fixture.save(api, 1, 2).status);
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(
                new HttpFixture.Request("/data", new HttpFixture.Session(1)).value, response.value);
        assertEquals(200, response.status);
        assertEquals(3, response.json().path("revision").longValue());
        assertTrue(response.json().path("data").path("products").isEmpty());
        HttpFixture.Response other = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/data", new HttpFixture.Session(2)).value, other.value);
        assertEquals(200, other.status);
        assertTrue(other.json().path("data").isNull());
        assertEquals(3, count("ucost_operations"));
    }

    @Test
    void rollbackDoesNotLeaveSnapshotOrReceiptAndSameIdRetrySucceeds() throws Exception {
        String id = UUID.randomUUID().toString();
        ApiServlet failed =
                api(
                        () -> {
                            Connection c = fixture.open();
                            return (Connection)
                                    Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Connection.class},
                                            (p, m, a) -> {
                                                if (m.getName().equals("commit"))
                                                    throw new SQLException(
                                                            "Synthetic precommit failure");
                                                try {
                                                    return m.invoke(c, a);
                                                } catch (InvocationTargetException failure) {
                                                    throw failure.getCause();
                                                }
                                            });
                        });
        assertEquals(503, fixture.save(failed, 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(0, count("snapshots"));
        assertEquals(0, count("ucost_operations"));
        assertEquals(
                200, fixture.save(api(fixture::open), 1, 0, id, TransactionTest.PAYLOAD).status);
        assertEquals(1, count("snapshots"));
        assertEquals(1, count("ucost_operations"));
    }
}
