package com.ucost;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;

/** Legacy disposable-schema migration and read-only atomic schema verification. */
public final class SchemaMigration {
    private SchemaMigration() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1)
            throw new IllegalArgumentException("Supply the private configuration file path");
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(Path.of(args[0]))) {
            properties.load(input);
        }
        ServerConfiguration configuration = new ServerConfiguration(properties);
        if (configuration.replicated())
            throw new IllegalArgumentException(
                    "Atomic deployment migration requires the reviewed maintenance SQL");
        if (!configuration.coordinatorActive())
            throw new IllegalArgumentException("Disposable migration is inactive");
        Class.forName("com.mysql.cj.jdbc.Driver");
        try (Connection c = configuration.openConnection()) {
            migrate(c);
        }
        System.out.println("UCost identity and operation schema is ready.");
    }

    static void migrate(Connection c) throws SQLException {
        addColumn(c, "users", "identity_shard", "SMALLINT NOT NULL DEFAULT 1");
        addColumn(c, "users", "generation", "CHAR(36) NULL");
        try (PreparedStatement find =
                        c.prepareStatement("SELECT id FROM users WHERE generation IS NULL");
                ResultSet rows = find.executeQuery();
                PreparedStatement update =
                        c.prepareStatement(
                                "UPDATE users SET generation=? WHERE id=? AND generation IS NULL")) {
            while (rows.next()) {
                update.setString(1, UUID.randomUUID().toString());
                update.setLong(2, rows.getLong(1));
                update.executeUpdate();
            }
        }
        try (Statement s = c.createStatement()) {
            s.executeUpdate("ALTER TABLE users MODIFY generation CHAR(36) NOT NULL");
            if (!index(c, "users", "uq_ucost_user_generation"))
                s.executeUpdate(
                        "CREATE UNIQUE INDEX uq_ucost_user_generation ON users(generation)");
        }
        addColumn(c, "snapshots", "user_shard", "SMALLINT NULL");
        addColumn(c, "snapshots", "user_generation", "CHAR(36) NULL");
        try (PreparedStatement find =
                        c.prepareStatement(
                                "SELECT s.user_id,u.identity_shard,u.generation FROM snapshots s JOIN users u ON u.id=s.user_id WHERE s.user_shard IS NULL OR s.user_generation IS NULL");
                ResultSet rows = find.executeQuery();
                PreparedStatement update =
                        c.prepareStatement(
                                "UPDATE snapshots SET user_shard=?,user_generation=? WHERE user_id=?")) {
            while (rows.next()) {
                update.setInt(1, rows.getInt(2));
                update.setString(2, rows.getString(3));
                update.setLong(3, rows.getLong(1));
                update.executeUpdate();
            }
        }
        try (Statement s = c.createStatement()) {
            s.executeUpdate("ALTER TABLE snapshots MODIFY user_shard SMALLINT NOT NULL");
            s.executeUpdate("ALTER TABLE snapshots MODIFY user_generation CHAR(36) NOT NULL");
            s.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS ucost_operations (user_id BIGINT UNSIGNED NOT NULL,user_shard SMALLINT NOT NULL,user_generation CHAR(36) NOT NULL,operation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,result_json JSON NOT NULL,created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),PRIMARY KEY(user_id,user_generation,operation_id),CONSTRAINT ucost_operation_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE) ENGINE=InnoDB");
        }
        verify(c);
    }

    static void verify(Connection c) throws SQLException {
        try (PreparedStatement s =
                        c.prepareStatement(
                                "SELECT u.id FROM users u WHERE u.identity_shard NOT IN(1,2) OR u.generation IS NULL OR LENGTH(u.generation)<>36 LIMIT 1");
                ResultSet r = s.executeQuery()) {
            if (r.next())
                throw new SQLException("Invalid user identity; migration requires correction");
        }
        try (PreparedStatement s =
                        c.prepareStatement(
                                "SELECT s.user_id FROM snapshots s LEFT JOIN users u ON u.id=s.user_id WHERE u.id IS NULL OR s.user_shard<>u.identity_shard OR s.user_generation<>u.generation OR s.user_shard IS NULL OR s.user_generation IS NULL LIMIT 1");
                ResultSet r = s.executeQuery()) {
            if (r.next())
                throw new SQLException("Snapshot identity mismatch; migration requires correction");
        }
        try (PreparedStatement s =
                c.prepareStatement("SELECT operation_id FROM ucost_operations WHERE 1=0")) {
            s.executeQuery().close();
        }
    }

    private static final Set<String> ATOMIC_TABLES =
            Set.of(
                    "users",
                    "snapshots",
                    "ucost_operations",
                    "ucost_auth_operations",
                    "ucost_atomic_guard",
                    "ucost_atomic_config");
    private static final String ATOMIC_TABLE_SQL =
            "'users','snapshots','ucost_operations','ucost_auth_operations','ucost_atomic_guard','ucost_atomic_config'";

    static void verifyAtomic(Connection c) throws SQLException {
        if ("MySQL".equals(c.getMetaData().getDatabaseProductName())) {
            verifyAtomicMySql(c);
            return;
        }
        verifyAtomicMetadata(c);
    }

    private static void verifyAtomicMySql(Connection c) throws SQLException {
        Set<String> primary = new HashSet<>();
        try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT TABLE_NAME FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND CONSTRAINT_TYPE='PRIMARY KEY' AND TABLE_NAME IN ("
                                        + ATOMIC_TABLE_SQL
                                        + ")");
                ResultSet r = q.executeQuery()) {
            while (r.next()) {
                String table = r.getString(1);
                if (table == null || !ATOMIC_TABLES.contains(table) || !primary.add(table))
                    throw new SQLException("Unexpected atomic UCost primary-key metadata");
            }
        }
        if (!primary.equals(ATOMIC_TABLES))
            throw new SQLException("Explicit primary keys are required for multi-primary UCost");
        try (PreparedStatement q =
                        c.prepareStatement(
                                "SELECT TABLE_NAME,DELETE_RULE,UPDATE_RULE FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME IN ("
                                        + ATOMIC_TABLE_SQL
                                        + ")");
                ResultSet r = q.executeQuery()) {
            while (r.next()) {
                String table = r.getString(1), delete = r.getString(2), update = r.getString(3);
                if (table == null
                        || !ATOMIC_TABLES.contains(table)
                        || !("RESTRICT".equals(delete) || "NO ACTION".equals(delete))
                        || !("RESTRICT".equals(update) || "NO ACTION".equals(update)))
                    throw new SQLException(
                            "Cascading or unknown foreign keys require offline migration");
            }
        }
        verifyAtomicEngines(c);
    }

    private static void verifyAtomicMetadata(Connection c) throws SQLException {
        for (String table :
                new String[] {
                    "users",
                    "snapshots",
                    "ucost_operations",
                    "ucost_auth_operations",
                    "ucost_atomic_guard",
                    "ucost_atomic_config"
                }) {
            try (ResultSet rows = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, table)) {
                if (!rows.next())
                    throw new SQLException(
                            "Explicit primary keys are required for multi-primary UCost");
            }
            try (ResultSet rows = c.getMetaData().getImportedKeys(c.getCatalog(), null, table)) {
                while (rows.next())
                    for (String column : new String[] {"DELETE_RULE", "UPDATE_RULE"}) {
                        short rule = rows.getShort(column);
                        if (rule != DatabaseMetaData.importedKeyRestrict
                                && rule != DatabaseMetaData.importedKeyNoAction)
                            throw new SQLException(
                                    "Cascading foreign keys require offline migration");
                    }
            }
        }
        verifyAtomicEngines(c);
    }

    private static void verifyAtomicEngines(Connection c) throws SQLException {
        try (PreparedStatement s =
                        c.prepareStatement(
                                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE' AND (ENGINE IS NULL OR ENGINE<>'InnoDB')");
                ResultSet r = s.executeQuery()) {
            if (!r.next() || r.getInt(1) != 0)
                throw new SQLException("Atomic UCost requires InnoDB");
        }
    }

    private static void addColumn(Connection c, String table, String column, String type)
            throws SQLException {
        boolean exists = false;
        try (ResultSet fields = c.getMetaData().getColumns(c.getCatalog(), null, table, column)) {
            exists = fields.next();
        }
        if (!exists)
            try (Statement s = c.createStatement()) {
                s.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
            }
    }

    private static boolean index(Connection c, String table, String name) throws SQLException {
        try (ResultSet indices =
                c.getMetaData().getIndexInfo(c.getCatalog(), null, table, false, false)) {
            while (indices.next())
                if (name.equalsIgnoreCase(indices.getString("INDEX_NAME"))) return true;
        }
        return false;
    }
}
