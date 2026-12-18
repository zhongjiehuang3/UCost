package com.ucost;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Durable, payload-bound account operations in the same certified SQL transaction. */
final class AtomicAccountService {
    static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();

    record Principal(long id, long version, int shard, String generation, String username) {}

    record Outcome(int status, ObjectNode body, Principal principal) {}

    private final ServerConfiguration configuration;
    private final ApiServlet.Connections connections;

    AtomicAccountService(ServerConfiguration c, ApiServlet.Connections connections) {
        this.configuration = c;
        this.connections = connections;
    }

    Outcome run(String action, JsonNode request, Principal actor) throws Exception {
        String id = request.path("operationId").asText("");
        if (!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            return new Outcome(400, message("需要有效的操作编号，请保留原编号重试"), null);
        String name = request.path("username").asText("").trim().toLowerCase(Locale.ROOT);
        String owner =
                action.equals("password")
                        ? (actor == null ? "invalid" : "user:" + actor.id + ":" + actor.generation)
                        : action + ":" + name;
        if (owner.length() > 100) return new Outcome(400, message("用户名格式无效"), null);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(
                new SecretKeySpec(
                        configuration.idempotencySecret().getBytes(StandardCharsets.UTF_8),
                        "HmacSHA256"));
        String hash =
                HexFormat.of()
                        .formatHex(
                                mac.doFinal(
                                        (action
                                                        + "\n"
                                                        + owner
                                                        + "\n"
                                                        + ApiServlet.canonical(request))
                                                .getBytes(StandardCharsets.UTF_8)));
        ReplicatedTransaction.operation(id);
        try (Connection c = connections.open()) {
            c.setAutoCommit(false);
            try {
                Outcome found = null;
                try (PreparedStatement p =
                        c.prepareStatement(
                                "SELECT action,actor_key,request_hash,status_code,result_json FROM ucost_auth_operations WHERE operation_id=?")) {
                    p.setString(1, id);
                    try (ResultSet r = p.executeQuery()) {
                        if (r.next()) {
                            if (!action.equals(r.getString(1))
                                    || !owner.equals(r.getString(2))
                                    || !MessageDigest.isEqual(
                                            hash.getBytes(StandardCharsets.US_ASCII),
                                            r.getString(3).getBytes(StandardCharsets.US_ASCII))) {
                                c.rollback();
                                return new Outcome(409, message("操作编号已绑定其他内容；请先核对原操作结果"), null);
                            }
                            JsonNode saved = JSON.readTree(r.getString(5));
                            found =
                                    new Outcome(
                                            r.getInt(4),
                                            (ObjectNode) saved.path("body"),
                                            principal(saved.path("principal")));
                        }
                    }
                }
                if (found != null) {
                    if (action.equals("login")
                            && found.principal != null
                            && !stillAuthenticated(
                                    c, found.principal, request.path("password").asText("")))
                        found =
                                new Outcome(
                                        401,
                                        message("登录凭据已改变，请重新登录")
                                                .put("operationId", id)
                                                .put("operationStatus", "completed"),
                                        null);
                    c.commit();
                    return found;
                }
                Outcome outcome =
                        switch (action) {
                            case "register" -> register(c, name, request);
                            case "login" -> login(c, name, request);
                            case "password" -> password(c, actor, request);
                            default -> throw new IllegalArgumentException("Unknown account action");
                        };
                outcome.body.put("operationId", id).put("operationStatus", "completed");
                ObjectNode stored = JSON.createObjectNode();
                stored.set("body", outcome.body);
                if (outcome.principal == null) stored.putNull("principal");
                else stored.set("principal", JSON.valueToTree(outcome.principal));
                try (PreparedStatement p =
                        c.prepareStatement(
                                "INSERT INTO ucost_auth_operations(operation_id,action,actor_key,request_hash,status_code,result_json) VALUES(?,?,?,?,?,?)")) {
                    p.setString(1, id);
                    p.setString(2, action);
                    p.setString(3, owner);
                    p.setString(4, hash);
                    p.setInt(5, outcome.status);
                    p.setString(6, JSON.writeValueAsString(stored));
                    p.executeUpdate();
                }
                c.commit();
                return outcome;
            } catch (Exception e) {
                try {
                    c.rollback();
                } catch (SQLException ignored) {
                }
                throw e;
            }
        }
    }

    private Outcome register(Connection c, String name, JsonNode d) throws Exception {
        String password = d.path("password").asText("");
        if (!ApiServlet.validName(name) || !ApiServlet.validPassword(password))
            return new Outcome(400, message("用户名须为 3–32 位英文字母、数字或 . _ -；密码须为 12–128 位"), null);
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        String generation = UUID.randomUUID().toString();
        if (configuration.reuseUserIds()) {
            if (!ReplicatedTransaction.ownsSingleGuard(c))
                throw new SQLException(
                        "User ID reuse requires the active single-database atomic guard");
            try (PreparedStatement q =
                    c.prepareStatement("SELECT id FROM users WHERE username=?")) {
                q.setString(1, name);
                try (ResultSet rows = q.executeQuery()) {
                    if (rows.next()) return new Outcome(409, message("用户名已被使用"), null);
                }
            }
            long id = UserIdAllocator.allocate(c);
            try (PreparedStatement p =
                    c.prepareStatement(
                            "INSERT INTO users(id,username,password_salt,password_hash,password_iterations,identity_shard,generation) VALUES(?,?,?,?,?,1,?)")) {
                p.setLong(1, id);
                p.setString(2, name);
                p.setBytes(3, salt);
                p.setBytes(4, ApiServlet.hash(password, salt, 310000));
                p.setInt(5, 310000);
                p.setString(6, generation);
                p.executeUpdate();
            }
        } else
            try (PreparedStatement p =
                    c.prepareStatement(
                            "INSERT INTO users(username,password_salt,password_hash,password_iterations,identity_shard,generation) VALUES(?,?,?,?,1,?)")) {
                p.setString(1, name);
                p.setBytes(2, salt);
                p.setBytes(3, ApiServlet.hash(password, salt, 310000));
                p.setInt(4, 310000);
                p.setString(5, generation);
                p.executeUpdate();
            } catch (SQLIntegrityConstraintViolationException e) {
                return new Outcome(409, message("用户名已被使用"), null);
            }
        return new Outcome(201, message("注册成功，请登录"), null);
    }

    private Outcome login(Connection c, String name, JsonNode d) throws Exception {
        String password = d.path("password").asText("");
        if (password.length() > 128) password = "";
        try (PreparedStatement p =
                c.prepareStatement(
                        "SELECT id,password_salt,password_hash,password_iterations,failed_attempts,locked_until,session_version,identity_shard,generation FROM users WHERE username=? FOR UPDATE")) {
            p.setString(1, name);
            try (ResultSet r = p.executeQuery()) {
                boolean exists = r.next();
                long id = exists ? r.getLong(1) : 0;
                byte[] salt = exists ? r.getBytes(2) : new byte[16],
                        expected = exists ? r.getBytes(3) : new byte[32];
                int iterations = exists ? r.getInt(4) : 310000;
                java.sql.Timestamp locked = exists ? r.getTimestamp(6) : null;
                boolean match =
                        MessageDigest.isEqual(
                                ApiServlet.hash(password, salt, iterations), expected);
                if (!exists
                        || !match
                        || (locked != null && locked.toInstant().isAfter(Instant.now()))) {
                    if (exists && (locked == null || !locked.toInstant().isAfter(Instant.now())))
                        try (PreparedStatement q =
                                c.prepareStatement(
                                        "UPDATE users SET locked_until=CASE WHEN failed_attempts+1>=10 THEN DATE_ADD(UTC_TIMESTAMP(),INTERVAL 15 MINUTE) ELSE NULL END,failed_attempts=failed_attempts+1 WHERE id=?")) {
                            q.setLong(1, id);
                            q.executeUpdate();
                        }
                    return new Outcome(401, message("用户名或密码不正确，或账号暂时锁定"), null);
                }
                Principal user = new Principal(id, r.getLong(7), r.getInt(8), r.getString(9), name);
                try (PreparedStatement q =
                        c.prepareStatement(
                                "UPDATE users SET failed_attempts=0,locked_until=NULL WHERE id=?")) {
                    q.setLong(1, id);
                    q.executeUpdate();
                }
                return new Outcome(200, message("登录成功"), user);
            }
        }
    }

    private Outcome password(Connection c, Principal user, JsonNode d) throws Exception {
        if (user == null) return new Outcome(401, message("请先登录"), null);
        String old = d.path("currentPassword").asText(""), next = d.path("newPassword").asText("");
        if (old.length() > 128 || !ApiServlet.validPassword(next))
            return new Outcome(400, message("新密码须为 12–128 位"), null);
        try (PreparedStatement p =
                c.prepareStatement(
                        "SELECT password_salt,password_hash,password_iterations,session_version,identity_shard,generation FROM users WHERE id=? FOR UPDATE")) {
            p.setLong(1, user.id);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()
                        || r.getLong(4) != user.version
                        || r.getInt(5) != user.shard
                        || !user.generation.equals(r.getString(6)))
                    return new Outcome(401, message("登录已失效，请重新登录"), null);
                if (!MessageDigest.isEqual(
                        ApiServlet.hash(old, r.getBytes(1), r.getInt(3)), r.getBytes(2)))
                    return new Outcome(401, message("当前密码不正确"), null);
            }
        }
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        try (PreparedStatement p =
                c.prepareStatement(
                        "UPDATE users SET password_salt=?,password_hash=?,password_iterations=310000,session_version=session_version+1 WHERE id=? AND session_version=?")) {
            p.setBytes(1, salt);
            p.setBytes(2, ApiServlet.hash(next, salt, 310000));
            p.setLong(3, user.id);
            p.setLong(4, user.version);
            if (p.executeUpdate() != 1) throw new SQLException("Concurrent identity change");
        }
        return new Outcome(200, message("密码已修改，请重新登录"), null);
    }

    private boolean stillAuthenticated(Connection c, Principal user, String password)
            throws Exception {
        if (password.length() > 128) return false;
        try (PreparedStatement p =
                c.prepareStatement(
                        "SELECT password_salt,password_hash,password_iterations,session_version,generation,locked_until FROM users WHERE id=?")) {
            p.setLong(1, user.id);
            try (ResultSet r = p.executeQuery()) {
                return r.next()
                        && r.getLong(4) == user.version
                        && user.generation.equals(r.getString(5))
                        && (r.getTimestamp(6) == null
                                || !r.getTimestamp(6).toInstant().isAfter(Instant.now()))
                        && MessageDigest.isEqual(
                                ApiServlet.hash(password, r.getBytes(1), r.getInt(3)),
                                r.getBytes(2));
            }
        }
    }

    private static Principal principal(JsonNode node) {
        return node.isObject()
                ? new Principal(
                        node.path("id").asLong(),
                        node.path("version").asLong(),
                        node.path("shard").asInt(),
                        node.path("generation").asText(),
                        node.path("username").asText())
                : null;
    }

    private static ObjectNode message(String text) {
        return JSON.createObjectNode().put("message", text);
    }
}
