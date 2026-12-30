package com.ucost;

import java.lang.reflect.*;
import java.net.URI;
import java.sql.*;
import java.util.*;

/** Guarded local InnoDB transaction, certified across equal GR members at commit. */
final class ReplicatedTransaction implements InvocationHandler {
    private static final ThreadLocal<String> DURABILITY = new ThreadLocal<>();
    private static final ThreadLocal<CommitPermit> ACTIVE_SINGLE = new ThreadLocal<>();
    private static final ThreadLocal<String> OPERATION = new ThreadLocal<>();
    private static final ThreadLocal<String> FAILURE_STAGE = new ThreadLocal<>();

    static void startDataAttempt() {
        FAILURE_STAGE.remove();
    }

    static String failureStage() {
        return Objects.requireNonNullElse(FAILURE_STAGE.get(), "UNCLASSIFIED");
    }

    static <T extends SQLException> T failure(T e, String stage) {
        FAILURE_STAGE.set(stage);
        return e;
    }

    private final Connection physical;
    private final CommitPermit permit;
    private final SingleDatabasePool pool;
    private final boolean single;
    private final Thread owner = Thread.currentThread();
    private Connection exposed;
    private boolean ended;

    private ReplicatedTransaction(Connection c, CommitPermit permit, SingleDatabasePool pool) {
        this.physical = c;
        this.permit = permit;
        this.pool = pool;
        this.single = permit instanceof SingleDatabasePermit;
    }

    private void discard() {
        if (pool != null) pool.discard(physical);
    }

    private static SQLException classify(SQLException failure, String stage, boolean single) {
        if (single && !(failure.getErrorCode() == 1213 && "40001".equals(failure.getSQLState())))
            return failure;
        return ProvenRollback.classify(failure, stage);
    }

    static void operation(String id) {
        OPERATION.set(id);
        DURABILITY.remove();
        FAILURE_STAGE.remove();
    }

    static void clear() {
        OPERATION.remove();
        DURABILITY.remove();
        FAILURE_STAGE.remove();
    }

    static boolean hasSingleSession() {
        return ACTIVE_SINGLE.get() != null;
    }

    static boolean ownsSingleGuard(Connection connection) {
        if (connection == null || !Proxy.isProxyClass(connection.getClass())) return false;
        InvocationHandler handler = Proxy.getInvocationHandler(connection);
        return handler instanceof ReplicatedTransaction tx
                && tx.exposed == connection
                && tx.single
                && !tx.ended
                && tx.owner == Thread.currentThread()
                && ACTIVE_SINGLE.get() == tx.permit;
    }

    static boolean singleSessionReady() {
        try {
            CommitPermit p = ACTIVE_SINGLE.get();
            if (p == null) return false;
            p.same();
            return true;
        } catch (SQLException failure) {
            return false;
        }
    }

    static String durability() {
        return DURABILITY.get();
    }

    static Connection open(Connection c, URI authority, String token, String migration)
            throws SQLException {
        try {
            // This fresh grant is the one bound to the actual physical session.
            // Never replace it with the discarded factory preflight or a cache.
            DurableReplicationPermit p = DurableReplicationPermit.acquire(authority, token);
            try (Statement s = c.createStatement()) {
                s.execute("SET SESSION group_replication_consistency='BEFORE_AND_AFTER'");
            }
            return open(c, p, migration);
        } catch (SQLException | RuntimeException e) {
            try {
                c.rollback();
            } catch (Exception cleanup) {
                e.addSuppressed(cleanup);
            }
            try {
                c.close();
            } catch (Exception cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    static Connection openSingle(Connection c, String uuid, String migration) throws SQLException {
        return openSingle(c, uuid, migration, null);
    }

    static Connection openSingle(
            Connection c, String uuid, String migration, SingleDatabasePool pool)
            throws SQLException {
        return open(c, new SingleDatabasePermit(uuid), migration, pool);
    }

    private static Connection open(Connection c, CommitPermit p, String migration)
            throws SQLException {
        return open(c, p, migration, null);
    }

    private static Connection open(
            Connection c, CommitPermit p, String migration, SingleDatabasePool pool)
            throws SQLException {
        try {
            p.bind(c);
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try (PreparedStatement s =
                            c.prepareStatement(
                                    "SELECT protocol_version,migration_id FROM ucost_atomic_config WHERE id=1");
                    ResultSet r = s.executeQuery()) {
                if (!r.next()
                        || r.getInt(1) != 1
                        || migration == null
                        || !migration.equals(r.getString(2)))
                    throw new SQLException("Atomic UCost migration marker mismatch");
            }
            SchemaMigration.verifyAtomic(c);
            try (Statement s = c.createStatement()) {
                try {
                    if (s.executeUpdate(
                                    "UPDATE ucost_atomic_guard SET version=version+1 WHERE id=1")
                            != 1) throw new SQLException("Atomic guard is missing");
                } catch (SQLException failure) {
                    throw failure(
                            classify(failure, "GUARD_SQL", p instanceof SingleDatabasePermit),
                            "GUARD_SQL");
                }
            }
            ReplicatedTransaction handler = new ReplicatedTransaction(c, p, pool);
            handler.exposed =
                    (Connection)
                            Proxy.newProxyInstance(
                                    ReplicatedTransaction.class.getClassLoader(),
                                    new Class<?>[] {Connection.class},
                                    handler);
            if (p instanceof SingleDatabasePermit) {
                if (ACTIVE_SINGLE.get() != null)
                    throw new SQLException("Nested single-database sessions are prohibited");
                ACTIVE_SINGLE.set(p);
            }
            return handler.exposed;
        } catch (SQLException | RuntimeException e) {
            try {
                c.rollback();
            } catch (Exception cleanup) {
                e.addSuppressed(cleanup);
            }
            if (pool != null) pool.discard(c);
            try {
                c.close();
            } catch (Exception cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();
        if (name.equals("toString")) return "Guarded replicated UCost connection";
        if (name.equals("equals")) return proxy == args[0];
        if (name.equals("hashCode")) return System.identityHashCode(proxy);
        if (Set.of(
                        "prepareCall",
                        "nativeSQL",
                        "abort",
                        "setClientInfo",
                        "setTypeMap",
                        "setHoldability",
                        "setShardingKey",
                        "setShardingKeyIfValid")
                .contains(name))
            throw new SQLException("External connection or session effects are prohibited");
        if (name.equals("unwrap"))
            throw new SQLException("Physical connection access is prohibited");
        if (name.equals("isWrapperFor")) return false;
        if (name.equals("setCatalog") || name.equals("setSchema"))
            throw new SQLException("Atomic UCost catalog cannot change");
        if (name.equals("setAutoCommit")) {
            if (Boolean.TRUE.equals(args[0]))
                throw new SQLException("Atomic transactions cannot enable autocommit");
            return null;
        }
        if (name.equals("getAutoCommit")) return false;
        if (name.equals("setSavepoint")
                || name.equals("releaseSavepoint")
                || (name.equals("rollback") && args != null && args.length > 0))
            throw new SQLException("Partial rollback would bypass atomic certification");
        if (name.equals("setTransactionIsolation")
                && (Integer) args[0] != Connection.TRANSACTION_READ_COMMITTED)
            throw new SQLException("Atomic mode requires READ COMMITTED");
        if ((name.equals("prepareStatement") || name.equals("prepareCall"))
                && args != null
                && args[0] instanceof String sql) checkSql(sql);
        if (name.equals("commit")) {
            if (ended) throw new SQLException("Transaction already ended");
            try {
                permit.same();
            } catch (SQLException e) {
                discard();
                throw failure(e, "PRECOMMIT_AUTHORITY");
            } catch (RuntimeException | Error e) {
                discard();
                throw e;
            }
            ended = true;
            try {
                physical.commit();
            } catch (SQLException failure) {
                discard();
                throw failure(classify(failure, "PHYSICAL_COMMIT", single), "PHYSICAL_COMMIT");
            } catch (RuntimeException | Error failure) {
                discard();
                throw failure;
            }
            String id = OPERATION.get();
            if (id == null) id = UUID.randomUUID().toString();
            try {
                DURABILITY.set(permit.confirm(physical, id));
            } catch (SQLException e) {
                discard();
                throw failure(e, "POSTCOMMIT_CONFIRM");
            } catch (RuntimeException | Error e) {
                discard();
                throw e;
            }
            return null;
        }
        if (name.equals("rollback")) {
            ended = true;
            try {
                return invokePhysical(method, args);
            } catch (Throwable e) {
                discard();
                throw e;
            }
        }
        if (name.equals("close")) {
            try {
                if (!ended)
                    try {
                        physical.rollback();
                    } catch (SQLException e) {
                        discard();
                        throw e;
                    }
            } finally {
                try {
                    physical.close();
                } catch (SQLException e) {
                    discard();
                    throw e;
                } finally {
                    if (single && ACTIVE_SINGLE.get() == permit) ACTIVE_SINGLE.remove();
                }
            }
            return null;
        }
        Object value = invokePhysical(method, args);
        if (value instanceof Statement s) return wrapStatement(s);
        if (value instanceof DatabaseMetaData m)
            return Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] {DatabaseMetaData.class},
                    (p, f, a) -> {
                        if (f.getName().equals("getConnection")) return exposed;
                        if (f.getName().equals("unwrap"))
                            throw new SQLException("Unwrap prohibited");
                        if (f.getName().equals("isWrapperFor")) return false;
                        try {
                            Object result = f.invoke(m, a);
                            if (result instanceof ResultSet r) {
                                return wrapRows(r, null);
                            }
                            return result;
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        return value;
    }

    private Object invokePhysical(Method m, Object[] args) throws Throwable {
        try {
            return m.invoke(physical, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private Object wrapStatement(Statement s) {
        Class<?> kind =
                s instanceof CallableStatement
                        ? CallableStatement.class
                        : s instanceof PreparedStatement
                                ? PreparedStatement.class
                                : Statement.class;
        final Object[] exposedStatement = new Object[1];
        exposedStatement[0] =
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {kind},
                        (p, m, a) -> {
                            if (m.getName().equals("getConnection")) return exposed;
                            if (m.getName().equals("unwrap"))
                                throw new SQLException("Unwrap prohibited");
                            if (m.getName().equals("isWrapperFor")) return false;
                            if ((m.getName().startsWith("execute")
                                            || m.getName().equals("addBatch"))
                                    && a != null
                                    && a.length > 0
                                    && a[0] instanceof String sql) {
                                checkSql(sql);
                            }
                            try {
                                Object value = m.invoke(s, a);
                                if (value instanceof ResultSet r)
                                    return wrapRows(r, exposedStatement[0]);
                                return value;
                            } catch (InvocationTargetException e) {
                                Throwable failure = e.getCause();
                                if (!ended
                                        && m.getName().startsWith("execute")
                                        && failure instanceof SQLException sql)
                                    throw failure(
                                            classify(sql, "STATEMENT_SQL", single),
                                            "STATEMENT_SQL");
                                throw failure;
                            }
                        });
        return exposedStatement[0];
    }

    private ResultSet wrapRows(ResultSet r, Object statement) {
        return (ResultSet)
                Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (p, m, a) -> {
                            if (m.getName().equals("getStatement")) {
                                if (statement != null) return statement;
                                Statement original = r.getStatement();
                                if (original == null) {
                                    return null;
                                }
                                return wrapStatement(original);
                            }
                            if (m.getName().equals("unwrap"))
                                throw new SQLException("Unwrap prohibited");
                            if (m.getName().equals("isWrapperFor")) return false;
                            try {
                                return m.invoke(r, a);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
    }

    private static void checkSql(String sql) throws SQLException {
        String normalized = sql.stripLeading();
        if (normalized.contains(";")
                || normalized.contains("/*")
                || normalized.contains("--")
                || normalized.contains("#")
                || normalized.matches("(?is).*(?<!@)@(?!@).*")
                || normalized.matches(
                        "(?is).*\\b(?:GET_LOCK|RELEASE_LOCK|RELEASE_ALL_LOCKS|SLEEP|BENCHMARK)\\s*\\(.*")
                || normalized.matches("(?is).*\\bINTO\\s+(?:OUTFILE|DUMPFILE)\\b.*")
                || !normalized.matches("(?is)(?:SELECT|INSERT|UPDATE|DELETE)\\b.*"))
            throw new SQLException(
                    "Only single transactional DML statements without session effects are allowed");
    }
}
