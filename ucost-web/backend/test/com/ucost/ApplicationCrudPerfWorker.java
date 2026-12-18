package com.ucost;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.lang.reflect.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.SSLSocket;
import java.net.URI;
import java.net.URLDecoder;

/** Same bounded component worker runs against old/new application classes. */
public final class ApplicationCrudPerfWorker {
    private static String stage = "configuration";
    private final Properties properties = new Properties();
    private final ServerConfiguration config;
    private final UUID namespace;
    private final String username, password;
    private final HttpFixture.Session session = new HttpFixture.Session();
    private final ApiServlet servlet;
    private final ArrayNode timings = AtomicAccountService.JSON.createArrayNode();
    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicBoolean rollbackOnce = new AtomicBoolean();

    private ApplicationCrudPerfWorker(Path file, UUID namespace) throws Exception {
        require(
                Runtime.version().feature() == 21
                        && Runtime.getRuntime().maxMemory() <= 170L * 1024 * 1024
                        && file.isAbsolute()
                        && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && !Files.isSymbolicLink(file)
                        && Files.getPosixFilePermissions(file)
                                .equals(PosixFilePermissions.fromString("rw-------"))
                        && Files.getOwner(file).getName().equals(System.getProperty("user.name")));
        try (var input = Files.newInputStream(file)) {
            properties.load(input);
        }
        require(
                properties
                                .getProperty("url", "")
                                .matches(
                                        "jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/ucost_validation_atomic[?].*")
                        && "true".equals(properties.getProperty("replication.enabled"))
                        && "atomic".equals(properties.getProperty("transaction.backend")));
        tlsPolicy(properties.getProperty("url"));
        this.namespace = namespace;
        username = "p-" + namespace.toString().replace("-", "").substring(0, 24);
        password = UUID.randomUUID().toString();
        config = new ServerConfiguration(properties);
        stage = "transport";
        try (Connection c = physical()) {
            transport(c);
        }
        stage = "recovery";
        config.verifyRecovery();
        servlet =
                new ApiServlet(
                        config,
                        () -> {
                            connections.incrementAndGet();
                            Connection c = config.openConnection();
                            return (Connection)
                                    Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class[] {Connection.class},
                                            (p, m, a) -> {
                                                if (m.getName().equals("commit")
                                                        && rollbackOnce.compareAndSet(true, false))
                                                    throw new SQLException(
                                                            "Synthetic precommit rollback");
                                                try {
                                                    return m.invoke(c, a);
                                                } catch (InvocationTargetException failure) {
                                                    throw failure.getCause();
                                                }
                                            });
                        });
    }

    private static void require(boolean value) throws SQLException {
        if (!value) throw new SQLException("Synthetic scope or assertion failed");
    }

    private static void tlsPolicy(String url) throws Exception {
        Map<String, String> values = new HashMap<>();
        for (String item : URI.create(url.substring(5)).getRawQuery().split("&")) {
            String[] pair = item.split("=", 2);
            String key = pair[0].toLowerCase(Locale.ROOT);
            require(!values.containsKey(key));
            values.put(
                    key,
                    pair.length == 2 ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8) : "");
        }
        require(
                "VERIFY_IDENTITY".equals(values.get("sslmode"))
                        && "TLSv1.3"
                                .equals(
                                        values.getOrDefault(
                                                "tlsversions", values.get("enabledtlsprotocols"))));
        URI trust = URI.create(Objects.requireNonNull(values.get("trustcertificatekeystoreurl")));
        require("file".equals(trust.getScheme()) && Files.isRegularFile(Path.of(trust)));
    }

    private UUID operation(String phase) {
        return UUID.nameUUIDFromBytes((namespace + ":" + phase).getBytes(StandardCharsets.UTF_8));
    }

    private Connection physical() throws SQLException {
        return DriverManager.getConnection(
                ServerConfiguration.atomicUrl(properties.getProperty("url")),
                properties.getProperty("user"),
                properties.getProperty("password"));
    }

    private static void transport(Connection c) throws Exception {
        require(
                c.getMetaData().getDatabaseProductVersion().equals("26.10.0")
                        && c.getMetaData()
                                .getDriverVersion()
                                .startsWith("mysql-connector-j-26.10.0 "));
        var mysql = c.unwrap(com.mysql.cj.jdbc.JdbcConnection.class);
        require(
                "VERIFY_IDENTITY"
                                .equals(
                                        String.valueOf(
                                                mysql.getPropertySet()
                                                        .getEnumProperty(
                                                                com.mysql.cj.conf.PropertyKey
                                                                        .sslMode)
                                                        .getValue()))
                        && mysql.getSession().isSSLEstablished());
        var socket =
                ((com.mysql.cj.NativeSession) mysql.getSession())
                        .getProtocol()
                        .getSocketConnection()
                        .getMysqlSocket();
        require(
                socket instanceof SSLSocket tls
                        && tls.getSession().getProtocol().equals("TLSv1.3"));
    }

    private ObjectNode account(String phase) {
        return AtomicAccountService.JSON
                .createObjectNode()
                .put("operationId", operation(phase).toString())
                .put("username", username)
                .put("password", password);
    }

    private ObjectNode snapshot(String phase, long revision, String marker, boolean product) {
        ObjectNode data = AtomicAccountService.JSON.createObjectNode();
        data.putObject("meta")
                .put("productLinksVersion", 1)
                .put("syntheticRun", namespace.toString())
                .put("marker", marker);
        for (String field : List.of("products", "materials", "labor", "extras", "pools"))
            data.putArray(field);
        if (product)
            ((ArrayNode) data.get("products"))
                    .addObject()
                    .put("id", "synthetic-product")
                    .put("name", marker);
        return AtomicAccountService.JSON
                .createObjectNode()
                .put("operationId", operation(phase).toString())
                .put("revision", revision)
                .set("data", data);
    }

    private HttpFixture.Response call(String phase, String path, JsonNode data, int expected)
            throws Exception {
        ReplicatedTransaction.clear();
        HttpFixture.Request request = new HttpFixture.Request(path, session);
        if (data != null) request.json(data.toString());
        stage = "crud:" + phase;
        request.origin =
                properties
                        .getProperty("public.origins", ServerConfiguration.DEFAULT_ORIGIN)
                        .split(",")[0]
                        .trim();
        HttpFixture.Response response = new HttpFixture.Response();
        int opened = connections.get();
        long start = System.nanoTime();
        try {
            if (data == null) servlet.doGet(request.value, response.value);
            else servlet.doPost(request.value, response.value);
            require(response.status == expected);
            if (expected >= 200 && expected < 300)
                require(
                        response.json().path("durability").asText().equals("dual")
                                && "dual"
                                        .equals(response.headers.get("X-Four-Project-Durability")));
            return response;
        } finally {
            timings.addObject()
                    .put("phase", phase)
                    .put("applicationMillis", (System.nanoTime() - start) / 1_000_000.0)
                    .put("connectionsOpened", connections.get() - opened)
                    .put("status", response.status);
            ReplicatedTransaction.clear();
        }
    }

    private void run() throws Exception {
        try (Connection c = physical();
                PreparedStatement q =
                        c.prepareStatement("SELECT COUNT(*) FROM users WHERE username=?")) {
            q.setString(1, username);
            try (ResultSet r = q.executeQuery()) {
                require(r.next() && r.getInt(1) == 0);
            }
        }
        try (Connection c = physical()) {
            for (String phase :
                    List.of("register", "login", "create", "edit", "delete", "rollback", "stale")) {
                String table =
                        Set.of("register", "login").contains(phase)
                                ? "ucost_auth_operations"
                                : "ucost_operations";
                try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT COUNT(*) FROM " + table + " WHERE operation_id=?")) {
                    q.setString(1, operation(phase).toString());
                    try (ResultSet r = q.executeQuery()) {
                        require(r.next() && r.getInt(1) == 0);
                    }
                }
            }
        }
        call("register", "/register", account("register"), 201);
        call("login", "/login", account("login"), 200);
        require(call("initial-read", "/data", null, 200).json().path("revision").asLong() == 0);
        ObjectNode create = snapshot("create", 0, "created", true),
                edit = snapshot("edit", 1, "edited", true),
                removed = snapshot("delete", 2, "deleted", false);
        require(call("create", "/data", create, 200).json().path("revision").asLong() == 1);
        require(
                call("read-created", "/data", null, 200).json().path("data").path("products").size()
                        == 1);
        require(call("edit", "/data", edit, 200).json().path("revision").asLong() == 2);
        require(call("edit-replay", "/data", edit, 200).json().path("revision").asLong() == 2);
        call("stale", "/data", snapshot("stale", 0, "must-not-save", true), 409);
        ObjectNode rollback = snapshot("rollback", 2, "retried-after-rollback", true);
        rollbackOnce.set(true);
        call("rollback", "/data", rollback, 503);
        require(call("read-rollback", "/data", null, 200).json().path("revision").asLong() == 2);
        require(
                call("rollback-retry", "/data", rollback, 200).json().path("revision").asLong()
                        == 3);
        removed.put("revision", 3);
        require(call("delete", "/data", removed, 200).json().path("revision").asLong() == 4);
        require(call("delete-replay", "/data", removed, 200).json().path("revision").asLong() == 4);
        require(
                call("read-deleted", "/data", null, 200)
                        .json()
                        .path("data")
                        .path("products")
                        .isEmpty());
    }

    private ObjectNode inspect() throws Exception {
        stage = "inspection";
        try (Connection c = physical()) {
            transport(c);
            c.setReadOnly(true);
            c.setAutoCommit(false);
            try {
                try (Statement q = c.createStatement();
                        ResultSet r = q.executeQuery("SELECT @@session.transaction_read_only")) {
                    require(r.next() && r.getInt(1) == 1);
                }
                ArrayNode rows = AtomicAccountService.JSON.createArrayNode();
                long id = -1;
                String generation = null;
                try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT id,username,session_version,identity_shard,generation FROM users WHERE username=?")) {
                    q.setString(1, username);
                    try (ResultSet r = q.executeQuery()) {
                        while (r.next()) {
                            id = r.getLong(1);
                            generation = r.getString(5);
                            ArrayNode row = rows.addArray();
                            for (int i = 1; i <= 5; i++) row.add(r.getString(i));
                        }
                    }
                }
                if (id >= 0) {
                    try (PreparedStatement q =
                            c.prepareStatement(
                                    "SELECT revision,payload,updated_at FROM snapshots WHERE user_id=? AND user_generation=?")) {
                        q.setLong(1, id);
                        q.setString(2, generation);
                        try (ResultSet r = q.executeQuery()) {
                            while (r.next()) {
                                ArrayNode row = rows.addArray();
                                for (int i = 1; i <= 3; i++) row.add(r.getString(i));
                            }
                        }
                    }
                    for (String phase : List.of("create", "edit", "delete", "rollback", "stale"))
                        try (PreparedStatement q =
                                c.prepareStatement(
                                        "SELECT operation_id,request_hash,result_json,created_at FROM ucost_operations WHERE user_id=? AND user_generation=? AND operation_id=?")) {
                            q.setLong(1, id);
                            q.setString(2, generation);
                            q.setString(3, operation(phase).toString());
                            try (ResultSet r = q.executeQuery()) {
                                while (r.next()) {
                                    ArrayNode row = rows.addArray();
                                    for (int i = 1; i <= 4; i++) row.add(r.getString(i));
                                }
                            }
                        }
                }
                for (String phase : List.of("register", "login"))
                    try (PreparedStatement q =
                            c.prepareStatement(
                                    "SELECT operation_id,action,request_hash,status_code,result_json FROM ucost_auth_operations WHERE operation_id=?")) {
                        q.setString(1, operation(phase).toString());
                        try (ResultSet r = q.executeQuery()) {
                            while (r.next()) {
                                ArrayNode row = rows.addArray();
                                for (int i = 1; i <= 5; i++) row.add(r.getString(i));
                            }
                        }
                    }
                String digest =
                        HexFormat.of()
                                .formatHex(
                                        MessageDigest.getInstance("SHA-256")
                                                .digest(
                                                        rows.toString()
                                                                .getBytes(StandardCharsets.UTF_8)));
                return AtomicAccountService.JSON
                        .createObjectNode()
                        .put("syntheticRowsSha256", digest)
                        .put("scopedRows", rows.size());
            } finally {
                c.rollback();
            }
        }
    }

    public static void main(String[] args) {
        long mainStarted = System.nanoTime();
        try {
            require(args.length == 3 && Set.of("run", "inspect").contains(args[0]));
            UUID nonce = UUID.fromString(args[2]);
            require(nonce.toString().equals(args[2]));
            long started = System.nanoTime();
            var worker = new ApplicationCrudPerfWorker(Path.of(args[1]), nonce);
            double setup = (System.nanoTime() - started) / 1_000_000.0;
            if (args[0].equals("run")) worker.run();
            ObjectNode out =
                    AtomicAccountService.JSON
                            .createObjectNode()
                            .put("status", "PASS")
                            .put("application", "UCost")
                            .put("namespace", nonce.toString())
                            .put("setupMillis", setup)
                            .put("javaMajor", 21)
                            .put("mySqlVersion", "26.10.0")
                            .put("connectorVersion", "26.10.0")
                            .put("tlsProtocol", "TLSv1.3")
                            .put("sslMode", "VERIFY_IDENTITY")
                            .put("retainedSyntheticActor", true)
                            .put("productionSchemasAccessed", false)
                            .put("ddlExecuted", false);
            out.set("timings", worker.timings);
            out.set("inspection", worker.inspect());
            out.put("mainMillis", (System.nanoTime() - mainStarted) / 1_000_000.0);
            System.out.println(out);
        } catch (Throwable failure) {
            ObjectNode safe =
                    AtomicAccountService.JSON
                            .createObjectNode()
                            .put("status", "FAIL")
                            .put("stage", stage)
                            .put("exceptionClass", failure.getClass().getSimpleName())
                            .put("syntheticRowsRetainedForInspection", true);
            if (failure instanceof SQLException sql)
                safe.put("sqlState", sql.getSQLState() == null ? "" : sql.getSQLState())
                        .put("vendorCode", sql.getErrorCode());
            System.err.println(safe);
            System.exit(2);
        } finally {
            ReplicatedTransaction.clear();
        }
    }
}
