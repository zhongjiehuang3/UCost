package com.ucost;

import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;

/** Private deployment settings; only the validated server number is public. */
final class ServerConfiguration {
    static final String DEFAULT_ORIGIN = "https://ucost.zhongjiehuang.com";
    static final String DEFAULT_URL =
            "jdbc:mysql://127.0.0.1:3306/ucost_app?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC&connectTimeout=5000&socketTimeout=10000";
    private final Integer serverId;
    private final Set<String> publicOrigins;
    private final String url, user, password, atomicMigrationId, idempotencySecret, singleMysqlUuid;
    private final boolean coordinatorActive,
            clusterHealthRequired,
            replicated,
            singleDatabase,
            reuseUserIds;
    private final URI clusterHealthUrl, replicationAuthority;
    private final String clusterHealthToken;
    private final SingleDatabasePool singlePool;
    private final String singleDatabaseUrl;

    ServerConfiguration(Properties properties) {
        String id = properties.getProperty("server.id", "").trim();
        if (!id.isEmpty() && !id.matches("[1-9][0-9]*"))
            throw new IllegalArgumentException("server.id must be a positive integer");
        try {
            serverId = id.isEmpty() ? null : Integer.valueOf(id);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("server.id is out of range", invalid);
        }
        String mode = properties.getProperty("coordinator.mode", "active").trim();
        if (!mode.equals("active") && !mode.equals("passive"))
            throw new IllegalArgumentException("Invalid coordinator mode");
        coordinatorActive = mode.equals("active");
        String required = properties.getProperty("cluster.health.required", "false").trim();
        if (!required.equals("true") && !required.equals("false"))
            throw new IllegalArgumentException("Invalid cluster health requirement");
        clusterHealthRequired = Boolean.parseBoolean(required);
        clusterHealthToken = properties.getProperty("cluster.health.token", "").trim();
        String health = properties.getProperty("cluster.health.url", "").trim();
        clusterHealthUrl = health.isEmpty() ? null : URI.create(health);
        if (clusterHealthUrl != null
                && (!Set.of("http", "https").contains(clusterHealthUrl.getScheme())
                        || clusterHealthUrl.getHost() == null
                        || clusterHealthUrl.getRawUserInfo() != null
                        || clusterHealthUrl.getRawFragment() != null))
            throw new IllegalArgumentException("Invalid cluster health URL");
        LinkedHashSet<String> origins = new LinkedHashSet<>();
        for (String value :
                properties.getProperty("public.origins", DEFAULT_ORIGIN).split(",", -1)) {
            String origin = value.trim();
            URI parsed;
            try {
                parsed = URI.create(origin);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Invalid public origin");
            }
            if (!"https".equals(parsed.getScheme())
                    || parsed.getHost() == null
                    || parsed.getRawUserInfo() != null
                    || parsed.getRawQuery() != null
                    || parsed.getRawFragment() != null
                    || (parsed.getRawPath() != null && !parsed.getRawPath().isEmpty())
                    || parsed.getPort() == 0)
                throw new IllegalArgumentException(
                        "Public origins must be explicit HTTPS origins without paths");
            origins.add(origin);
        }
        publicOrigins = Set.copyOf(origins);
        url = properties.getProperty("url", DEFAULT_URL).trim();
        if (!url.startsWith("jdbc:mysql://"))
            throw new IllegalArgumentException("A MySQL JDBC URL is required");
        String replication = properties.getProperty("replication.enabled", "false").trim();
        if (!replication.equals("true") && !replication.equals("false"))
            throw new IllegalArgumentException("Invalid replication setting");
        String deployment = properties.getProperty("db.deployment", "replicated").trim();
        if (!Set.of("replicated", "single-database").contains(deployment))
            throw new IllegalArgumentException("Invalid database deployment mode");
        singleDatabase = deployment.equals("single-database");
        String reuse = properties.getProperty("db.userIdReuse.enabled", "false").trim();
        if (!Set.of("true", "false").contains(reuse))
            throw new IllegalArgumentException("Invalid user ID reuse setting");
        reuseUserIds = Boolean.parseBoolean(reuse);
        if (reuseUserIds && !singleDatabase)
            throw new IllegalArgumentException(
                    "User ID reuse requires the reviewed single database topology");
        if (singleDatabase && !Boolean.parseBoolean(replication))
            throw new IllegalArgumentException(
                    "Single database requires the existing atomic operation protocol");
        replicated = Boolean.parseBoolean(replication);
        singleMysqlUuid = properties.getProperty("db.mysqlUuid", "").trim();
        if (singleDatabase) {
            new SingleDatabasePermit(singleMysqlUuid);
            if (!"local-or-verified-ssh-tunnel"
                    .equals(properties.getProperty("db.single.transport")))
                throw new IllegalArgumentException("Explicit secure transport is required");
            validateSingleUrl(url, properties.getProperty("db.single.mysqlPort", ""));
            if (clusterHealthToken.length() < 32)
                throw new IllegalArgumentException("Private recovery token is required");
        }
        atomicMigrationId = properties.getProperty("atomic.migrationId", "").trim();
        idempotencySecret = properties.getProperty("idempotency.secret", "");
        if (replicated) {
            if (!"atomic".equals(properties.getProperty("transaction.backend"))
                    || !atomicMigrationId.matches("[0-9a-f-]{36}")
                    || idempotencySecret.length() < 32)
                throw new IllegalArgumentException(
                        "Replicated UCost requires the migrated atomic transaction protocol");
            ReplicationAuthority.validateDatabase(url);
            if (singleDatabase) replicationAuthority = null;
            else {
                if (!clusterHealthRequired
                        || clusterHealthUrl == null
                        || !"127.0.0.1".equals(clusterHealthUrl.getHost()))
                    throw new IllegalArgumentException(
                            "Atomic UCost requires the private live health gate");
                replicationAuthority =
                        ReplicationAuthority.authority(
                                properties.getProperty("cluster.authority.url", ""),
                                clusterHealthToken);
            }
        } else replicationAuthority = null;
        user = properties.getProperty("user", "");
        password = properties.getProperty("password", "");
        String poolEnabled = properties.getProperty("db.single.pool.enabled", "false").trim();
        if (!Set.of("true", "false").contains(poolEnabled)
                || ("true".equals(poolEnabled) && !singleDatabase))
            throw new IllegalArgumentException("Invalid single database pool setting");
        singleDatabaseUrl = singleDatabaseUrl(properties);
        singlePool =
                "true".equals(poolEnabled)
                        ? new SingleDatabasePool(
                                singleDatabaseUrl,
                                user,
                                password,
                                URI.create(url.substring(5)).getPath().substring(1))
                        : null;
    }

    Integer serverId() {
        return serverId;
    }

    boolean coordinatorActive() {
        return coordinatorActive;
    }

    boolean clusterHealthRequired() {
        return clusterHealthRequired;
    }

    boolean replicated() {
        return replicated;
    }

    boolean singleDatabase() {
        return singleDatabase;
    }

    boolean singleDatabasePoolEnabled() {
        return singleDatabase && singlePool != null;
    }

    boolean reuseUserIds() {
        return reuseUserIds;
    }

    String idempotencySecret() {
        return idempotencySecret;
    }

    String protectionMode() throws SQLException {
        if (singleDatabase) {
            verifyRecovery();
            return "single";
        }
        return replicated
                ? DurableReplicationPermit.acquire(replicationAuthority, clusterHealthToken)
                        .fields
                        .get("Mode")
                : "legacy";
    }

    URI clusterHealthUrl() {
        return clusterHealthUrl;
    }

    String clusterHealthToken() {
        return clusterHealthToken;
    }

    boolean permitsRecoveryProbe(String authorization) {
        return clusterHealthToken.length() >= 32
                && authorization != null
                && java.security.MessageDigest.isEqual(
                        ("Bearer " + clusterHealthToken)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        authorization.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    boolean allowsOrigin(String origin) {
        return origin != null && publicOrigins.contains(origin);
    }

    Connection openConnection() throws SQLException {
        if (singleDatabase && ReplicatedTransaction.hasSingleSession())
            throw new SQLException("Nested single-database sessions are prohibited");
        if (!replicated
                && !url.matches(
                        "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/ucost_validation_[a-z0-9_]+(?:\\?.*)?"))
            throw new SQLException(
                    "Business schemas require the atomic replicated transaction protocol");
        String boundedUrl = singleDatabase ? singleDatabaseUrl : replicated ? atomicUrl(url) : url;
        Connection connection =
                singlePool != null
                        ? singlePool.open()
                        : singleDatabase
                                ? BoundedDatabaseConnections.open(
                                        () ->
                                                DriverManager.getConnection(
                                                        boundedUrl, user, password))
                                : DriverManager.getConnection(boundedUrl, user, password);
        try {
            if (singleDatabase)
                return ReplicatedTransaction.openSingle(
                        connection, singleMysqlUuid, atomicMigrationId, singlePool);
            if (replicated)
                return ReplicatedTransaction.open(
                        connection, replicationAuthority, clusterHealthToken, atomicMigrationId);
            return connection;
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.close();
            } catch (SQLException close) {
                failure.addSuppressed(close);
            }
            throw failure;
        }
    }

    void verifyRecovery() throws SQLException {
        if (!replicated) throw new SQLException("Business recovery requires the atomic protocol");
        CommitPermit permit =
                singleDatabase
                        ? new SingleDatabasePermit(singleMysqlUuid)
                        : DurableReplicationPermit.acquire(
                                replicationAuthority, clusterHealthToken);
        String boundedUrl = singleDatabase ? singleDatabaseUrl : atomicUrl(url);
        try (Connection c =
                singlePool != null
                        ? singlePool.open()
                        : singleDatabase
                                ? BoundedDatabaseConnections.open(
                                        () ->
                                                DriverManager.getConnection(
                                                        boundedUrl, user, password))
                                : DriverManager.getConnection(boundedUrl, user, password)) {
            try {
                if (!singleDatabase)
                    try (var s = c.createStatement()) {
                        s.execute("SET SESSION group_replication_consistency='BEFORE_AND_AFTER'");
                    }
                permit.bind(c);
                verifyReadOnlyRecovery(c, atomicMigrationId);
                permit.same();
            } catch (SQLException | RuntimeException e) {
                if (singlePool != null) singlePool.discard(c);
                throw e;
            }
        }
    }

    void close() {
        if (singlePool != null) singlePool.close();
    }

    void warmStartupRecovery() throws SQLException {
        if (singlePool != null)
            StartupWarmup.run(this::verifyRecovery, singlePool::retire, 25_000, 4_000);
    }

    static void verifyReadOnlyRecovery(Connection c, String migration) throws SQLException {
        c.setReadOnly(true);
        SchemaMigration.verify(c);
        SchemaMigration.verifyAtomic(c);
        try (var s =
                        c.prepareStatement(
                                "SELECT protocol_version,migration_id FROM ucost_atomic_config WHERE id=1");
                var r = s.executeQuery()) {
            if (!r.next() || r.getInt(1) != 1 || !migration.equals(r.getString(2)))
                throw new SQLException("Atomic UCost recovery identity mismatch");
        }
        // Validate actual SELECT privileges as well as metadata visibility, without
        // acquiring/updating the certification guard or recursively checking /ready.
        for (String table :
                new String[] {
                    "users",
                    "snapshots",
                    "ucost_operations",
                    "ucost_auth_operations",
                    "ucost_atomic_guard"
                })
            try (var s = c.prepareStatement("SELECT * FROM " + table + " WHERE 1=0");
                    var r = s.executeQuery()) {}
    }

    static void validateSingleUrl(String value, String expectedPort) {
        ReplicationAuthority.validateDatabase(value);
        URI endpoint = URI.create(value.substring(5));
        if (!expectedPort.matches("[1-9][0-9]{0,4}")
                || !expectedPort.equals(Integer.toString(endpoint.getPort())))
            throw new IllegalArgumentException("Explicit single database port does not match URL");
        int count = 0;
        String query = endpoint.getRawQuery();
        if (query != null)
            for (String part : query.split("&", -1)) {
                String[] pair = part.split("=", 2);
                if (!pair[0].matches("[A-Za-z][A-Za-z0-9]*"))
                    throw new IllegalArgumentException("Encoded or invalid JDBC property name");
                if (pair[0].equalsIgnoreCase("sslMode")) {
                    count++;
                    if (pair.length != 2 || !pair[1].equalsIgnoreCase("VERIFY_IDENTITY"))
                        throw new IllegalArgumentException("Verified-identity TLS required");
                }
                if (Set.of("useSSL", "requireSSL", "verifyServerCertificate").stream()
                        .anyMatch(key -> key.equalsIgnoreCase(pair[0])))
                    throw new IllegalArgumentException("Legacy TLS flags prohibited");
            }
        if (count != 1)
            throw new IllegalArgumentException("Exactly one verified-identity TLS mode required");
    }

    private String singleDatabaseUrl(Properties properties) {
        String connect = properties.getProperty("db.single.compute.connectTimeoutMs");
        String socket = properties.getProperty("db.single.compute.socketTimeoutMs");
        if (connect == null && socket == null)
            return singleDatabase ? atomicUrl(url, 3000, 15000) : null;

        URI route = URI.create(url.substring(5));
        if (!singleDatabase
                || !Integer.valueOf(3).equals(serverId)
                || !"127.0.0.1".equals(route.getHost())
                || route.getPort() != 13321
                || !"/ucost_app".equals(route.getRawPath()))
            throw new IllegalArgumentException(
                    "Compute database timeouts require the node 3 tunnel");
        return atomicUrl(
                url, computeTimeout(connect, 3000, 15000), computeTimeout(socket, 15000, 45000));
    }

    private static int computeTimeout(String value, int minimum, int maximum) {
        if (value == null || !value.matches("[1-9][0-9]{3,4}"))
            throw new IllegalArgumentException(
                    "Compute database timeouts must be explicit milliseconds");
        int timeout = Integer.parseInt(value);
        if (timeout < minimum || timeout > maximum)
            throw new IllegalArgumentException(
                    "Compute database timeout outside its allowed range");
        return timeout;
    }

    static String atomicUrl(String value) {
        return atomicUrl(value, 3000, 120000);
    }

    private static String atomicUrl(String value, int connectTimeout, int socketTimeout) {
        String[] parts = value.split("\\?", 2);
        java.util.List<String> settings = new java.util.ArrayList<>();
        Set<String> controlled =
                Set.of(
                        "autoreconnect",
                        "autoreconnectforpools",
                        "reconnectattxend",
                        "allowmultiqueries",
                        "connecttimeout",
                        "sockettimeout",
                        "useserverprepstmts",
                        "connectiontimezone",
                        "servertimezone",
                        "forceconnectiontimezonetosession",
                        "databaseterm",
                        "cacheprepstmts",
                        "prepstmtcachesize",
                        "prepstmtcachesqllimit");
        if (parts.length == 2)
            for (String part : parts[1].split("&"))
                if (!controlled.contains(part.split("=", 2)[0].toLowerCase(java.util.Locale.ROOT)))
                    settings.add(part);
        settings.addAll(
                java.util.List.of(
                        "autoReconnect=false",
                        "autoReconnectForPools=false",
                        "reconnectAtTxEnd=false",
                        "allowMultiQueries=false",
                        "connectTimeout=" + connectTimeout,
                        "socketTimeout=" + socketTimeout,
                        "useServerPrepStmts=true",
                        "cachePrepStmts=true",
                        "prepStmtCacheSize=64",
                        "prepStmtCacheSqlLimit=4096",
                        "databaseTerm=CATALOG",
                        "connectionTimeZone=UTC",
                        "forceConnectionTimeZoneToSession=true"));
        return parts[0] + "?" + String.join("&", settings);
    }
}
