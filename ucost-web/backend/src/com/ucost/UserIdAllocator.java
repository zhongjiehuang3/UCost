package com.ucost;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.*;
import java.util.*;

/** Only for a reviewed single-writer database and a currently held atomic guard. */
final class UserIdAllocator {
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private UserIdAllocator() {}

    /** Administrator must also verify all cross-schema FK visibility before enabling reuse. */
    static void verifyVisibleReferences(Connection c) throws SQLException {
        String product = c.getMetaData().getDatabaseProductName();
        if ("H2".equals(product)) return; // isolated H2 tests only; production URL requires MySQL
        if (!"MySQL".equals(product)) throw new SQLException("Unsupported user allocator database");
        String catalog = c.getCatalog();
        if (catalog == null || !Set.of("ucost_app", "ucost_validation_atomic").contains(catalog))
            throw new SQLException("User allocator requires a reviewed schema");
        Map<String, String> seen = new HashMap<>();
        try (ResultSet r = c.getMetaData().getExportedKeys(catalog, null, "users")) {
            while (r.next()) {
                String child = r.getString("FKTABLE_CAT"),
                        table = r.getString("FKTABLE_NAME"),
                        column = r.getString("FKCOLUMN_NAME"),
                        referenced = r.getString("PKCOLUMN_NAME"),
                        constraint = r.getString("FK_NAME");
                short delete = r.getShort("DELETE_RULE"),
                        update = r.getShort("UPDATE_RULE"),
                        sequence = r.getShort("KEY_SEQ");
                if (!catalog.equals(child)
                        || !"user_id".equalsIgnoreCase(column)
                        || !"id".equalsIgnoreCase(referenced)
                        || sequence != 1
                        || !catalog.equals(r.getString("PKTABLE_CAT"))
                        || !"users".equalsIgnoreCase(r.getString("PKTABLE_NAME"))
                        || constraint == null
                        || constraint.isBlank()
                        || !(delete == DatabaseMetaData.importedKeyRestrict
                                || delete == DatabaseMetaData.importedKeyNoAction)
                        || !(update == DatabaseMetaData.importedKeyRestrict
                                || update == DatabaseMetaData.importedKeyNoAction)
                        || !Set.of("snapshots", "ucost_operations").contains(table))
                    throw new SQLException("Unreviewed user foreign-key metadata");
                // Connector/J 26.10 may repeat a single FK once per parent unique index.
                // Different FK constraint names for the same child still fail closed.
                String prior = seen.putIfAbsent(table, constraint);
                if (prior != null && !prior.equals(constraint))
                    throw new SQLException("Unreviewed user foreign-key metadata");
            }
        }
        if (!seen.keySet().equals(Set.of("snapshots", "ucost_operations")))
            throw new SQLException("Required user foreign-key metadata is unavailable");
        Map<String, SortedMap<Short, String>> unique = new HashMap<>();
        try (ResultSet r = c.getMetaData().getIndexInfo(catalog, null, "users", true, false)) {
            while (r.next()) {
                String name = r.getString("INDEX_NAME"), column = r.getString("COLUMN_NAME");
                if (name == null || r.getBoolean("NON_UNIQUE")) continue;
                short ordinal = r.getShort("ORDINAL_POSITION");
                if (column == null
                        || ordinal < 1
                        || unique.computeIfAbsent(name, key -> new TreeMap<>())
                                        .putIfAbsent(ordinal, column)
                                != null)
                    throw new SQLException("Unreviewed user unique-index metadata");
            }
        }
        boolean protectedGeneration =
                unique.values().stream()
                        .anyMatch(
                                columns ->
                                        columns.size() == 1
                                                && "generation"
                                                        .equalsIgnoreCase(columns.get((short) 1)));
        if (!protectedGeneration)
            throw new SQLException("A unique user generation index is required");
    }

    static long allocate(Connection c) throws SQLException {
        if ("MySQL".equals(c.getMetaData().getDatabaseProductName())
                && !ReplicatedTransaction.ownsSingleGuard(c))
            throw new SQLException(
                    "User ID allocation requires the active single-database atomic guard");
        verifyVisibleReferences(c);
        // Includes orphaned child references even when a previous administrator
        // disabled FK checks. Never recycle an ID referenced by either child table.
        String sql =
                "SELECT id AS occupied FROM users UNION SELECT user_id AS occupied FROM snapshots UNION SELECT user_id AS occupied FROM ucost_operations ORDER BY occupied";
        BigInteger candidate = BigInteger.ONE;
        try (Statement q = c.createStatement();
                ResultSet r = q.executeQuery(sql)) {
            while (r.next()) {
                BigDecimal value = r.getBigDecimal(1);
                if (value == null) throw new SQLException("Null user reference");
                BigInteger occupied;
                try {
                    occupied = value.toBigIntegerExact();
                } catch (ArithmeticException invalid) {
                    throw new SQLException("Invalid user ID", invalid);
                }
                int comparison = occupied.compareTo(candidate);
                if (comparison > 0) break;
                if (comparison == 0) candidate = candidate.add(BigInteger.ONE);
            }
        }
        if (candidate.compareTo(MAX) > 0) throw new SQLException("User identifier space exhausted");
        return candidate.longValueExact();
    }
}
