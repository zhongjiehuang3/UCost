package com.ucost;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class ApiServlet extends HttpServlet {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int ITERATIONS = 310000, MAX_BODY = 2 * 1024 * 1024;
    // Business requests are bounded before any database readiness or session SQL.
    // Health/background work shares the pool and can still contend for capacity.
    private static final java.util.concurrent.Semaphore BUSINESS_SLOTS =
            new java.util.concurrent.Semaphore(3);
    private java.util.concurrent.Semaphore businessSlots = BUSINESS_SLOTS;
    private static final byte[] DUMMY_SALT = new byte[16], DUMMY_HASH = new byte[32];
    private ServerConfiguration configuration = new ServerConfiguration(new Properties());

    @FunctionalInterface
    interface Connections {
        Connection open() throws SQLException;
    }

    private Connections connections;
    private volatile boolean schemaReady;
    private final java.util.concurrent.atomic.AtomicLong nextComputeRecoveryLog =
            new java.util.concurrent.atomic.AtomicLong();

    public ApiServlet() {}

    @Override
    public void destroy() {
        configuration.close();
        super.destroy();
    }

    ApiServlet(ServerConfiguration configuration, Connections connections) {
        this.configuration = configuration;
        this.connections = connections;
        this.schemaReady = true;
    }

    ApiServlet(
            ServerConfiguration configuration,
            Connections connections,
            java.util.concurrent.Semaphore businessSlots) {
        this(configuration, connections);
        this.businessSlots = Objects.requireNonNull(businessSlots);
    }

    private static boolean healthRequest(HttpServletRequest req) {
        if (!"GET".equals(req.getMethod()) && !"HEAD".equals(req.getMethod())) return false;
        return ("/api".equals(req.getServletPath())
                        && ("/server".equals(req.getPathInfo())
                                || "/cluster-health".equals(req.getPathInfo())))
                || "/internal/recovery-ready".equals(req.getServletPath());
    }

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse res)
            throws ServletException, IOException {
        if (!configuration.singleDatabasePoolEnabled() || healthRequest(req)) {
            super.service(req, res);
            return;
        }
        if (!businessSlots.tryAcquire()) {
            res.setStatus(429);
            res.setHeader("Retry-After", "1");
            res.setCharacterEncoding("UTF-8");
            res.setContentType("application/json");
            res.setHeader("Cache-Control", "no-store");
            JSON.writeValue(
                    res.getOutputStream(),
                    JSON.createObjectNode()
                            .put("code", "SERVER_BUSY")
                            .put("dispatchState", "NOT_STARTED")
                            .put("retryAfterSeconds", 1)
                            .put("message", "请求未开始，请稍后重试；如有先前未确认的操作，请先查询结果。"));
            return;
        }
        try {
            super.service(req, res);
        } finally {
            businessSlots.release();
        }
    }

    @Override
    public void init() throws ServletException {
        try (InputStream input =
                Files.newInputStream(
                        Paths.get(
                                System.getProperty(
                                        "ucost.config", "/etc/ucost/database.properties")))) {
            Properties properties = new Properties();
            properties.load(input);
            configuration = new ServerConfiguration(properties);
            Class.forName("com.mysql.cj.jdbc.Driver");
            configuration.warmStartupRecovery();
        } catch (Exception e) {
            throw new ServletException("UCost database configuration unavailable");
        }
        initializeSchema();
    }

    synchronized boolean initializeSchema() {
        schemaReady = false;
        if (!configuration.coordinatorActive()) return false;
        if (configuration.replicated() && connections == null) {
            try {
                configuration.verifyRecovery();
                schemaReady = true;
                return true;
            } catch (SQLException unavailable) {
                logFailure(unavailable);
                return false;
            }
        }
        try (Connection c = rawConnection()) {
            SchemaMigration.verify(c);
            schemaReady = true;
            return true;
        } catch (SQLException unavailable) {
            logFailure(unavailable);
            return false;
        }
    }

    private Connection rawConnection() throws SQLException {
        if (connections == null) {
            return configuration.openConnection();
        }
        return connections.open();
    }

    private synchronized boolean recoverSchema() {
        return schemaReady || initializeSchema();
    }

    private Connection db() throws SQLException {
        requireClusterReady();
        return rawConnection();
    }

    private void requireClusterReady() throws SQLException {
        if (!ClusterHealth.ready(configuration) || !schemaReady)
            throw new SQLTransientConnectionException(ClusterHealth.FAILURE_MESSAGE);
    }

    private static String token() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String csrf(HttpSession s) {
        String t = (String) s.getAttribute("csrf");
        if (t == null) {
            t = token();
            s.setAttribute("csrf", t);
        }
        return t;
    }

    static byte[] hash(String password, byte[] salt, int iterations)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec)
                    .getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static String username(JsonNode n) {
        return n.path("username").asText("").trim().toLowerCase(Locale.ROOT);
    }

    static boolean validName(String s) {
        return s.matches("[a-z0-9][a-z0-9_.-]{2,31}");
    }

    static boolean validPassword(String s) {
        return s.length() >= 12 && s.length() <= 128 && !s.isBlank();
    }

    private static ObjectNode message(String msg) {
        ObjectNode o = JSON.createObjectNode();
        o.put("message", msg);
        return o;
    }

    private static void reply(HttpServletResponse res, int status, JsonNode body)
            throws IOException {
        String durability = ReplicatedTransaction.durability();
        if (durability != null) {
            res.setHeader("X-Four-Project-Durability", durability);
            res.setHeader("X-Four-Project-Degraded", Boolean.toString(durability.equals("single")));
            if (body instanceof ObjectNode o)
                o.put("durability", durability)
                        .put("replicationMode", durability)
                        .put("degraded", durability.equals("single"));
        }
        res.setStatus(status);
        res.setCharacterEncoding("UTF-8");
        res.setContentType("application/json");
        res.setHeader("Cache-Control", "no-store");
        JSON.writeValue(res.getOutputStream(), body);
    }

    static String failureSummary(Exception failure) {
        String detail = "UCost request failed: " + failure.getClass().getSimpleName();
        if (failure instanceof SQLException sql) {
            String state = sql.getSQLState();
            detail +=
                    " sqlState="
                            + (state != null && state.matches("[A-Z0-9]{5}") ? state : "UNKNOWN")
                            + " vendorCode="
                            + sql.getErrorCode()
                            + " stage="
                            + (sql instanceof ProvenRollback known
                                    ? known.stage
                                    : ReplicatedTransaction.failureStage());
        }
        return detail;
    }

    private void logFailure(Exception failure) {
        if (getServletConfig() != null) getServletContext().log(failureSummary(failure));
    }

    private void logComputeRecoveryFailure(SQLException failure) {
        if (!Integer.valueOf(3).equals(configuration.serverId()) || getServletConfig() == null)
            return;
        long now = System.nanoTime();
        long next = nextComputeRecoveryLog.get();
        if ((next != 0 && now - next < 0)
                || !nextComputeRecoveryLog.compareAndSet(
                        next, now + java.util.concurrent.TimeUnit.MINUTES.toNanos(1))) return;

        StringBuilder detail = new StringBuilder(failureSummary(failure));
        Throwable cause = failure.getCause();
        for (int depth = 0; cause != null && depth < 6; depth++, cause = cause.getCause())
            detail.append(" cause=").append(cause.getClass().getSimpleName());
        getServletContext().log(detail.toString());
    }

    private static JsonNode body(HttpServletRequest req) throws IOException {
        if (req.getContentLengthLong() > MAX_BODY) throw new IOException("Request too large");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n, total = 0;
        try (InputStream in = req.getInputStream()) {
            while ((n = in.read(b)) != -1) {
                total += n;
                if (total > MAX_BODY) throw new IOException("Request too large");
                out.write(b, 0, n);
            }
        }
        JsonNode value = JSON.readTree(out.toByteArray());
        if (value == null || !value.isObject()) throw new IOException("Invalid JSON");
        return value;
    }

    private static final int SESSION_SECONDS = 600;
    private static final String SESSION_EXPIRES_AT = "authExpiresAt";

    private static long sessionExpiry(HttpSession session) {
        Object deadline = session.getAttribute(SESSION_EXPIRES_AT);
        if (deadline instanceof Long expiresAt) return expiresAt;
        // Pin sessions created by the previous release to their existing idle deadline.
        long expiresAt = session.getLastAccessedTime() + SESSION_SECONDS * 1000L;
        session.setAttribute(SESSION_EXPIRES_AT, expiresAt);
        return expiresAt;
    }

    private static Long uid(HttpSession session) {
        if (session == null) {
            return null;
        }
        return (Long) session.getAttribute("uid");
    }

    private record SessionIdentity(long id, long version, int shard, String generation) {}

    private static SessionIdentity identity(HttpSession session) {
        if (session == null) return null;
        synchronized (session) {
            try {
                Long id = uid(session);
                Object version = session.getAttribute("version"),
                        shard = session.getAttribute("shard"),
                        generation = session.getAttribute("generation");
                return id == null
                                || !(version instanceof Long)
                                || !(shard instanceof Integer)
                                || !(generation instanceof String)
                                || !validUuid((String) generation)
                                || sessionExpiry(session) <= System.currentTimeMillis()
                        ? null
                        : new SessionIdentity(
                                id, (Long) version, (Integer) shard, (String) generation);
            } catch (IllegalStateException expired) {
                return null;
            }
        }
    }

    private static void invalidateMatching(HttpSession session, SessionIdentity expected) {
        if (session == null || expected == null) return;
        synchronized (session) {
            if (expected.equals(identity(session))) session.invalidate();
        }
    }

    private static boolean validIdentity(Connection c, SessionIdentity expected, boolean lock)
            throws SQLException {
        if (expected == null) return false;
        try (PreparedStatement p =
                c.prepareStatement(
                        "SELECT session_version,identity_shard,generation FROM users WHERE id=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            p.setLong(1, expected.id());
            try (ResultSet r = p.executeQuery()) {
                return r.next()
                        && r.getLong(1) == expected.version()
                        && r.getInt(2) == expected.shard()
                        && expected.generation().equals(r.getString(3));
            }
        }
    }

    private boolean activeSession(HttpSession s) throws SQLException {
        SessionIdentity expected = identity(s);
        if (expected == null) {
            if (s != null)
                synchronized (s) {
                    if (identity(s) == null)
                        try {
                            s.invalidate();
                        } catch (IllegalStateException alreadyInvalidated) {
                        }
                }
            return false;
        }
        try (Connection c = db()) {
            boolean ok = validIdentity(c, expected, false);
            if (!ok) invalidateMatching(s, expected);
            return ok;
        }
    }

    private static void rollback(Connection c) {
        try {
            c.rollback();
        } catch (SQLException ignored) {
        }
    }

    private static boolean validUuid(String value) {
        return value != null
                && value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    private static ObjectNode userRef(SessionIdentity user) {
        return JSON.createObjectNode()
                .put("shardId", user.shard())
                .put("id", Long.toString(user.id()))
                .put("generation", user.generation());
    }

    private static void sessionDetails(ObjectNode out, HttpSession session, SessionIdentity user) {
        out.put("username", (String) session.getAttribute("username")).put("csrf", csrf(session));
        out.set("userRef", userRef(user));
        out.put("expiresAt", sessionExpiry(session)).put("serverTime", System.currentTimeMillis());
    }

    private static void completeLogin(
            HttpServletRequest request, ObjectNode out, SessionIdentity user, String name) {
        HttpSession session = request.getSession(true);
        synchronized (session) {
            request.changeSessionId();
            session.setAttribute("uid", user.id());
            session.setAttribute("version", user.version());
            session.setAttribute("shard", user.shard());
            session.setAttribute("generation", user.generation());
            session.setAttribute("username", name);
            session.setAttribute("csrf", token());
            session.setAttribute(
                    SESSION_EXPIRES_AT, System.currentTimeMillis() + SESSION_SECONDS * 1000L);
            session.setMaxInactiveInterval(SESSION_SECONDS);
            sessionDetails(out, session, user);
        }
    }

    private static boolean matchesBrowserIdentity(
            HttpServletRequest request, SessionIdentity user) {
        return user != null
                && user.generation().equals(request.getHeader("X-UCost-User-Generation"));
    }

    private boolean approved(HttpServletRequest req) {
        HttpSession s = req.getSession(false);
        String t = req.getHeader("X-CSRF-Token"), origin = req.getHeader("Origin");
        return s != null
                && t != null
                && configuration.allowsOrigin(origin)
                && req.getContentType() != null
                && req.getContentType().toLowerCase(Locale.ROOT).startsWith("application/json")
                && MessageDigest.isEqual(
                        csrf(s).getBytes(StandardCharsets.UTF_8),
                        t.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
        if ("/internal/recovery-ready".equals(req.getServletPath())) {
            res.setHeader("Cache-Control", "no-store");
            if (!configuration.permitsRecoveryProbe(req.getHeader("Authorization"))) {
                reply(res, 403, message("请求验证失败"));
                return;
            }
            if (configuration.replicated() && connections == null) {
                if (!configuration.coordinatorActive()) {
                    res.setStatus(503);
                    return;
                }
                try {
                    configuration.verifyRecovery();
                    schemaReady = true;
                    res.setStatus(204);
                    return;
                } catch (SQLException unavailable) {
                    schemaReady = false;
                    logComputeRecoveryFailure(unavailable);
                    res.setStatus(503);
                    return;
                }
            }
            if (!configuration.coordinatorActive() || !recoverSchema()) {
                reply(res, 503, message(ClusterHealth.FAILURE_MESSAGE));
                return;
            }
            // A recovery probe must not call the cluster gate which probes this endpoint.
            try (Connection c = rawConnection();
                    Statement s = c.createStatement();
                    ResultSet r = s.executeQuery("SELECT 1")) {
                if (!r.next()) throw new SQLException("Readiness unavailable");
                res.setStatus(204);
                return;
            } catch (SQLException unavailable) {
                schemaReady = false;
                reply(res, 503, message(ClusterHealth.FAILURE_MESSAGE));
                return;
            }
        }
        try {
            String path = req.getPathInfo();
            if ("/server".equals(path)) {
                Integer serverId = configuration.serverId();
                if (serverId == null) {
                    reply(res, 503, message("服务器编号暂不可用"));
                    return;
                }
                reply(res, 200, JSON.createObjectNode().put("serverId", serverId));
                return;
            }
            if ("/cluster-health".equals(path)) {
                boolean ready = ClusterHealth.ready(configuration) && schemaReady;
                ObjectNode result =
                        JSON.createObjectNode().put("status", ready ? "ready" : "unavailable");
                if (ready && configuration.replicated()) {
                    String mode = configuration.protectionMode();
                    result.put("replicationMode", mode).put("degraded", mode.equals("single"));
                }
                if (!ready) result.put("message", ClusterHealth.FAILURE_MESSAGE);
                reply(res, ready ? 200 : 503, result);
                return;
            }
            requireClusterReady();
            if ("/session".equals(path)) {
                HttpSession session = req.getSession(true);
                if (uid(session) != null && !activeSession(session)) session = req.getSession(true);
                ObjectNode out = JSON.createObjectNode();
                synchronized (session) {
                    session.setMaxInactiveInterval(SESSION_SECONDS);
                    SessionIdentity user = identity(session);
                    if (user == null) out.putNull("username").put("csrf", csrf(session));
                    else sessionDetails(out, session, user);
                }
                reply(res, 200, out);
                return;
            }
            if ("/data".equals(path)) {
                HttpSession current = req.getSession(false);
                SessionIdentity user = identity(current);
                if (user == null) {
                    reply(res, 401, message("请先登录"));
                    return;
                }
                if (!matchesBrowserIdentity(req, user)) {
                    reply(res, 401, message("登录身份已改变，请重新登录"));
                    return;
                }
                String readOperation = UUID.randomUUID().toString();
                ReplicatedTransaction.operation(readOperation);
                long retryStarted = System.nanoTime();
                for (int attempt = 0; ; attempt++) {
                    ReplicatedTransaction.startDataAttempt();
                    if (!Objects.equals(identity(current), user)
                            || !matchesBrowserIdentity(req, user)) {
                        reply(res, 401, message("登录身份已改变，请重新登录"));
                        return;
                    }
                    try (Connection c = db()) {
                        c.setAutoCommit(false);
                        try {
                            if (!validIdentity(c, user, true)) {
                                c.rollback();
                                invalidateMatching(current, user);
                                reply(res, 401, message("登录已失效，请重新登录"));
                                return;
                            }
                            try (PreparedStatement p =
                                    c.prepareStatement(
                                            "SELECT revision, payload, updated_at FROM snapshots WHERE user_id=? AND user_shard=? AND user_generation=?")) {
                                p.setLong(1, user.id());
                                p.setInt(2, user.shard());
                                p.setString(3, user.generation());
                                try (ResultSet r = p.executeQuery()) {
                                    ObjectNode out = JSON.createObjectNode();
                                    if (r.next()) {
                                        out.put("revision", r.getLong(1));
                                        out.set("data", JSON.readTree(r.getString(2)));
                                        out.put(
                                                "updatedAt",
                                                r.getTimestamp(3).toInstant().toString());
                                    } else {
                                        out.put("revision", 0);
                                        out.putNull("data");
                                    }
                                    requireClusterReady();
                                    c.commit();
                                    requireClusterReady();
                                    reply(res, 200, out);
                                    return;
                                }
                            }
                        } catch (Exception failure) {
                            ProvenRollback.rollback(c, failure);
                            throw failure;
                        }
                    } catch (ProvenRollback failure) {
                        if (ProvenRollback.retry(
                                failure, attempt, retryStarted, res.isCommitted())) {
                            logRetry(failure);
                            continue;
                        }
                        knownRollback(res, failure, readOperation);
                        return;
                    }
                }
            }
            if ("/operations".equals(path)) {
                operationStatus(req, res);
                return;
            }
            reply(res, 404, message("接口不存在"));
        } catch (SQLException e) {
            logFailure(e);
            reply(res, 503, message(ClusterHealth.FAILURE_MESSAGE));
        } catch (Exception e) {
            logFailure(e);
            reply(res, 500, message(ClusterHealth.FAILURE_MESSAGE));
        }
    }

    private static void clearSession(HttpServletRequest req, HttpServletResponse res) {
        HttpSession s = req.getSession(false);
        if (s != null) s.invalidate();
        res.addHeader(
                "Set-Cookie",
                "UCOST_SESSION=; Path=/; Max-Age=0; Secure; HttpOnly; SameSite=Strict");
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
        if (!ClusterHealth.ready(configuration) || !schemaReady) {
            reply(res, 503, message(ClusterHealth.FAILURE_MESSAGE));
            return;
        }
        if ("/cookie/disable".equals(req.getPathInfo())) {
            String type = req.getContentType();
            if (!configuration.allowsOrigin(req.getHeader("Origin"))
                    || type == null
                    || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
                reply(res, 403, message("请求验证失败"));
                return;
            }
            clearSession(req, res);
            reply(res, 200, message("必要 Cookie 已关闭"));
            return;
        }
        if (req.getSession(false) == null) {
            reply(res, 401, message("登录已失效，请重新登录"));
            return;
        }
        if (!approved(req)) {
            reply(res, 403, message("请求验证失败，请刷新页面后重试"));
            return;
        }
        try {
            JsonNode data;
            try {
                data = body(req);
            } catch (IOException e) {
                reply(res, 400, message("请求格式无效或数据过大"));
                return;
            }
            String path = req.getPathInfo();
            // Atomic save verifies and locks this exact session identity in its
            // own transaction. A separate preflight would repeat the guard,
            // schema/authority work, then roll it all back before that check.
            if (!(configuration.replicated()
                            && Set.of("/data", "/password", "/account-operation-status")
                                    .contains(path))
                    && uid(req.getSession(false)) != null
                    && !activeSession(req.getSession(false))) {
                reply(res, 401, message("登录已失效，请重新登录"));
                return;
            }
            if (("/data".equals(path) || "/password".equals(path) || "/logout".equals(path))
                    && !matchesBrowserIdentity(req, identity(req.getSession(false)))) {
                reply(res, 401, message("登录身份已改变，请重新登录"));
                return;
            }
            if ("/register".equals(path)) {
                register(req, res, data);
                return;
            }
            if ("/account-operation-status".equals(path) && configuration.replicated()) {
                accountOperationStatus(req, res, data);
                return;
            }
            if ("/login".equals(path)) {
                login(req, res, data);
                return;
            }
            if ("/logout".equals(path)) {
                clearSession(req, res);
                reply(res, 200, message("已退出登录"));
                return;
            }
            if ("/password".equals(path)) {
                changePassword(req, res, data);
                return;
            }
            if ("/data".equals(path)) {
                save(req, res, data);
                return;
            }
            reply(res, 404, message("接口不存在"));
        } catch (SQLException e) {
            logFailure(e);
            reply(res, 503, message(ClusterHealth.FAILURE_MESSAGE));
        } catch (Exception e) {
            logFailure(e);
            reply(res, 500, message(ClusterHealth.FAILURE_MESSAGE));
        }
    }

    private void register(HttpServletRequest req, HttpServletResponse res, JsonNode d)
            throws Exception {
        if (configuration.replicated()) {
            atomicAccount("register", req, res, d);
            return;
        }
        if (uid(req.getSession(false)) != null) {
            reply(res, 409, message("请先退出当前账号"));
            return;
        }
        String name = username(d), password = d.path("password").asText("");
        if (!validName(name) || !validPassword(password)) {
            reply(res, 400, message("用户名须为 3–32 位英文字母、数字或 . _ -；密码须为 12–128 位"));
            return;
        }
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] digest = hash(password, salt, ITERATIONS);
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p =
                    c.prepareStatement(
                            "INSERT INTO users(username,password_salt,password_hash,password_iterations,identity_shard,generation) VALUES(?,?,?,?,1,?)")) {
                p.setString(1, name);
                p.setBytes(2, salt);
                p.setBytes(3, digest);
                p.setInt(4, ITERATIONS);
                p.setString(5, UUID.randomUUID().toString());
                p.executeUpdate();
                requireClusterReady();
                c.commit();
                requireClusterReady();
            } catch (Exception failure) {
                rollback(c);
                throw failure;
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            reply(res, 409, message("用户名已被使用"));
            return;
        }
        reply(res, 201, message("注册成功，请登录"));
    }

    private void login(HttpServletRequest req, HttpServletResponse res, JsonNode d)
            throws Exception {
        if (configuration.replicated()) {
            atomicAccount("login", req, res, d);
            return;
        }
        if (uid(req.getSession(false)) != null) {
            reply(res, 409, message("请先退出当前账号"));
            return;
        }
        String name = username(d), password = d.path("password").asText("");
        if (password.length() > 128) password = "";
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p =
                    c.prepareStatement(
                            "SELECT id,password_salt,password_hash,password_iterations,failed_attempts,locked_until,session_version,identity_shard,generation FROM users WHERE username=? FOR UPDATE")) {
                p.setString(1, name);
                try (ResultSet r = p.executeQuery()) {
                    boolean exists = r.next();
                    long id = exists ? r.getLong(1) : 0;
                    byte[] salt = exists ? r.getBytes(2) : DUMMY_SALT;
                    byte[] expected = exists ? r.getBytes(3) : DUMMY_HASH;
                    int iter = exists ? r.getInt(4) : ITERATIONS;
                    java.sql.Timestamp locked = exists ? r.getTimestamp(6) : null;
                    long version = exists ? r.getLong(7) : 0;
                    boolean match = MessageDigest.isEqual(hash(password, salt, iter), expected);
                    if (!exists
                            || !match
                            || (locked != null && locked.toInstant().isAfter(Instant.now()))) {
                        if (exists
                                && (locked == null || !locked.toInstant().isAfter(Instant.now())))
                            try (PreparedStatement q =
                                    c.prepareStatement(
                                            "UPDATE users SET failed_attempts=failed_attempts+1, locked_until=CASE WHEN failed_attempts+1>=10 THEN DATE_ADD(UTC_TIMESTAMP(),INTERVAL 15 MINUTE) ELSE NULL END WHERE id=?")) {
                                q.setLong(1, id);
                                q.executeUpdate();
                            }
                        requireClusterReady();
                        c.commit();
                        requireClusterReady();
                        reply(res, 401, message("用户名或密码不正确，或账号暂时锁定"));
                        return;
                    }
                    try (PreparedStatement q =
                            c.prepareStatement(
                                    "UPDATE users SET failed_attempts=0,locked_until=NULL WHERE id=?")) {
                        q.setLong(1, id);
                        q.executeUpdate();
                    }
                    int shard = r.getInt(8);
                    String generation = r.getString(9);
                    requireClusterReady();
                    c.commit();
                    requireClusterReady();
                    ObjectNode out = message("登录成功");
                    completeLogin(
                            req, out, new SessionIdentity(id, version, shard, generation), name);
                    reply(res, 200, out);
                }
            } catch (Exception failure) {
                rollback(c);
                throw failure;
            }
        }
    }

    private void changePassword(HttpServletRequest req, HttpServletResponse res, JsonNode d)
            throws Exception {
        if (configuration.replicated()) {
            atomicAccount("password", req, res, d);
            return;
        }
        HttpSession s = req.getSession(false);
        SessionIdentity expected = identity(s);
        if (expected == null) {
            reply(res, 401, message("请先登录"));
            return;
        }
        String old = d.path("currentPassword").asText(""), next = d.path("newPassword").asText("");
        if (old.length() > 128 || !validPassword(next)) {
            reply(res, 400, message("新密码须为 12–128 位"));
            return;
        }
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] digest = hash(next, salt, ITERATIONS);
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try {
                if (!validIdentity(c, expected, true)) {
                    c.rollback();
                    invalidateMatching(s, expected);
                    reply(res, 401, message("登录已失效，请重新登录"));
                    return;
                }
                try (PreparedStatement p =
                        c.prepareStatement(
                                "SELECT password_salt,password_hash,password_iterations FROM users WHERE id=?")) {
                    p.setLong(1, expected.id());
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()
                                || !MessageDigest.isEqual(
                                        hash(old, r.getBytes(1), r.getInt(3)), r.getBytes(2))) {
                            c.rollback();
                            reply(res, 401, message("当前密码不正确"));
                            return;
                        }
                    }
                }
                try (PreparedStatement q =
                        c.prepareStatement(
                                "UPDATE users SET password_salt=?,password_hash=?,password_iterations=?,session_version=session_version+1 WHERE id=? AND session_version=?")) {
                    q.setBytes(1, salt);
                    q.setBytes(2, digest);
                    q.setInt(3, ITERATIONS);
                    q.setLong(4, expected.id());
                    q.setLong(5, expected.version());
                    if (q.executeUpdate() != 1) throw new SQLException("Password identity changed");
                }
                requireClusterReady();
                c.commit();
                requireClusterReady();
            } catch (Exception failure) {
                rollback(c);
                throw failure;
            }
        }
        invalidateMatching(s, expected);
        reply(res, 200, message("密码已修改，请重新登录"));
    }

    private void save(HttpServletRequest req, HttpServletResponse res, JsonNode d)
            throws Exception {
        HttpSession session = req.getSession(false);
        SessionIdentity user = identity(session);
        if (user == null) {
            reply(res, 401, message("请先登录"));
            return;
        }
        JsonNode revision = d.get("revision");
        JsonNode payload = d.get("data");
        if (revision == null
                || !revision.isIntegralNumber()
                || !revision.canConvertToLong()
                || revision.asLong() < 0
                || payload == null
                || !payload.isObject()
                || !payload.path("meta").isObject()) {
            reply(res, 400, message("数据格式无效"));
            return;
        }
        String operationId = d.path("operationId").asText("");
        if (!validUuid(operationId)) {
            reply(res, 400, message("保存操作编号无效，请刷新页面后重试"));
            return;
        }
        ReplicatedTransaction.operation(operationId);
        for (String key : new String[] {"products", "materials", "labor", "extras", "pools"}) {
            if (!payload.path(key).isArray()) {
                reply(res, 400, message("数据格式无效"));
                return;
            }
        }

        String snapshotJson = JSON.writeValueAsString(payload);
        long expectedRevision = revision.asLong();
        int rowsWritten;
        ProductLinks.Check productLinks = ProductLinks.check(payload);
        String requestHash =
                HexFormat.of()
                        .formatHex(
                                MessageDigest.getInstance("SHA-256")
                                        .digest(
                                                ("snapshot.save\n"
                                                                + expectedRevision
                                                                + "\n"
                                                                + JSON.writeValueAsString(
                                                                        canonical(payload)))
                                                        .getBytes(StandardCharsets.UTF_8)));
        if (expectedRevision == Long.MAX_VALUE) {
            reply(res, 409, message("云端版本已到达上限"));
            return;
        }
        long retryStarted = System.nanoTime();
        for (int attempt = 0; ; attempt++) {
            ReplicatedTransaction.startDataAttempt();
            if (!Objects.equals(identity(session), user) || !matchesBrowserIdentity(req, user)) {
                reply(res, 401, message("登录身份已改变，请重新登录"));
                return;
            }
            try (Connection connection = db()) {
                connection.setAutoCommit(false);
                try {
                    if (!validIdentity(connection, user, true)) {
                        connection.rollback();
                        invalidateMatching(session, user);
                        reply(res, 401, message("登录已失效，请重新登录"));
                        return;
                    }

                    // A committed receipt takes precedence over the current product link rules.
                    try (PreparedStatement lookup =
                            connection.prepareStatement(
                                    "SELECT request_hash,result_json"
                                            + " FROM ucost_operations"
                                            + " WHERE user_id=? AND user_shard=?"
                                            + " AND user_generation=? AND operation_id=?")) {
                        lookup.setLong(1, user.id());
                        lookup.setInt(2, user.shard());
                        lookup.setString(3, user.generation());
                        lookup.setString(4, operationId);
                        try (ResultSet receipt = lookup.executeQuery()) {
                            if (receipt.next()) {
                                if (!requestHash.equals(receipt.getString(1))) {
                                    connection.rollback();
                                    reply(res, 409, message("同一保存操作编号不能用于不同内容"));
                                    return;
                                }
                                JsonNode result = JSON.readTree(receipt.getString(2));
                                requireClusterReady();
                                connection.commit();
                                requireClusterReady();
                                reply(res, 200, result);
                                return;
                            }
                        }
                    }

                    // An old tab can replay the exact result but cannot create a legacy snapshot.
                    if (productLinks != ProductLinks.Check.VALID) {
                        connection.rollback();
                        boolean upgrade = productLinks == ProductLinks.Check.UPGRADE_REQUIRED;
                        ObjectNode refusal =
                                message(
                                        upgrade
                                                ? "请刷新页面以升级产品关联后再保存；未保存的数据请先导出 JSON。"
                                                : "产品关联标识无效，请核对数据；现有云端数据未更改。");
                        refusal.put(
                                        "code",
                                        upgrade
                                                ? "PRODUCT_LINKS_UPGRADE_REQUIRED"
                                                : "PRODUCT_LINKS_INVALID")
                                .put("dispatchState", "NOT_STARTED")
                                .put("operationId", operationId);
                        reply(res, upgrade ? 409 : 400, refusal);
                        return;
                    }

                    // Revision zero creates a snapshot. Later writes must match the stored revision.
                    if (expectedRevision == 0) {
                        try (PreparedStatement insert =
                                connection.prepareStatement(
                                        "INSERT INTO snapshots(user_id,user_shard,user_generation,revision,payload)"
                                                + " VALUES(?,?,?,1,?)")) {
                            insert.setLong(1, user.id());
                            insert.setInt(2, user.shard());
                            insert.setString(3, user.generation());
                            insert.setString(4, snapshotJson);
                            rowsWritten = insert.executeUpdate();
                        } catch (SQLIntegrityConstraintViolationException e) {
                            rowsWritten = 0;
                        }
                    } else {
                        try (PreparedStatement update =
                                connection.prepareStatement(
                                        "UPDATE snapshots"
                                                + " SET payload=?,revision=revision+1,updated_at=CURRENT_TIMESTAMP(6)"
                                                + " WHERE user_id=? AND user_shard=?"
                                                + " AND user_generation=? AND revision=?")) {
                            update.setString(1, snapshotJson);
                            update.setLong(2, user.id());
                            update.setInt(3, user.shard());
                            update.setString(4, user.generation());
                            update.setLong(5, expectedRevision);
                            rowsWritten = update.executeUpdate();
                        }
                    }

                    if (rowsWritten == 0) {
                        connection.rollback();
                    } else {
                        // Commit the receipt and the new revision together.
                        ObjectNode result = message("已保存到云端");
                        result.put("revision", expectedRevision + 1);
                        result.put("operationId", operationId);
                        try (PreparedStatement saveReceipt =
                                connection.prepareStatement(
                                        "INSERT INTO ucost_operations(user_id,user_shard,user_generation,operation_id,request_hash,result_json)"
                                                + " VALUES(?,?,?,?,?,?)")) {
                            saveReceipt.setLong(1, user.id());
                            saveReceipt.setInt(2, user.shard());
                            saveReceipt.setString(3, user.generation());
                            saveReceipt.setString(4, operationId);
                            saveReceipt.setString(5, requestHash);
                            saveReceipt.setString(6, JSON.writeValueAsString(result));
                            saveReceipt.executeUpdate();
                        }
                        requireClusterReady();
                        connection.commit();
                        requireClusterReady();
                        reply(res, 200, result);
                        return;
                    }
                } catch (Exception failure) {
                    ProvenRollback.rollback(connection, failure);
                    throw failure;
                }
            } catch (ProvenRollback failure) {
                if (ProvenRollback.retry(failure, attempt, retryStarted, res.isCommitted())) {
                    logRetry(failure);
                    continue;
                }
                knownRollback(res, failure, operationId);
                return;
            }
            break;
        }
        if (rowsWritten == 0) {
            reply(
                    res,
                    409,
                    message("云端数据已被其他设备更新，请先读取并核对，或导出本地 JSON 备份")
                            .put("code", "SNAPSHOT_REVISION_CONFLICT")
                            .put("dispatchState", "NOT_STARTED")
                            .put("operationId", operationId));
            return;
        }
    }

    static String retrySummary(ProvenRollback failure) {
        return "UCost transaction retry: sqlState="
                + failure.getSQLState()
                + " vendorCode="
                + failure.getErrorCode()
                + " stage="
                + failure.stage
                + " attempt=1";
    }

    private void logRetry(ProvenRollback failure) {
        if (getServletConfig() != null) getServletContext().log(retrySummary(failure));
    }

    private void knownRollback(HttpServletResponse res, ProvenRollback failure, String operation)
            throws IOException {
        logFailure(failure);
        if (res.isCommitted()) return;
        reply(
                res,
                503,
                message("事务已回滚，请保留原操作编号重试")
                        .put("code", "TRANSACTION_ROLLED_BACK")
                        .put("operationState", "ROLLED_BACK")
                        .put("operationId", operation));
    }

    static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = JSON.createObjectNode();
            java.util.List<String> names = new java.util.ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            java.util.Collections.sort(names);
            for (String name : names) sorted.set(name, canonical(node.get(name)));
            return sorted;
        }
        if (node.isArray()) {
            com.fasterxml.jackson.databind.node.ArrayNode array = JSON.createArrayNode();
            for (JsonNode child : node) array.add(canonical(child));
            return array;
        }
        return node;
    }

    private void atomicAccount(
            String action, HttpServletRequest req, HttpServletResponse res, JsonNode data)
            throws Exception {
        HttpSession session = req.getSession(false);
        SessionIdentity before = identity(session);
        String username = data.path("username").asText("").trim().toLowerCase(Locale.ROOT);
        if (action.equals("register") && before != null) {
            reply(res, 409, message("请先退出当前账号"));
            return;
        }
        if (action.equals("login")
                && before != null
                && !username.equals(session.getAttribute("username"))) {
            reply(res, 409, message("请先退出当前账号"));
            return;
        }
        AtomicAccountService.Principal actor =
                before == null
                        ? null
                        : new AtomicAccountService.Principal(
                                before.id(),
                                before.version(),
                                before.shard(),
                                before.generation(),
                                String.valueOf(session.getAttribute("username")));
        AtomicAccountService.Outcome result =
                new AtomicAccountService(configuration, this::db).run(action, data, actor);
        ObjectNode out = result.body().deepCopy();
        if (action.equals("login") && result.status() == 200 && result.principal() != null) {
            var user = result.principal();
            completeLogin(
                    req,
                    out,
                    new SessionIdentity(user.id(), user.version(), user.shard(), user.generation()),
                    user.username());
        }
        if (action.equals("password") && result.status() == 200)
            invalidateMatching(session, before);
        reply(res, result.status(), out);
    }

    private void operationStatus(HttpServletRequest req, HttpServletResponse res) throws Exception {
        SessionIdentity user = identity(req.getSession(false));
        String id = req.getParameter("operationId");
        if (user == null || !matchesBrowserIdentity(req, user)) {
            reply(res, 401, message("请先登录"));
            return;
        }
        if (!validUuid(id)) {
            reply(res, 400, message("操作编号无效"));
            return;
        }
        ReplicatedTransaction.operation(id);
        try (Connection c = db()) {
            c.setAutoCommit(false);
            if (!validIdentity(c, user, true)) {
                c.rollback();
                reply(res, 401, message("登录已失效，请重新登录"));
                return;
            }
            ObjectNode out = JSON.createObjectNode().put("operationId", id).put("state", "UNKNOWN");
            try (PreparedStatement p =
                    c.prepareStatement(
                            "SELECT result_json FROM ucost_operations WHERE user_id=? AND user_generation=? AND operation_id=?")) {
                p.setLong(1, user.id());
                p.setString(2, user.generation());
                p.setString(3, id);
                try (ResultSet r = p.executeQuery()) {
                    if (r.next()) {
                        out.put("state", "COMPLETED");
                        out.set("result", JSON.readTree(r.getString(1)));
                    }
                }
            }
            if (configuration.replicated() && out.path("state").asText().equals("UNKNOWN")) {
                String name = String.valueOf(req.getSession(false).getAttribute("username"));
                try (PreparedStatement p =
                        c.prepareStatement(
                                "SELECT status_code,result_json FROM ucost_auth_operations WHERE operation_id=? AND actor_key IN (?,?,?)")) {
                    p.setString(1, id);
                    p.setString(2, "user:" + user.id() + ":" + user.generation());
                    p.setString(3, "register:" + name);
                    p.setString(4, "login:" + name);
                    try (ResultSet r = p.executeQuery()) {
                        if (r.next()) {
                            out.put("state", "COMPLETED").put("httpStatus", r.getInt(1));
                            out.set("result", JSON.readTree(r.getString(2)).path("body"));
                        }
                    }
                }
            }
            c.commit();
            reply(res, 200, out);
        }
    }

    private void accountOperationStatus(
            HttpServletRequest req, HttpServletResponse res, JsonNode data) throws Exception {
        String id = data.path("operationId").asText(""), action = data.path("action").asText("");
        if (!validUuid(id) || !Set.of("register", "login", "password").contains(action)) {
            reply(res, 400, message("查询内容无效"));
            return;
        }
        SessionIdentity user = identity(req.getSession(false));
        String owner;
        if (action.equals("password")) {
            if (user == null || !matchesBrowserIdentity(req, user)) {
                reply(res, 401, message("请先登录后查询密码修改结果"));
                return;
            }
            owner = "user:" + user.id() + ":" + user.generation();
        } else {
            String name = data.path("username").asText("").trim().toLowerCase(Locale.ROOT);
            if (!validName(name)) {
                reply(res, 400, message("用户名格式无效"));
                return;
            }
            owner = action + ":" + name;
        }
        ReplicatedTransaction.operation(id);
        try (Connection c = db()) {
            c.setAutoCommit(false);
            ObjectNode out = JSON.createObjectNode().put("operationId", id).put("state", "UNKNOWN");
            try (PreparedStatement p =
                    c.prepareStatement(
                            "SELECT status_code FROM ucost_auth_operations WHERE operation_id=? AND action=? AND actor_key=?")) {
                p.setString(1, id);
                p.setString(2, action);
                p.setString(3, owner);
                try (ResultSet r = p.executeQuery()) {
                    if (r.next()) out.put("state", "COMPLETED").put("httpStatus", r.getInt(1));
                }
            }
            c.commit();
            reply(res, 200, out);
        }
    }
}
