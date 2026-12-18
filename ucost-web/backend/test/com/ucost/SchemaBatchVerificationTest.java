package com.ucost;

import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SchemaBatchVerificationTest {
    static final String[] TABLES = {
        "users",
        "snapshots",
        "ucost_operations",
        "ucost_auth_operations",
        "ucost_atomic_guard",
        "ucost_atomic_config"
    };
    static final String LIST =
            "'users','snapshots','ucost_operations','ucost_auth_operations','ucost_atomic_guard','ucost_atomic_config'";

    static class Fixture implements AutoCloseable {
        final Connection raw;
        int pkCalls, fkCalls, selects, badEngines;
        String product = "MySQL";
        boolean overrideRule;
        String rule;

        Fixture() throws Exception {
            raw =
                    DriverManager.getConnection(
                            "jdbc:h2:mem:schema-batch-"
                                    + UUID.randomUUID()
                                    + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            try (Statement q = raw.createStatement()) {
                for (String table : TABLES)
                    q.execute("CREATE TABLE " + table + "(id INT PRIMARY KEY,owner INT)");
                q.execute(
                        "ALTER TABLE snapshots ADD CONSTRAINT fk_owner FOREIGN KEY(owner) REFERENCES users(id) ON DELETE RESTRICT ON UPDATE NO ACTION");
            }
        }

        Object invoke(Method m, Object receiver, Object[] args) throws Throwable {
            try {
                return m.invoke(receiver, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }

        ResultSet rules(ResultSet rows, boolean jdbc) {
            return (ResultSet)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {ResultSet.class},
                            (p, m, a) -> {
                                if (overrideRule
                                        && jdbc
                                        && m.getName().equals("getShort")
                                        && a[0] instanceof String key
                                        && Set.of("DELETE_RULE", "UPDATE_RULE").contains(key))
                                    return (short) (rule == null ? 0 : 99);
                                if (overrideRule
                                        && !jdbc
                                        && m.getName().equals("getString")
                                        && a[0] instanceof Integer index
                                        && (index == 2 || index == 3)) return rule;
                                return invoke(m, rows, a);
                            });
        }

        Connection connection() throws Exception {
            DatabaseMetaData original = raw.getMetaData();
            DatabaseMetaData metadata =
                    (DatabaseMetaData)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {DatabaseMetaData.class},
                                    (p, m, a) -> {
                                        if (m.getName().equals("getDatabaseProductName"))
                                            return product;
                                        if (m.getName().equals("getPrimaryKeys")) {
                                            pkCalls++;
                                            return invoke(m, original, a);
                                        }
                                        if (m.getName().equals("getImportedKeys")) {
                                            fkCalls++;
                                            return rules((ResultSet) invoke(m, original, a), true);
                                        }
                                        return invoke(m, original, a);
                                    });
            return (Connection)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (p, m, a) -> {
                                if (m.getName().equals("getMetaData")) return metadata;
                                if (m.getName().equals("prepareStatement")) {
                                    String sql = (String) a[0];
                                    assertTrue(
                                            sql.startsWith("SELECT "),
                                            "verification must not mutate schema/data");
                                    selects++;
                                    String translated;
                                    boolean fk = false;
                                    if (sql.contains("information_schema.TABLE_CONSTRAINTS")) {
                                        assertTrue(sql.contains("CONSTRAINT_SCHEMA=DATABASE()"));
                                        assertTrue(sql.contains("CONSTRAINT_TYPE='PRIMARY KEY'"));
                                        assertTrue(sql.contains("TABLE_NAME IN (" + LIST + ")"));
                                        translated =
                                                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=CURRENT_SCHEMA() AND CONSTRAINT_TYPE='PRIMARY KEY' AND TABLE_NAME IN ("
                                                        + LIST
                                                        + ")";
                                    } else if (sql.contains(
                                            "information_schema.REFERENTIAL_CONSTRAINTS")) {
                                        assertTrue(sql.contains("CONSTRAINT_SCHEMA=DATABASE()"));
                                        assertTrue(sql.contains("TABLE_NAME IN (" + LIST + ")"));
                                        fk = true;
                                        translated =
                                                "SELECT t.TABLE_NAME,r.DELETE_RULE,r.UPDATE_RULE FROM INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS r JOIN INFORMATION_SCHEMA.TABLE_CONSTRAINTS t ON t.CONSTRAINT_SCHEMA=r.CONSTRAINT_SCHEMA AND t.CONSTRAINT_NAME=r.CONSTRAINT_NAME WHERE r.CONSTRAINT_SCHEMA=CURRENT_SCHEMA() AND t.TABLE_NAME IN ("
                                                        + LIST
                                                        + ")";
                                    } else {
                                        assertEquals(
                                                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE' AND (ENGINE IS NULL OR ENGINE<>'InnoDB')",
                                                sql);
                                        translated = "SELECT " + badEngines;
                                    }
                                    PreparedStatement q = raw.prepareStatement(translated);
                                    boolean foreign = fk;
                                    return Proxy.newProxyInstance(
                                            getClass().getClassLoader(),
                                            new Class<?>[] {PreparedStatement.class},
                                            (s, n, b) -> {
                                                if (n.getName().equals("executeQuery")) {
                                                    ResultSet rows = q.executeQuery();
                                                    return foreign ? rules(rows, false) : rows;
                                                }
                                                return invoke(n, q, b);
                                            });
                                }
                                if (Set.of(
                                                "commit",
                                                "rollback",
                                                "setAutoCommit",
                                                "createStatement",
                                                "prepareCall")
                                        .contains(m.getName()))
                                    throw new SQLException(
                                            "Verifier must not mutate connection state or execute arbitrary SQL");
                                return invoke(m, raw, a);
                            });
        }

        void reset() {
            pkCalls = fkCalls = selects = 0;
        }

        boolean accepted(boolean legacy) throws Exception {
            try {
                if (legacy) LegacySchemaMigration.verifyAtomic(connection());
                else SchemaMigration.verifyAtomic(connection());
                return true;
            } catch (SQLException expected) {
                return false;
            }
        }

        void foreignKey(String deletion, String update) throws Exception {
            try (Statement q = raw.createStatement()) {
                q.execute("ALTER TABLE snapshots DROP CONSTRAINT fk_owner");
                q.execute(
                        "ALTER TABLE snapshots ADD CONSTRAINT fk_owner FOREIGN KEY(owner) REFERENCES users(id) ON DELETE "
                                + deletion
                                + " ON UPDATE "
                                + update);
            }
        }

        public void close() throws Exception {
            raw.close();
        }
    }

    @Test
    void mysqlUsesThreeFixedSelectsAndMatchesLegacyValidSchema() throws Exception {
        try (Fixture f = new Fixture()) {
            assertTrue(f.accepted(true));
            assertEquals(6, f.pkCalls);
            assertEquals(6, f.fkCalls);
            assertEquals(1, f.selects);
            f.reset();
            assertTrue(f.accepted(false));
            assertEquals(0, f.pkCalls);
            assertEquals(0, f.fkCalls);
            assertEquals(3, f.selects);
        }
    }

    @Test
    void nonMysqlKeepsLegacyMetadataPathAndQueries() throws Exception {
        try (Fixture f = new Fixture()) {
            f.product = "H2";
            assertTrue(f.accepted(false));
            assertEquals(6, f.pkCalls);
            assertEquals(6, f.fkCalls);
            assertEquals(1, f.selects);
        }
    }

    @Test
    void missingEachRequiredPrimaryKeyRejectsAndCompositeKeyIsAccepted() throws Exception {
        for (String table : TABLES)
            try (Fixture f = new Fixture()) {
                try (Statement q = f.raw.createStatement()) {
                    q.execute("ALTER TABLE snapshots DROP CONSTRAINT fk_owner");
                    q.execute("ALTER TABLE " + table + " DROP PRIMARY KEY");
                }
                assertFalse(f.accepted(true), table);
                assertFalse(f.accepted(false), table);
            }
        try (Fixture f = new Fixture()) {
            try (Statement q = f.raw.createStatement()) {
                q.execute("ALTER TABLE ucost_operations DROP PRIMARY KEY");
                q.execute("ALTER TABLE ucost_operations ALTER COLUMN owner SET NOT NULL");
                q.execute("ALTER TABLE ucost_operations ADD PRIMARY KEY(id,owner)");
            }
            assertTrue(f.accepted(true));
            assertTrue(f.accepted(false));
        }
    }

    @Test
    void everyCascadeOrUnknownRuleRejectsWhileRestrictAndNoActionPass() throws Exception {
        for (String deletion : List.of("RESTRICT", "NO ACTION"))
            for (String update : List.of("RESTRICT", "NO ACTION"))
                try (Fixture f = new Fixture()) {
                    f.foreignKey(deletion, update);
                    assertTrue(f.accepted(true));
                    assertTrue(f.accepted(false));
                }
        for (String deletion : List.of("CASCADE", "SET NULL", "SET DEFAULT"))
            try (Fixture f = new Fixture()) {
                f.foreignKey(deletion, "RESTRICT");
                assertFalse(f.accepted(true));
                assertFalse(f.accepted(false));
            }
        for (String update : List.of("CASCADE", "SET NULL", "SET DEFAULT"))
            try (Fixture f = new Fixture()) {
                f.foreignKey("RESTRICT", update);
                assertFalse(f.accepted(true));
                assertFalse(f.accepted(false));
            }
        for (String rule : new String[] {null, "UNKNOWN", "restrict", ""})
            try (Fixture f = new Fixture()) {
                f.overrideRule = true;
                f.rule = rule;
                assertFalse(f.accepted(true));
                assertFalse(f.accepted(false));
            }
    }

    @Test
    void engineCheckStillCoversExtraBaseTablesAndDoesNotCacheSchema() throws Exception {
        try (Fixture f = new Fixture()) {
            try (Statement q = f.raw.createStatement()) {
                q.execute("CREATE TABLE unrelated_extra(id INT)");
                q.execute(
                        "ALTER TABLE unrelated_extra ADD CONSTRAINT extra_fk FOREIGN KEY(id) REFERENCES users(id) ON DELETE CASCADE");
            }
            assertTrue(f.accepted(true));
            assertTrue(f.accepted(false)); // Existing FK scope remains the six owned tables.
            f.badEngines = 1;
            assertFalse(f.accepted(true));
            assertFalse(f.accepted(false)); // Engine query has no six-table restriction.
            f.badEngines = 0;
            assertTrue(f.accepted(false));
            try (Statement q = f.raw.createStatement()) {
                q.execute("ALTER TABLE ucost_auth_operations DROP PRIMARY KEY");
            }
            assertFalse(f.accepted(false));
        }
    }
}
