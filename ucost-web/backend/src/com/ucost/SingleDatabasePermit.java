package com.ucost;

import java.sql.*;
import java.util.Locale;
import java.util.UUID;

/** Local durability only; never asserts peer database confirmation. */
final class SingleDatabasePermit implements CommitPermit {
    private final String expected;
    private Connection bound;

    SingleDatabasePermit(String raw) {
        String normalized;
        try {
            normalized = UUID.fromString(raw).toString();
        } catch (Exception invalid) {
            throw new IllegalArgumentException("A canonical single database UUID is required");
        }
        if (!normalized.equals(raw.toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException("A canonical single database UUID is required");
        expected = normalized;
    }

    public void bind(Connection c) throws SQLException {
        verify(c);
        bound = c;
    }

    public void same() throws SQLException {
        if (bound == null) throw new SQLException("Single database connection is not bound");
        verify(bound);
    }

    public String confirm(Connection c, String operation) throws SQLException {
        if (bound != c) throw new SQLException("Single database session changed");
        verify(c);
        return "single";
    }

    private void verify(Connection c) throws SQLException {
        try (Statement s = c.createStatement();
                ResultSet r =
                        s.executeQuery(
                                "SELECT @@server_uuid,@@session.sql_log_bin,@@global.log_bin,@@global.read_only,@@global.super_read_only,@@global.innodb_flush_log_at_trx_commit,@@global.sync_binlog,@@global.gtid_mode,@@global.innodb_doublewrite,@@session.time_zone,TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(),CURRENT_TIMESTAMP())")) {
            if (!r.next()
                    || !expected.equalsIgnoreCase(r.getString(1))
                    || r.getInt(2) != 1
                    || r.getInt(3) != 1
                    || r.getInt(4) != 0
                    || r.getInt(5) != 0
                    || r.getInt(6) != 1
                    || r.getInt(7) != 1
                    || !"ON".equalsIgnoreCase(r.getString(8))
                    || !"ON".equalsIgnoreCase(r.getString(9))
                    || !("UTC".equalsIgnoreCase(r.getString(10))
                            || "+00:00".equals(r.getString(10)))
                    || r.getLong(11) != 0
                    || r.next())
                throw new SQLException(
                        "Single database identity, logging, durability or UTC is invalid");
        }
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
            if (!r.next() || r.getString(2) == null || r.getString(2).isBlank() || r.next())
                throw new SQLException("Single database TLS is unavailable");
        }
    }
}
