package com.ucost;

import org.junit.jupiter.api.Test;
import java.sql.*;
import java.util.Properties;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class HttpAdmissionTest {
    private static ServerConfiguration pooled(boolean passive) {
        Properties p = new Properties();
        p.setProperty("server.id", "1");
        p.setProperty("coordinator.mode", passive ? "passive" : "active");
        p.setProperty("db.deployment", "single-database");
        p.setProperty("db.mysqlUuid", "11111111-1111-4111-8111-111111111111");
        p.setProperty("db.single.transport", "local-or-verified-ssh-tunnel");
        p.setProperty("db.single.mysqlPort", "332");
        p.setProperty("url", "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("replication.enabled", "true");
        p.setProperty("atomic.migrationId", "22222222-2222-4222-8222-222222222222");
        p.setProperty("idempotency.secret", "synthetic-idempotency-secret-with-adequate-length");
        p.setProperty("cluster.health.token", "synthetic-recovery-token-with-adequate-length");
        p.setProperty("db.single.pool.enabled", "true");
        return new ServerConfiguration(p);
    }

    @Test
    void exhaustedPoolAdmissionRejectsBeforeAnySessionSqlAndPreservesSession() throws Exception {
        ServerConfiguration c = pooled(true);
        Semaphore slots = new Semaphore(0);
        AtomicInteger opens = new AtomicInteger();
        ApiServlet servlet =
                new ApiServlet(
                        c,
                        () -> {
                            opens.incrementAndGet();
                            throw new SQLException("unexpected");
                        },
                        slots);
        HttpFixture.Session session = new HttpFixture.Session(1);
        HttpFixture.Request request = new HttpFixture.Request("/data", session);
        HttpFixture.Response response = new HttpFixture.Response();
        try {
            long start = System.nanoTime();
            servlet.service(request.value, response.value);
            assertTrue((System.nanoTime() - start) / 1_000_000 < 250);
            assertEquals(429, response.status);
            assertEquals("SERVER_BUSY", response.json().path("code").asText());
            assertEquals("NOT_STARTED", response.json().path("dispatchState").asText());
            assertEquals("1", response.headers.get("Retry-After"));
            assertFalse(response.json().has("operationStatus"));
            assertEquals(0, opens.get());
            assertFalse(session.invalidated);
            assertEquals(0, slots.availablePermits());
        } finally {
            c.close();
        }
    }

    @Test
    void productionSlotsAreSharedAcrossServletInstances() throws Exception {
        ServerConfiguration c = pooled(true);
        java.lang.reflect.Field field = ApiServlet.class.getDeclaredField("BUSINESS_SLOTS");
        field.setAccessible(true);
        Semaphore slots = (Semaphore) field.get(null);
        assertTrue(slots.tryAcquire(3));
        try {
            ApiServlet first =
                    new ApiServlet(
                            c,
                            () -> {
                                throw new SQLException("unexpected");
                            });
            ApiServlet second =
                    new ApiServlet(
                            c,
                            () -> {
                                throw new SQLException("unexpected");
                            });
            HttpFixture.Response a = new HttpFixture.Response(), b = new HttpFixture.Response();
            first.service(
                    new HttpFixture.Request("/data", new HttpFixture.Session(1)).value, a.value);
            second.service(new HttpFixture.Request("/session", null).value, b.value);
            assertEquals(429, a.status);
            assertEquals(429, b.status);
            assertEquals("NOT_STARTED", b.json().path("dispatchState").asText());
        } finally {
            slots.release(3);
            c.close();
        }
    }

    @Test
    void onlyReadOnlyHealthRoutesBypassBusinessSlots() throws Exception {
        ServerConfiguration c = pooled(true);
        ApiServlet servlet =
                new ApiServlet(
                        c,
                        () -> {
                            throw new SQLException("unexpected");
                        },
                        new Semaphore(0));
        try {
            HttpFixture.Request identity = new HttpFixture.Request("/server", null);
            HttpFixture.Response ok = new HttpFixture.Response();
            servlet.service(identity.value, ok.value);
            assertEquals(200, ok.status);
            assertEquals(1, ok.json().path("serverId").asInt());
            HttpFixture.Request health = new HttpFixture.Request("/cluster-health", null);
            HttpFixture.Response unavailable = new HttpFixture.Response();
            servlet.service(health.value, unavailable.value);
            assertEquals(503, unavailable.status);
            HttpFixture.Request post = new HttpFixture.Request("/server", null);
            post.method = "POST";
            HttpFixture.Response rejected = new HttpFixture.Response();
            servlet.service(post.value, rejected.value);
            assertEquals(429, rejected.status);
        } finally {
            c.close();
        }
    }

    @Test
    void acceptedRequestWithUnavailableDatabaseStillReturns503AndReleasesSlot() throws Exception {
        ServerConfiguration c = pooled(true);
        Semaphore slots = new Semaphore(1);
        HttpFixture.Session session = new HttpFixture.Session(1);
        ApiServlet servlet =
                new ApiServlet(
                        c,
                        () -> {
                            throw new SQLException("unexpected");
                        },
                        slots);
        HttpFixture.Response response = new HttpFixture.Response();
        try {
            servlet.service(new HttpFixture.Request("/data", session).value, response.value);
            assertEquals(503, response.status);
            assertFalse(session.invalidated);
            assertEquals(1, slots.availablePermits());
        } finally {
            c.close();
        }
    }

    @Test
    void servletFailureStillReleasesBusinessSlot() throws Exception {
        ServerConfiguration c = pooled(true);
        Semaphore slots = new Semaphore(1);
        AtomicInteger methodCalls = new AtomicInteger();
        ApiServlet servlet =
                new ApiServlet(
                        c,
                        () -> {
                            throw new SQLException("unexpected");
                        },
                        slots);
        jakarta.servlet.http.HttpServletRequest request =
                (jakarta.servlet.http.HttpServletRequest)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class[] {jakarta.servlet.http.HttpServletRequest.class},
                                (o, m, a) -> {
                                    if (m.getName().equals("getMethod")) {
                                        if (methodCalls.incrementAndGet() == 1) return "GET";
                                        throw new IllegalStateException("synthetic");
                                    }
                                    if (m.getName().equals("getServletPath")) return "/api";
                                    if (m.getName().equals("getPathInfo")) return "/data";
                                    return null;
                                });
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> servlet.service(request, new HttpFixture.Response().value));
            assertEquals(1, slots.availablePermits());
        } finally {
            c.close();
        }
    }

    @Test
    void sessionSqlFailureReturns503WithoutInvalidatingAnOtherwiseValidSession() throws Exception {
        ServerConfiguration c = new ServerConfiguration(new Properties());
        AtomicInteger opens = new AtomicInteger();
        ApiServlet servlet =
                new ApiServlet(
                        c,
                        () -> {
                            opens.incrementAndGet();
                            throw new SQLTransientConnectionException("synthetic exhausted pool");
                        });
        HttpFixture.Session session = new HttpFixture.Session(1);
        HttpFixture.Response response = new HttpFixture.Response();
        servlet.doGet(new HttpFixture.Request("/session", session).value, response.value);
        assertEquals(503, response.status);
        assertEquals(1, opens.get());
        assertFalse(session.invalidated);
    }
}
