package com.ucost;

import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises MySQL metadata contract using synthetic result sets, not a live MySQL server. */
class UserIdMetadataSafetyTest {
    private static Object proxy(Class<?> k, InvocationHandler f) {
        return Proxy.newProxyInstance(k.getClassLoader(), new Class<?>[] {k}, f);
    }

    private static Map<String, Object> fk(
            String schema, String table, String column, short delete, short seq) {
        return Map.ofEntries(
                Map.entry("FKTABLE_CAT", schema),
                Map.entry("FKTABLE_NAME", table),
                Map.entry("FKCOLUMN_NAME", column),
                Map.entry("PKTABLE_CAT", "ucost_app"),
                Map.entry("PKTABLE_NAME", "users"),
                Map.entry("PKCOLUMN_NAME", "id"),
                Map.entry("FK_NAME", "fk_" + table),
                Map.entry("DELETE_RULE", delete),
                Map.entry("UPDATE_RULE", (short) DatabaseMetaData.importedKeyRestrict),
                Map.entry("KEY_SEQ", seq));
    }

    private static Connection connection(List<Map<String, Object>> keys) {
        return connection(keys, List.of("generation"));
    }

    private static Connection connection(
            List<Map<String, Object>> keys, List<String> indexColumns) {
        return (Connection)
                proxy(
                        Connection.class,
                        (p, m, a) -> {
                            if (m.getName().equals("getCatalog")) return "ucost_app";
                            if (m.getName().equals("getMetaData"))
                                return proxy(
                                        DatabaseMetaData.class,
                                        (d, fn, v) -> {
                                            if (fn.getName().equals("getDatabaseProductName"))
                                                return "MySQL";
                                            if (fn.getName().equals("getIndexInfo")) {
                                                int[] i = {-1};
                                                return proxy(
                                                        ResultSet.class,
                                                        (r, op, x) -> {
                                                            if (op.getName().equals("next"))
                                                                return ++i[0] < indexColumns.size();
                                                            if (op.getName().equals("getString"))
                                                                return ((String) x[0])
                                                                                .equals(
                                                                                        "INDEX_NAME")
                                                                        ? "uq_generation"
                                                                        : indexColumns.get(i[0]);
                                                            if (op.getName().equals("getBoolean"))
                                                                return false;
                                                            if (op.getName().equals("getShort"))
                                                                return (short) (i[0] + 1);
                                                            if (op.getName().equals("close"))
                                                                return null;
                                                            throw new UnsupportedOperationException(
                                                                    op.getName());
                                                        });
                                            }
                                            if (fn.getName().equals("getExportedKeys")) {
                                                if (!Arrays.equals(
                                                        v,
                                                        new Object[] {"ucost_app", null, "users"}))
                                                    throw new SQLException("wrong metadata scope");
                                                int[] i = {-1};
                                                return proxy(
                                                        ResultSet.class,
                                                        (r, op, x) -> {
                                                            if (op.getName().equals("next"))
                                                                return ++i[0] < keys.size();
                                                            if (op.getName().equals("getString"))
                                                                return keys.get(i[0])
                                                                        .get((String) x[0]);
                                                            if (op.getName().equals("getShort"))
                                                                return ((Number)
                                                                                keys.get(i[0])
                                                                                        .get(
                                                                                                (String)
                                                                                                        x[
                                                                                                                0]))
                                                                        .shortValue();
                                                            if (op.getName().equals("close"))
                                                                return null;
                                                            throw new UnsupportedOperationException(
                                                                    op.getName());
                                                        });
                                            }
                                            throw new UnsupportedOperationException(fn.getName());
                                        });
                            if (m.getName().equals("createStatement"))
                                return proxy(
                                        Statement.class,
                                        (st, op, v) -> {
                                            if (op.getName().equals("executeQuery"))
                                                return proxy(
                                                        ResultSet.class,
                                                        (r, fn, x) -> {
                                                            if (fn.getName().equals("next"))
                                                                return false;
                                                            if (fn.getName().equals("close"))
                                                                return null;
                                                            throw new UnsupportedOperationException(
                                                                    fn.getName());
                                                        });
                                            if (op.getName().equals("close")) return null;
                                            throw new UnsupportedOperationException(op.getName());
                                        });
                            throw new UnsupportedOperationException(m.getName());
                        });
    }

    @Test
    void metadataRequiresExactlyTheTwoReviewedRestrictiveChildren() throws Exception {
        var a =
                fk(
                        "ucost_app",
                        "snapshots",
                        "user_id",
                        (short) DatabaseMetaData.importedKeyRestrict,
                        (short) 1);
        var b =
                fk(
                        "ucost_app",
                        "ucost_operations",
                        "user_id",
                        (short) DatabaseMetaData.importedKeyRestrict,
                        (short) 1);
        assertDoesNotThrow(
                () -> UserIdAllocator.verifyVisibleReferences(connection(List.of(a, b))));
        assertDoesNotThrow(
                () ->
                        UserIdAllocator.verifyVisibleReferences(
                                connection(List.of(a, a, a, b, b, b))));
        var differentConstraint = new HashMap<>(a);
        differentConstraint.put("FK_NAME", "additional_constraint");
        assertThrows(
                SQLException.class,
                () ->
                        UserIdAllocator.verifyVisibleReferences(
                                connection(List.of(a, b, differentConstraint))));
        assertThrows(SQLException.class, () -> UserIdAllocator.allocate(connection(List.of(a, b))));
        assertThrows(
                SQLException.class,
                () ->
                        UserIdAllocator.verifyVisibleReferences(
                                connection(List.of(a, b), List.of())));
        assertThrows(
                SQLException.class,
                () ->
                        UserIdAllocator.verifyVisibleReferences(
                                connection(List.of(a, b), List.of("generation", "username"))));
        for (var bad :
                List.of(
                        List.of(a),
                        List.of(
                                a,
                                b,
                                fk(
                                        "other",
                                        "hidden",
                                        "user_id",
                                        (short) DatabaseMetaData.importedKeyRestrict,
                                        (short) 1)),
                        List.of(
                                a,
                                fk(
                                        "ucost_app",
                                        "ucost_operations",
                                        "user_id",
                                        (short) DatabaseMetaData.importedKeyCascade,
                                        (short) 1)),
                        List.of(
                                a,
                                fk(
                                        "ucost_app",
                                        "ucost_operations",
                                        "wrong",
                                        (short) DatabaseMetaData.importedKeyRestrict,
                                        (short) 1)),
                        List.of(
                                a,
                                fk(
                                        "ucost_app",
                                        "ucost_operations",
                                        "user_id",
                                        (short) DatabaseMetaData.importedKeyRestrict,
                                        (short) 2))))
            assertThrows(
                    SQLException.class,
                    () -> UserIdAllocator.verifyVisibleReferences(connection(bad)));
    }
}
