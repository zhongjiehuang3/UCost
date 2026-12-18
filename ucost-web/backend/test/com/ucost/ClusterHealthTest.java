package com.ucost;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClusterHealthTest {
    @Test
    void authenticatedPrivateGateReceivesOnlyConfiguredBearerToken() throws Exception {
        String token = java.util.UUID.randomUUID() + java.util.UUID.randomUUID().toString();
        AtomicInteger accepted = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/ready",
                exchange -> {
                    boolean authorized =
                            ("Bearer " + token)
                                    .equals(exchange.getRequestHeaders().getFirst("Authorization"));
                    if (authorized) accepted.incrementAndGet();
                    exchange.sendResponseHeaders(authorized ? 204 : 403, -1);
                    exchange.close();
                });
        server.start();
        try {
            Properties p = new Properties();
            p.setProperty("cluster.health.required", "true");
            p.setProperty(
                    "cluster.health.url",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/ready");
            assertFalse(ClusterHealth.ready(new ServerConfiguration(p)));
            p.setProperty("cluster.health.token", "incorrect");
            assertFalse(ClusterHealth.ready(new ServerConfiguration(p)));
            p.setProperty("cluster.health.token", token);
            assertTrue(ClusterHealth.ready(new ServerConfiguration(p)));
            assertEquals(1, accepted.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void privateGateRequiresExactReadyResponseAndDoesNotFollowRedirects() throws Exception {
        AtomicInteger status = new AtomicInteger(204);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/ready",
                exchange -> {
                    exchange.getResponseHeaders().set("Location", "/ready");
                    exchange.sendResponseHeaders(status.get(), -1);
                    exchange.close();
                });
        server.start();
        try {
            Properties p = new Properties();
            p.setProperty("cluster.health.required", "true");
            p.setProperty(
                    "cluster.health.url",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/ready");
            ServerConfiguration settings = new ServerConfiguration(p);
            assertTrue(ClusterHealth.ready(settings));
            for (int code : new int[] {200, 302, 401, 503}) {
                status.set(code);
                assertFalse(ClusterHealth.ready(settings));
            }
            status.set(204);
            assertTrue(ClusterHealth.ready(settings));
        } finally {
            server.stop(0);
        }
    }
}
