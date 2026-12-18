package com.ucost;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.lang.reflect.*;
import java.net.URI;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in disposable MySQL/controller component harness. It does not replace real HTTP tests. */
public final class AtomicMysqlValidationWorker {
    private final Properties properties;
    private final ServerConfiguration configuration;
    private final ApiServlet.Connections connections;
    private final AtomicBoolean armed = new AtomicBoolean(),
            paused = new AtomicBoolean(),
            versionPrinted = new AtomicBoolean();
    private String barrier, operation;
    private Path release;

    private AtomicMysqlValidationWorker(Properties p) throws Exception {
        properties = p;
        String address = p.getProperty("url", "");
        if (!address.matches(
                "jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/ucost_validation_[a-z0-9_]+(?:[?].*)?"))
            throw new IllegalArgumentException(
                    "Only disposable loopback ucost_validation schemas are allowed");
        if (!"true".equals(p.getProperty("replication.enabled"))
                || !"atomic".equals(p.getProperty("transaction.backend")))
            throw new IllegalArgumentException(
                    "The actual atomic replication protocol is required");
        if (!ApiServlet.validName(p.getProperty("validation.username", ""))
                || !ApiServlet.validPassword(p.getProperty("validation.password", "")))
            throw new IllegalArgumentException(
                    "Synthetic validation credentials must be supplied privately");
        configuration = new ServerConfiguration(p);
        Class.forName("com.mysql.cj.jdbc.Driver");
        URI authority = URI.create(p.getProperty("cluster.authority.url"));
        String token = p.getProperty("cluster.health.token"),
                migration = p.getProperty("atomic.migrationId");
        connections =
                () -> {
                    Connection physical =
                            DriverManager.getConnection(
                                    ServerConfiguration.atomicUrl(address),
                                    p.getProperty("user"),
                                    p.getProperty("password"));
                    try {
                        if (!physical.getMetaData().getDatabaseProductVersion().startsWith("26.10.")
                                || !physical.getMetaData()
                                        .getDriverVersion()
                                        .matches("(?s).*(?<![0-9])26[.]10[.][0-9]+.*"))
                            throw new SQLException(
                                    "Actual MySQL and Connector/J 26.10 are required");
                        try (Statement clock = physical.createStatement()) {
                            clock.execute("SET SESSION time_zone='+00:00'");
                            try (ResultSet utc =
                                    clock.executeQuery(
                                            "SELECT @@session.time_zone,ABS(TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(),NOW()))")) {
                                if (!utc.next()
                                        || !"+00:00".equals(utc.getString(1))
                                        || utc.getInt(2) != 0)
                                    throw new SQLException("Actual SQL session is not UTC");
                            }
                        }
                        if (versionPrinted.compareAndSet(false, true))
                            System.out.println(
                                    "REAL_MYSQL "
                                            + physical.getMetaData().getDatabaseProductVersion()
                                            + " JDBC "
                                            + physical.getMetaData().getDriverVersion()
                                            + " SESSION_UTC +00:00");
                        Connection decorated =
                                (Connection)
                                        Proxy.newProxyInstance(
                                                getClass().getClassLoader(),
                                                new Class<?>[] {Connection.class},
                                                (proxy, method, args) -> {
                                                    try {
                                                        if (method.getName().equals("commit")
                                                                && armed.get()
                                                                && barrier.equals("before-commit"))
                                                            pause("READY_BEFORE_COMMIT");
                                                        Object result =
                                                                method.invoke(physical, args);
                                                        if (method.getName().equals("commit")
                                                                && armed.get()
                                                                && barrier.equals(
                                                                        "after-local-commit"))
                                                            pause("READY_AFTER_LOCAL_COMMIT");
                                                        return result;
                                                    } catch (InvocationTargetException failed) {
                                                        throw failed.getCause();
                                                    }
                                                });
                        return ReplicatedTransaction.open(decorated, authority, token, migration);
                    } catch (SQLException | RuntimeException failed) {
                        try {
                            physical.close();
                        } catch (SQLException ignored) {
                        }
                        throw failed;
                    }
                };
    }

    private void pause(String label) throws SQLException {
        if (!paused.compareAndSet(false, true)) return;
        System.out.println(label + " " + operation);
        System.out.flush();
        long deadline = System.nanoTime() + 120_000_000_000L;
        while (!Files.exists(release)) {
            if (System.nanoTime() >= deadline)
                throw new SQLTransientConnectionException(
                        "Disposable validation barrier expired", "08007");
            try {
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new SQLException("Validation barrier interrupted", "08007");
            }
        }
    }

    private ObjectNode accountRequest(String id, boolean bad) {
        return AtomicAccountService.JSON
                .createObjectNode()
                .put("operationId", id)
                .put("username", properties.getProperty("validation.username"))
                .put(
                        "password",
                        properties.getProperty("validation.password") + (bad ? "-invalid" : ""));
    }

    private String isolatedPassword(String namespace, String version) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(
                new javax.crypto.spec.SecretKeySpec(
                        properties
                                .getProperty("validation.password")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "HmacSHA256"));
        return HexFormat.of()
                .formatHex(
                        mac.doFinal(
                                ("disposable-auth:" + namespace + ":" + version)
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private void isolatedAccount(String phase, String[] args) throws Exception {
        if (args.length != 2)
            throw new IllegalArgumentException(
                    "A separate canonical synthetic fixture UUID is required");
        String namespace = UUID.fromString(args[1]).toString();
        if (!namespace.equals(args[1]))
            throw new IllegalArgumentException("Canonical fixture UUID required");
        String name = "atomic-" + namespace.replace("-", "").substring(0, 20);
        if (phase.equals("auth-inspect")) {
            try (Connection c = connections.open()) {
                c.setAutoCommit(false);
                ObjectNode out =
                        AtomicAccountService.JSON
                                .createObjectNode()
                                .put("componentHarness", true)
                                .put("phase", phase)
                                .put("operationId", operation);
                try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT session_version,failed_attempts,locked_until FROM users WHERE username=?")) {
                    q.setString(1, name);
                    try (ResultSet r = q.executeQuery()) {
                        if (!r.next())
                            throw new SQLException("Separate synthetic actor is missing");
                        out.put("version", r.getLong(1))
                                .put("failedAttempts", r.getInt(2))
                                .put("locked", r.getTimestamp(3) != null);
                        if (r.next()) throw new SQLException("Synthetic actor is not unique");
                    }
                }
                c.commit();
                out.put("durability", ReplicatedTransaction.durability());
                System.out.println(out);
                return;
            }
        }
        if (phase.equals("auth-stale-session")) {
            HttpFixture.Session session;
            try (Connection c = connections.open()) {
                c.setAutoCommit(false);
                try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT id,identity_shard,generation FROM users WHERE username=?")) {
                    q.setString(1, name);
                    try (ResultSet r = q.executeQuery()) {
                        if (!r.next())
                            throw new SQLException("Separate synthetic actor is missing");
                        session = new HttpFixture.Session(r.getLong(1));
                        session.attributes.put("version", 1L);
                        session.attributes.put("shard", r.getInt(2));
                        session.attributes.put("generation", r.getString(3));
                        session.attributes.put("username", name);
                    }
                }
                c.commit();
            }
            HttpFixture.Response response = new HttpFixture.Response();
            new ApiServlet(configuration, connections)
                    .doGet(
                            request(new HttpFixture.Request("/data", session), operation),
                            response.value);
            System.out.println(
                    AtomicAccountService.JSON
                            .createObjectNode()
                            .put("componentHarness", true)
                            .put("phase", phase)
                            .put("operationId", operation)
                            .put("status", response.status)
                            .put("sessionInvalidated", session.invalidated));
            return;
        }
        ObjectNode body =
                AtomicAccountService.JSON
                        .createObjectNode()
                        .put("operationId", operation)
                        .put("username", name);
        String action;
        AtomicAccountService.Principal actor = null;
        if (phase.equals("auth-register")) {
            action = "register";
            body.put("password", isolatedPassword(namespace, "old"));
        } else if (Set.of("auth-login-old", "auth-login-new", "auth-login-bad").contains(phase)) {
            action = "login";
            body.put(
                    "password",
                    isolatedPassword(
                            namespace,
                            phase.equals("auth-login-new")
                                    ? "new"
                                    : phase.equals("auth-login-bad") ? "bad" : "old"));
        } else if (phase.equals("auth-password")) {
            action = "password";
            body.put("currentPassword", isolatedPassword(namespace, "old"))
                    .put("newPassword", isolatedPassword(namespace, "new"));
            // This opt-in harness retains the original version-one principal
            // across JVMs to test replay after its credentials have changed.
            try (Connection c = connections.open()) {
                c.setAutoCommit(false);
                try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT id,identity_shard,generation FROM users WHERE username=?")) {
                    q.setString(1, name);
                    try (ResultSet r = q.executeQuery()) {
                        if (!r.next())
                            throw new SQLException("Separate synthetic actor is missing");
                        actor =
                                new AtomicAccountService.Principal(
                                        r.getLong(1), 1, r.getInt(2), r.getString(3), name);
                    }
                }
                c.commit();
            }
        } else throw new IllegalArgumentException("Unsupported separate account validation phase");
        var outcome = new AtomicAccountService(configuration, connections).run(action, body, actor);
        ObjectNode out =
                AtomicAccountService.JSON
                        .createObjectNode()
                        .put("componentHarness", true)
                        .put("phase", phase)
                        .put("operationId", operation)
                        .put("status", outcome.status())
                        .put("durability", ReplicatedTransaction.durability())
                        .put("principalPresent", outcome.principal() != null);
        if (outcome.principal() != null) out.put("version", outcome.principal().version());
        System.out.println(out);
    }

    private HttpFixture.Session login(String target) throws Exception {
        String id =
                UUID.nameUUIDFromBytes(
                                ("ucost-validation-login:" + target)
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .toString();
        var result =
                new AtomicAccountService(configuration, connections)
                        .run("login", accountRequest(id, false), null);
        if (result.status() != 200 || result.principal() == null)
            throw new SQLException("Synthetic validation login was not successful");
        var user = result.principal();
        HttpFixture.Session session = new HttpFixture.Session(user.id());
        session.attributes.put("version", user.version());
        session.attributes.put("shard", user.shard());
        session.attributes.put("generation", user.generation());
        session.attributes.put("username", user.username());
        return session;
    }

    private HttpServletRequest request(HttpFixture.Request original, String op) {
        original.origin =
                properties
                        .getProperty("public.origins", ServerConfiguration.DEFAULT_ORIGIN)
                        .split(",")[0]
                        .trim();
        return (HttpServletRequest)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {HttpServletRequest.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("getParameter")
                                    && args[0].equals("operationId")) return op;
                            try {
                                return method.invoke(original.value, args);
                            } catch (InvocationTargetException failed) {
                                throw failed.getCause();
                            }
                        });
    }

    private void run(String phase, String[] args) throws Exception {
        if (!ClusterHealth.ready(configuration))
            throw new SQLException("Actual controller health gate is closed");
        operation = UUID.fromString(args[0]).toString();
        if (!operation.equals(args[0]))
            throw new IllegalArgumentException("Canonical operation UUID required");
        ReplicatedTransaction.operation(operation);
        if (phase.startsWith("auth-")) {
            isolatedAccount(phase, args);
            return;
        }
        if (Set.of("register", "login", "login-bad").contains(phase)) {
            var result =
                    new AtomicAccountService(configuration, connections)
                            .run(
                                    phase.equals("register") ? "register" : "login",
                                    accountRequest(operation, phase.equals("login-bad")),
                                    null);
            System.out.println(
                    AtomicAccountService.JSON
                            .createObjectNode()
                            .put("componentHarness", true)
                            .put("phase", phase)
                            .put("operationId", operation)
                            .put("status", result.status())
                            .put("state", "COMPLETED")
                            .put("durability", ReplicatedTransaction.durability()));
            return;
        }
        HttpFixture.Session session = login(operation);
        ApiServlet api = new ApiServlet(configuration, connections);
        HttpFixture.Response response = new HttpFixture.Response();
        if (phase.equals("status")) {
            api.doGet(
                    request(new HttpFixture.Request("/operations", session), operation),
                    response.value);
        } else if (Set.of("save", "before-commit", "after-local-commit").contains(phase)) {
            long expected = Long.parseLong(args[1]);
            if (expected < 0)
                throw new IllegalArgumentException("Nonnegative expected revision required");
            ObjectNode body =
                    AtomicAccountService.JSON
                            .createObjectNode()
                            .put("operationId", operation)
                            .put("revision", expected);
            ObjectNode data = body.putObject("data");
            data.putObject("meta").put("productLinksVersion", 1).put("company", args[2]);
            for (String key : List.of("products", "materials", "labor", "extras", "pools"))
                data.putArray(key);
            if (!phase.equals("save")) {
                release = Path.of(args[3]).toAbsolutePath().normalize();
                if (!release.startsWith(Path.of("/var/lib/codex-validation/"))
                        || release.getParent() == null
                        || !Files.isDirectory(release.getParent())
                        || Files.exists(release))
                    throw new IllegalArgumentException(
                            "A new release file in the isolated validation tree is required");
                barrier = phase;
                armed.set(true);
            }
            api.doPost(
                    request(
                            new HttpFixture.Request("/data", session).json(body.toString()),
                            operation),
                    response.value);
        } else throw new IllegalArgumentException("Unsupported validation phase");
        ObjectNode out =
                AtomicAccountService.JSON
                        .createObjectNode()
                        .put("componentHarness", true)
                        .put("phase", phase)
                        .put("operationId", operation)
                        .put("status", response.status);
        out.set("result", response.json());
        System.out.println(out);
    }

    private static Path privateConfiguration(String supplied) throws Exception {
        if (supplied == null)
            throw new IllegalArgumentException(
                    "Supply the private config path or UCost_ATOMIC_VALIDATION_CONFIG");
        Path path = Path.of(supplied);
        if (!path.isAbsolute()
                || Files.isSymbolicLink(path)
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Absolute private regular config file required");
        if (!Files.getPosixFilePermissions(path)
                .equals(PosixFilePermissions.fromString("rw-------")))
            throw new IllegalArgumentException("Private validation config must have mode 0600");
        String owner = Files.getOwner(path).getName(), current = System.getProperty("user.name");
        if (!owner.equals(current))
            throw new IllegalArgumentException("Private config must be owned by the invoking user");
        return path;
    }

    public static void main(String[] args) throws Exception {
        int offset = args.length > 0 && args[0].startsWith("/") ? 1 : 0;
        String config = offset == 1 ? args[0] : System.getenv("UCost_ATOMIC_VALIDATION_CONFIG");
        try {
            Path file = privateConfiguration(config);
            if (args.length - offset < 2)
                throw new IllegalArgumentException(
                        "config? register|login|login-bad|save|status|before-commit|after-local-commit operation-uuid [expected-revision value [release-file]]");
            Properties p = new Properties();
            try (InputStream input = Files.newInputStream(file)) {
                p.load(input);
            }
            new AtomicMysqlValidationWorker(p)
                    .run(args[offset], Arrays.copyOfRange(args, offset + 1, args.length));
        } catch (Exception failed) {
            System.err.println(
                    "VALIDATION_FAILED type="
                            + failed.getClass().getSimpleName()
                            + (failed instanceof SQLException sql
                                    ? " sqlState=" + sql.getSQLState()
                                    : ""));
            System.exit(2);
        } finally {
            ReplicatedTransaction.clear();
        }
    }
}
