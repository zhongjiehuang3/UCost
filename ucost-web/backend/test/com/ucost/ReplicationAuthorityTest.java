package com.ucost;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ReplicationAuthorityTest {
    @Test
    void replicatedConfigurationRequiresPrivateDatabaseAndObserver() {
        Properties p = new Properties();
        p.setProperty("replication.enabled", "true");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(p));
        p.setProperty("cluster.health.token", "test-only-replication-authority-token-32-plus");
        p.setProperty("cluster.authority.url", "http://127.0.0.1:9411/authority");
        p.setProperty("cluster.health.url", "http://127.0.0.1:9411/authority");
        p.setProperty("cluster.health.required", "true");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("atomic.migrationId", "11111111-1111-4111-8111-111111111111");
        p.setProperty("idempotency.secret", "test-only-operation-identity-secret-32-plus");
        assertDoesNotThrow(() -> new ServerConfiguration(p));
        p.setProperty("url", "jdbc:mysql://example.invalid:3306/ucost_app?x=1");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(p));
    }

    @Test
    void connectionMustMatchAuthenticatedWriter() throws Exception {
        String uuid = "11111111-1111-4111-8111-111111111111",
                token = "test-only-replication-authority-token-32-plus";
        AtomicInteger code = new AtomicInteger(204);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/authority",
                exchange -> {
                    assertEquals(
                            "Bearer " + token,
                            exchange.getRequestHeaders().getFirst("Authorization"));
                    exchange.getResponseHeaders().set("X-Four-Project-MySQL-UUID", uuid);
                    exchange.sendResponseHeaders(code.get(), -1);
                    exchange.close();
                });
        server.start();
        try {
            var authority =
                    ReplicationAuthority.authority(
                            "http://127.0.0.1:" + server.getAddress().getPort() + "/authority",
                            token);
            ReplicationAuthority.verify(connection(uuid), authority, token);
            assertThrows(
                    SQLException.class,
                    () ->
                            ReplicationAuthority.verify(
                                    connection("22222222-2222-4222-8222-222222222222"),
                                    authority,
                                    token));
            assertThrows(
                    SQLException.class,
                    () ->
                            ReplicationAuthority.verify(
                                    connection(uuid, 0, "AFTER"), authority, token));
            assertThrows(
                    SQLException.class,
                    () ->
                            ReplicationAuthority.verify(
                                    connection(uuid, 1, "EVENTUAL"), authority, token));
            code.set(503);
            assertThrows(
                    SQLException.class,
                    () -> ReplicationAuthority.verify(connection(uuid), authority, token));
        } finally {
            server.stop(0);
        }
    }

    private static Connection connection(String identity) {
        return connection(identity, 1, "AFTER");
    }

    private static Connection connection(String identity, int binlog, String consistency) {
        AtomicBoolean first = new AtomicBoolean(true);
        ResultSet rows =
                (ResultSet)
                        Proxy.newProxyInstance(
                                ReplicationAuthorityTest.class.getClassLoader(),
                                new Class[] {ResultSet.class},
                                (p, m, a) ->
                                        switch (m.getName()) {
                                            case "next" -> first.getAndSet(false);
                                            case "getString" ->
                                                    ((Integer) a[0]) == 1 ? identity : consistency;
                                            case "getInt" -> binlog;
                                            default -> null;
                                        });
        Statement statement =
                (Statement)
                        Proxy.newProxyInstance(
                                ReplicationAuthorityTest.class.getClassLoader(),
                                new Class[] {Statement.class},
                                (p, m, a) -> m.getName().equals("executeQuery") ? rows : null);
        return (Connection)
                Proxy.newProxyInstance(
                        ReplicationAuthorityTest.class.getClassLoader(),
                        new Class[] {Connection.class},
                        (p, m, a) -> m.getName().equals("createStatement") ? statement : null);
    }
}
