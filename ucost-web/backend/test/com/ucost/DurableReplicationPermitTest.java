package com.ucost;

import com.sun.net.httpserver.HttpServer;
import java.net.URI;
import java.net.InetSocketAddress;
import java.sql.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class DurableReplicationPermitTest {
    final String uuid = "11111111-1111-4111-8111-111111111111",
            token = "test-only-durable-authority-token-not-production";
    final String boot = "33333333-3333-4333-8333-333333333333";
    HttpServer server;
    URI url;
    AtomicReference<String> view = new AtomicReference<>("view-1"),
            mode = new AtomicReference<>("dual"),
            confirmed = new AtomicReference<>("dual");
    AtomicBoolean complete = new AtomicBoolean(true);
    AtomicReference<String> body = new AtomicReference<>();
    AtomicReference<String> missingConfirmation = new AtomicReference<>(),
            changedConfirmation = new AtomicReference<>(),
            duplicateConfirmation = new AtomicReference<>(),
            duplicateAuthority = new AtomicReference<>();

    private Map<String, String> headers() {
        return Map.of(
                "MySQL-UUID",
                uuid,
                "View-ID",
                view.get(),
                "Epoch",
                "7",
                "Mode",
                mode.get(),
                "Membership",
                "a".repeat(64),
                "Permit",
                "b".repeat(64),
                "Controller-Boot-ID",
                boot);
    }

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/authority",
                e -> {
                    if (!("Bearer " + token)
                            .equals(e.getRequestHeaders().getFirst("Authorization"))) {
                        e.sendResponseHeaders(403, -1);
                        e.close();
                        return;
                    }
                    e.getResponseHeaders().set("X-Four-Project-MySQL-UUID", uuid);
                    if (complete.get())
                        headers()
                                .forEach(
                                        (key, value) -> {
                                            e.getResponseHeaders()
                                                    .set("X-Four-Project-" + key, value);
                                            if (key.equals(duplicateAuthority.get()))
                                                e.getResponseHeaders()
                                                        .add("X-Four-Project-" + key, value);
                                        });
                    e.sendResponseHeaders(204, -1);
                    e.close();
                });
        server.createContext(
                "/confirm",
                e -> {
                    body.set(
                            new String(
                                    e.getRequestBody().readAllBytes(),
                                    java.nio.charset.StandardCharsets.UTF_8));
                    headers()
                            .forEach(
                                    (key, value) -> {
                                        if (!key.equals(missingConfirmation.get()))
                                            e.getResponseHeaders()
                                                    .set(
                                                            "X-Four-Project-" + key,
                                                            key.equals(changedConfirmation.get())
                                                                    ? "different-grant"
                                                                    : value);
                                        if (key.equals(duplicateConfirmation.get()))
                                            e.getResponseHeaders()
                                                    .add("X-Four-Project-" + key, value);
                                    });
                    e.getResponseHeaders().set("X-Four-Project-Durability", confirmed.get());
                    if ("Durability".equals(duplicateConfirmation.get()))
                        e.getResponseHeaders().add("X-Four-Project-Durability", confirmed.get());
                    e.sendResponseHeaders(204, -1);
                    e.close();
                });
        server.start();
        url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/authority");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void uuidOnlyLegacyObserverCannotAuthorizeAtomicTransactions() {
        complete.set(false);
        assertThrows(SQLException.class, () -> DurableReplicationPermit.acquire(url, token));
    }

    @Test
    void viewOrModeChangeInvalidatesTheCapturedGrant() throws Exception {
        var p = DurableReplicationPermit.acquire(url, token);
        p.same();
        view.set("view-2");
        assertThrows(SQLException.class, p::same);
        view.set("view-1");
        mode.set("single");
        assertThrows(SQLException.class, p::same);
    }

    @Test
    void confirmationBindsOriginalPermitOperationAndExactGtidSet() throws Exception {
        var p = DurableReplicationPermit.acquire(url, token);
        assertEquals("dual", p.confirm(connection(uuid + ":1-7"), uuid));
        var json = AtomicAccountService.JSON.readTree(body.get());
        assertEquals(p.fields.get("Permit"), json.path("permit").asText());
        assertEquals(uuid, json.path("operationId").asText());
        assertEquals(uuid + ":1-7", json.path("gtidSet").asText());
    }

    @Test
    void dualGrantCannotBeAcknowledgedAsSingleAndEmptyGtidCannotSucceed() throws Exception {
        var p = DurableReplicationPermit.acquire(url, token);
        confirmed.set("single");
        assertThrows(SQLException.class, () -> p.confirm(connection(uuid + ":1"), uuid));
        assertThrows(SQLException.class, () -> p.confirm(connection(""), uuid));
        mode.set("single");
        assertEquals(
                "single",
                DurableReplicationPermit.acquire(url, token)
                        .confirm(connection(uuid + ":1"), uuid));
    }

    @Test
    void missingOrSwappedConfirmationHeaderCannotAcknowledgeTheOriginalGrant() throws Exception {
        var permit = DurableReplicationPermit.acquire(url, token);
        for (String field : headers().keySet()) {
            missingConfirmation.set(field);
            assertThrows(
                    SQLException.class, () -> permit.confirm(connection(uuid + ":1"), uuid), field);
            missingConfirmation.set(null);
            changedConfirmation.set(field);
            assertThrows(
                    SQLException.class, () -> permit.confirm(connection(uuid + ":1"), uuid), field);
            changedConfirmation.set(null);
        }
        assertEquals("dual", permit.confirm(connection(uuid + ":1"), uuid));
    }

    @Test
    void privateBearerRequestsNeverUseAnInheritedProxyAndExternalEndpointsAreRejected()
            throws Exception {
        java.net.ProxySelector previous = java.net.ProxySelector.getDefault();
        AtomicInteger selected = new AtomicInteger();
        java.net.ProxySelector.setDefault(
                new java.net.ProxySelector() {
                    public List<java.net.Proxy> select(URI value) {
                        selected.incrementAndGet();
                        return List.of(
                                new java.net.Proxy(
                                        java.net.Proxy.Type.HTTP,
                                        new InetSocketAddress("127.0.0.1", 9)));
                    }

                    public void connectFailed(
                            URI value,
                            java.net.SocketAddress address,
                            java.io.IOException failure) {}
                });
        try {
            var permit = DurableReplicationPermit.acquire(url, token);
            assertEquals("dual", permit.confirm(connection(uuid + ":1"), uuid));
            assertEquals(0, selected.get());
            for (String invalid :
                    List.of(
                            "http://example.invalid:941/authority",
                            url + "?secret=query",
                            url + "#fragment",
                            "http://user@127.0.0.1:" + url.getPort() + "/authority"))
                assertThrows(
                        SQLException.class,
                        () -> DurableReplicationPermit.acquire(URI.create(invalid), token));
            assertEquals(0, selected.get());
        } finally {
            java.net.ProxySelector.setDefault(previous);
        }
    }

    @Test
    void duplicateAuthorityAndConfirmationHeadersFailClosed() throws Exception {
        var permit = DurableReplicationPermit.acquire(url, token);
        for (String field : headers().keySet()) {
            duplicateAuthority.set(field);
            assertThrows(SQLException.class, () -> DurableReplicationPermit.acquire(url, token));
            duplicateAuthority.set(null);
            duplicateConfirmation.set(field);
            assertThrows(SQLException.class, () -> permit.confirm(connection(uuid + ":1"), uuid));
            duplicateConfirmation.set(null);
        }
        duplicateConfirmation.set("Durability");
        assertThrows(SQLException.class, () -> permit.confirm(connection(uuid + ":1"), uuid));
    }

    private Connection connection(String gtid) {
        return (Connection)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (p, m, a) ->
                                m.getName().equals("createStatement")
                                        ? Proxy.newProxyInstance(
                                                getClass().getClassLoader(),
                                                new Class<?>[] {Statement.class},
                                                (q, f, b) -> {
                                                    if (!f.getName().equals("executeQuery"))
                                                        return null;
                                                    AtomicBoolean first = new AtomicBoolean(true);
                                                    return Proxy.newProxyInstance(
                                                            getClass().getClassLoader(),
                                                            new Class<?>[] {ResultSet.class},
                                                            (r, g, c) ->
                                                                    switch (g.getName()) {
                                                                        case "next" ->
                                                                                first.getAndSet(
                                                                                        false);
                                                                        case "getString" -> gtid;
                                                                        default -> null;
                                                                    });
                                                })
                                        : null);
    }
}
