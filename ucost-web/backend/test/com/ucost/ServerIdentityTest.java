package com.ucost;

import java.sql.SQLException;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerIdentityTest {
    @Test
    void returnsOnlyConfiguredNumberWithoutDatabaseCookieOrSession() throws Exception {
        for (String id : new String[] {"1", "2", "3", "10"}) {
            Properties properties = new Properties();
            properties.setProperty("server.id", id);
            properties.setProperty("password", "must-not-be-public");
            ApiServlet api =
                    new ApiServlet(
                            new ServerConfiguration(properties),
                            () -> {
                                throw new AssertionError("Identity must not open database");
                            });
            HttpFixture.Request request = new HttpFixture.Request("/server", null);
            HttpFixture.Response response = new HttpFixture.Response();
            api.doGet(request.value, response.value);
            assertEquals(200, response.status);
            assertEquals(1, response.json().size());
            assertEquals(Integer.parseInt(id), response.json().get("serverId").intValue());
            assertEquals("no-store", response.headers.get("Cache-Control"));
            assertFalse(response.headers.containsKey("Set-Cookie"));
            assertEquals(0, request.sessionsCreated);
        }
    }

    @Test
    void missingIdentityNeverGuessesOne() throws Exception {
        ApiServlet api = new ApiServlet();
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/server", null).value, response.value);
        assertEquals(503, response.status);
        assertFalse(response.json().has("serverId"));
        Properties properties = new Properties();
        properties.setProperty("server.id", "01");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(properties));
    }

    @Test
    void permitsOnlyExplicitSecureOrigins() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("public.origins", "https://ucost.example,https://ucost-2.example");
        ServerConfiguration configuration = new ServerConfiguration(properties);
        assertTrue(configuration.allowsOrigin("https://ucost-2.example"));
        assertFalse(configuration.allowsOrigin("https://ucost-2.example.evil.invalid"));
        assertFalse(configuration.allowsOrigin(null));
        assertFalse(configuration.allowsOrigin(ServerConfiguration.DEFAULT_ORIGIN));
        for (String origin :
                new String[] {
                    "*",
                    "http://ucost.example",
                    "https://ucost.example/path",
                    "https://name@ucost.example",
                    "https://ucost.example?debug=true"
                }) {
            properties.setProperty("public.origins", origin);
            assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(properties));
        }
        HttpFixture.Session session = new HttpFixture.Session();
        HttpFixture.Request request = new HttpFixture.Request("/cookie/disable", session);
        request.origin = "https://ucost-2.example";
        HttpFixture.Response response = new HttpFixture.Response();
        new ApiServlet(
                        configuration,
                        () -> {
                            throw new SQLException();
                        })
                .doPost(request.value, response.value);
        assertEquals(200, response.status);
        assertTrue(session.invalidated);
    }

    @Test
    void defaultsKeepOriginalOriginAndRejectAlternateOrigin() {
        ServerConfiguration configuration = new ServerConfiguration(new Properties());
        assertTrue(configuration.allowsOrigin(ServerConfiguration.DEFAULT_ORIGIN));
        assertFalse(configuration.allowsOrigin("https://unconfigured.example"));
    }

    @Test
    void passiveNodeFailsClosedWithoutTouchingDatabaseButKeepsItsIdentity() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("coordinator.mode", "passive");
        properties.setProperty("server.id", "2");
        ApiServlet api =
                new ApiServlet(
                        new ServerConfiguration(properties),
                        () -> {
                            throw new AssertionError("Passive node must never open database");
                        });
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/server", null).value, response.value);
        assertEquals(2, response.json().get("serverId").intValue());
        for (String path : new String[] {"/session", "/data", "/cluster-health"}) {
            response = new HttpFixture.Response();
            api.doGet(new HttpFixture.Request(path, null).value, response.value);
            assertEquals(503, response.status);
            assertEquals(ClusterHealth.FAILURE_MESSAGE, response.json().get("message").textValue());
        }
        response = new HttpFixture.Response();
        api.doPost(
                new HttpFixture.Request("/register", new HttpFixture.Session()).value,
                response.value);
        assertEquals(503, response.status);
    }

    @Test
    void requiredHealthWithoutPrivateGateFailsClosed() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("cluster.health.required", "true");
        ApiServlet api =
                new ApiServlet(
                        new ServerConfiguration(properties),
                        () -> {
                            throw new AssertionError("Unhealthy cluster must not open database");
                        });
        HttpFixture.Response response = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/cluster-health", null).value, response.value);
        assertEquals(503, response.status);
        assertEquals("unavailable", response.json().get("status").textValue());
        assertEquals(ClusterHealth.FAILURE_MESSAGE, response.json().get("message").textValue());
    }
}
