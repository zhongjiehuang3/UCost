package com.ucost;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicit disposable-database check; never runs automatically or accepts a production DB. */
public final class MysqlValidation {
    static final String PAYLOAD =
            "{\"meta\":{\"productLinksVersion\":1},\"products\":[],\"materials\":[],\"labor\":[],\"extras\":[],\"pools\":[]}";

    private static void check(boolean pass, String detail) {
        if (!pass) throw new AssertionError(detail);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2)
            throw new IllegalArgumentException(
                    "Supply private disposable test configuration and optional verify phase");
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(Path.of(args[0]))) {
            p.load(in);
        }
        String url = p.getProperty("url", "");
        if (!url.matches(
                "jdbc:mysql://127\\.0\\.0\\.1:(?:3306|23516|23517)/ucost_validation_[a-z0-9_]+(?:\\?.*)?"))
            throw new IllegalArgumentException(
                    "Only a local disposable validation database is allowed");
        Class.forName("com.mysql.cj.jdbc.Driver");
        ServerConfiguration settings = new ServerConfiguration(p);
        ApiServlet.Connections connections = settings::openConnection;
        if (args.length == 2) {
            if (!"survivor".equals(args[1]))
                throw new IllegalArgumentException("Unknown validation phase");
            try (Connection c = connections.open();
                    Statement q = c.createStatement()) {
                c.setAutoCommit(false);
                if (q.executeUpdate(
                                "UPDATE snapshots SET revision=revision+1 WHERE user_id=1 AND revision=4")
                        != 1)
                    throw new AssertionError(
                            "Survivor snapshot did not have the expected revision");
                c.commit();
                try (ResultSet rows =
                        q.executeQuery(
                                "SELECT revision,(SELECT COUNT(*) FROM ucost_operations) FROM snapshots WHERE user_id=1")) {
                    check(
                            rows.next() && rows.getLong(1) == 5 && rows.getInt(2) == 1,
                            "Survivor lost or duplicated a committed operation");
                }
            }
            System.out.println(
                    "PASS: isolated survivor used the authorized database and preserved the earlier operation.");
            return;
        }
        String generation;
        try (Connection c = connections.open();
                Statement s = c.createStatement()) {
            s.execute(
                    "CREATE TABLE users(id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,username VARCHAR(32) UNIQUE,password_salt VARBINARY(16),password_hash VARBINARY(32),password_iterations INT UNSIGNED,failed_attempts INT UNSIGNED NOT NULL DEFAULT 0,locked_until DATETIME(6),session_version BIGINT UNSIGNED NOT NULL DEFAULT 1,created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6)) ENGINE=InnoDB");
            s.execute(
                    "CREATE TABLE snapshots(user_id BIGINT UNSIGNED PRIMARY KEY,revision BIGINT UNSIGNED NOT NULL,payload JSON NOT NULL,updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE) ENGINE=InnoDB");
            s.execute("INSERT INTO users(id,username) VALUES(1,'disposable')");
            try (PreparedStatement insert =
                    c.prepareStatement(
                            "INSERT INTO snapshots(user_id,revision,payload) VALUES(1,3,?)")) {
                insert.setString(1, PAYLOAD);
                insert.executeUpdate();
            }
            SchemaMigration.migrate(c);
            try (ResultSet r = s.executeQuery("SELECT generation FROM users WHERE id=1")) {
                r.next();
                generation = r.getString(1);
            }
            SchemaMigration.migrate(c);
            try (ResultSet r = s.executeQuery("SELECT generation FROM users WHERE id=1")) {
                r.next();
                check(generation.equals(r.getString(1)), "Repeated migration changed identity");
            }
            try (ResultSet r = s.executeQuery("SELECT revision FROM snapshots WHERE user_id=1")) {
                r.next();
                check(r.getLong(1) == 3, "Migration changed revision");
            }
        }
        String operation = UUID.randomUUID().toString();
        AtomicBoolean dropAcknowledgement = new AtomicBoolean(true);
        ApiServlet.Connections uncertain =
                () -> {
                    Connection c = connections.open();
                    return (Connection)
                            java.lang.reflect.Proxy.newProxyInstance(
                                    MysqlValidation.class.getClassLoader(),
                                    new Class<?>[] {Connection.class},
                                    (proxy, method, values) -> {
                                        try {
                                            Object result = method.invoke(c, values);
                                            if (method.getName().equals("commit")
                                                    && dropAcknowledgement.getAndSet(false))
                                                throw new SQLException(
                                                        "Simulated lost commit acknowledgement");
                                            return result;
                                        } catch (
                                                java.lang.reflect.InvocationTargetException
                                                        failure) {
                                            throw failure.getCause();
                                        }
                                    });
                };
        HttpFixture.Response first =
                save(new ApiServlet(settings, uncertain), generation, operation, PAYLOAD);
        check(first.status == 503, "Commit acknowledgement loss must report unknown failure");
        HttpFixture.Response retry =
                save(new ApiServlet(settings, connections), generation, operation, PAYLOAD);
        check(
                retry.status == 200 && retry.json().path("revision").asLong() == 4,
                "Retry did not recover original committed result");
        check(
                save(
                                        new ApiServlet(settings, connections),
                                        generation,
                                        operation,
                                        PAYLOAD.replace(
                                                "\"meta\":{\"productLinksVersion\":1}",
                                                "\"meta\":{\"productLinksVersion\":1,\"company\":\"changed\"}"))
                                .status
                        == 409,
                "Changed payload reused operation");
        check(
                save(
                                        new ApiServlet(settings, connections),
                                        UUID.randomUUID().toString(),
                                        UUID.randomUUID().toString(),
                                        PAYLOAD)
                                .status
                        == 401,
                "Wrong generation was authorized");
        try (Connection c = connections.open();
                ResultSet r =
                        c.createStatement()
                                .executeQuery(
                                        "SELECT revision,(SELECT COUNT(*) FROM ucost_operations) FROM snapshots WHERE user_id=1")) {
            r.next();
            check(r.getLong(1) == 4 && r.getInt(2) == 1, "Operation duplicated snapshot write");
        }
        System.out.println(
                "PASS: MySQL migration preserves existing snapshot and stable identity; repeated migration; commit-ack loss replay; payload binding; stale generation rejected; one durable result.");
    }

    private static HttpFixture.Response save(
            ApiServlet api, String generation, String operation, String payload) throws Exception {
        HttpFixture.Session session = new HttpFixture.Session(1);
        session.attributes.put("generation", generation);
        HttpFixture.Request request =
                new HttpFixture.Request("/data", session)
                        .json(
                                "{\"operationId\":\""
                                        + operation
                                        + "\",\"revision\":3,\"data\":"
                                        + payload
                                        + "}");
        HttpFixture.Response response = new HttpFixture.Response();
        api.doPost(request.value, response.value);
        return response;
    }
}
