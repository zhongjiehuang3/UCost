package com.ucost;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real H2 SQL for local account/result atomicity; GR/authority are tested separately. */
class AtomicAccountServiceTest {
    String url;
    ServerConfiguration configuration;
    static final String PASSWORD = "not-a-real-account-password",
            NEXT = "not-a-real-replacement-password";

    @BeforeEach
    void setup() throws Exception {
        url = "jdbc:h2:mem:auth_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1";
        Properties p = new Properties();
        p.setProperty("idempotency.secret", "test-only-account-idempotency-secret-at-least32");
        configuration = new ServerConfiguration(p);
        try (Connection c = open();
                Statement s = c.createStatement()) {
            s.execute(
                    "CREATE TABLE users(id BIGINT AUTO_INCREMENT PRIMARY KEY,username VARCHAR(32) UNIQUE,password_salt VARBINARY(16),password_hash VARBINARY(32),password_iterations INT,failed_attempts INT DEFAULT 0,locked_until TIMESTAMP,session_version BIGINT DEFAULT 1,identity_shard SMALLINT,generation CHAR(36))");
            s.execute(
                    "CREATE TABLE ucost_auth_operations(operation_id CHAR(36) PRIMARY KEY,action VARCHAR(16),actor_key VARCHAR(100),request_hash CHAR(64),status_code INT,result_json VARCHAR)");
        }
    }

    Connection open() throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    AtomicAccountService service(ApiServlet.Connections connections) {
        return new AtomicAccountService(configuration, connections);
    }

    ObjectNode request(String id) {
        return AtomicAccountService.JSON
                .createObjectNode()
                .put("operationId", id)
                .put("username", "alice")
                .put("password", PASSWORD);
    }

    long count(String table) throws SQLException {
        try (Connection c = open();
                ResultSet r = c.createStatement().executeQuery("SELECT COUNT(*) FROM " + table)) {
            r.next();
            return r.getLong(1);
        }
    }

    @Test
    void lostCommitAcknowledgmentReplaysRegistrationOnceAndNeverStoresPasswordInReceipt()
            throws Exception {
        AtomicBoolean once = new AtomicBoolean(true);
        String id = UUID.randomUUID().toString();
        ApiServlet.Connections uncertain =
                () -> {
                    Connection c = open();
                    return (Connection)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {Connection.class},
                                    (p, m, a) -> {
                                        try {
                                            Object result = m.invoke(c, a);
                                            if (m.getName().equals("commit")
                                                    && once.getAndSet(false))
                                                throw new SQLTransientConnectionException(
                                                        "Synthetic lost ACK", "08007");
                                            return result;
                                        } catch (InvocationTargetException e) {
                                            throw e.getCause();
                                        }
                                    });
                };
        assertThrows(
                SQLException.class, () -> service(uncertain).run("register", request(id), null));
        assertEquals(201, service(this::open).run("register", request(id), null).status());
        assertEquals(1, count("users"));
        assertEquals(1, count("ucost_auth_operations"));
        try (Connection c = open();
                ResultSet r =
                        c.createStatement()
                                .executeQuery(
                                        "SELECT request_hash,result_json FROM ucost_auth_operations")) {
            r.next();
            assertEquals(64, r.getString(1).length());
            assertFalse(r.getString(2).contains(PASSWORD));
        }
    }

    @Test
    void changedPayloadAndDifferentActionCannotReuseCommittedIdentity() throws Exception {
        String id = UUID.randomUUID().toString();
        var service = service(this::open);
        assertEquals(201, service.run("register", request(id), null).status());
        assertEquals(
                409, service.run("register", request(id).put("password", NEXT), null).status());
        assertEquals(409, service.run("login", request(id), null).status());
        assertEquals(1, count("ucost_auth_operations"));
    }

    @Test
    void failureAfterUserInsertRollsBackUserAndReceiptTogether() throws Exception {
        ApiServlet.Connections fail =
                () -> {
                    Connection c = open();
                    return (Connection)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {Connection.class},
                                    (p, m, a) -> {
                                        if (m.getName().equals("prepareStatement")
                                                && ((String) a[0])
                                                        .startsWith(
                                                                "INSERT INTO ucost_auth_operations"))
                                            throw new SQLException("Synthetic record outage");
                                        try {
                                            return m.invoke(c, a);
                                        } catch (InvocationTargetException e) {
                                            throw e.getCause();
                                        }
                                    });
                };
        assertThrows(
                SQLException.class,
                () -> service(fail).run("register", request(UUID.randomUUID().toString()), null));
        assertEquals(0, count("users"));
        assertEquals(0, count("ucost_auth_operations"));
    }

    @Test
    void passwordReplayDoesNotIncrementVersionAgainAndOldLoginCannotResurrectSession()
            throws Exception {
        var service = service(this::open);
        service.run("register", request(UUID.randomUUID().toString()), null);
        String login = UUID.randomUUID().toString();
        var signed = service.run("login", request(login), null);
        assertEquals(200, signed.status());
        assertNotNull(signed.principal());
        String change = UUID.randomUUID().toString();
        ObjectNode input =
                AtomicAccountService.JSON
                        .createObjectNode()
                        .put("operationId", change)
                        .put("currentPassword", PASSWORD)
                        .put("newPassword", NEXT);
        assertEquals(200, service.run("password", input, signed.principal()).status());
        assertEquals(200, service.run("password", input, signed.principal()).status());
        try (Connection c = open();
                ResultSet r =
                        c.createStatement().executeQuery("SELECT session_version FROM users")) {
            r.next();
            assertEquals(2, r.getLong(1));
        }
        var old = service.run("login", request(login), null);
        assertEquals(401, old.status());
        assertNull(old.principal());
        assertEquals(
                200,
                service.run(
                                "login",
                                request(UUID.randomUUID().toString()).put("password", NEXT),
                                null)
                        .status());
    }

    @Test
    void anUnknownUserRetryProducesOneDurableFailureWithoutASecondAttemptRecord() throws Exception {
        String id = UUID.randomUUID().toString();
        var service = service(this::open);
        assertEquals(401, service.run("login", request(id), null).status());
        assertEquals(401, service.run("login", request(id), null).status());
        assertEquals(1, count("ucost_auth_operations"));
    }

    @Test
    void loginReportsAFixedTenMinuteDeadlineAndExpiredSessionsCannotBeRestored() throws Exception {
        assertEquals(
                201,
                service(this::open)
                        .run("register", request(UUID.randomUUID().toString()), null)
                        .status());
        ApiServlet api = new ApiServlet(configuration, this::open);
        HttpFixture.Session session = new HttpFixture.Session();
        HttpFixture.Request login =
                new HttpFixture.Request("/login", session)
                        .json(request(UUID.randomUUID().toString()).toString());
        HttpFixture.Response signedIn = new HttpFixture.Response();
        api.doPost(login.value, signedIn.value);
        assertEquals(200, signedIn.status);
        long deadline = signedIn.json().path("expiresAt").asLong();
        long remaining = deadline - signedIn.json().path("serverTime").asLong();
        assertTrue(remaining > 599000 && remaining <= 600000);

        session.lastAccessed = System.currentTimeMillis() + 600000;
        HttpFixture.Response restored = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/session", session).value, restored.value);
        assertEquals("alice", restored.json().path("username").asText());
        assertEquals(deadline, restored.json().path("expiresAt").asLong());

        session.attributes.put("authExpiresAt", System.currentTimeMillis() - 1);
        HttpFixture.Response forbidden = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/data", session).value, forbidden.value);
        assertEquals(401, forbidden.status);
        HttpFixture.Response guest = new HttpFixture.Response();
        api.doGet(new HttpFixture.Request("/session", session).value, guest.value);
        assertTrue(session.invalidated);
        assertTrue(guest.json().path("username").isNull());
        assertFalse(guest.json().has("expiresAt"));
    }
}
