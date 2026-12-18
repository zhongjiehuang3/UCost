package com.ucost;

import java.net.HttpURLConnection;
import java.net.URI;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.UUID;

/** Bind database access to the authenticated local replicated writer. */
final class ReplicationAuthority {
    private ReplicationAuthority() {}

    static URI authority(String value, String token) {
        URI uri = URI.create(value);
        if (!"http".equals(uri.getScheme())
                || !"127.0.0.1".equals(uri.getHost())
                || uri.getPort() < 1
                || !"/authority".equals(uri.getRawPath())
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || token.length() < 32)
            throw new IllegalArgumentException(
                    "Replicated authority must be authenticated loopback");
        return uri;
    }

    static void validateDatabase(String url) {
        if (!url.startsWith("jdbc:mysql://"))
            throw new IllegalArgumentException("Replicated database requires MySQL");
        URI uri = URI.create(url.substring(5));
        String path = uri.getRawPath();
        if (!"mysql".equals(uri.getScheme())
                || !("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()))
                || uri.getPort() < 1
                || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null
                || path == null
                || !path.matches("/[A-Za-z0-9_]+"))
            throw new IllegalArgumentException(
                    "Replicated database must use a private loopback endpoint");
    }

    static void verify(Connection database, URI authority, String token) throws SQLException {
        HttpURLConnection http = null;
        String expected;
        try {
            authority = authority(authority.toString(), token);
            http = (HttpURLConnection) authority.toURL().openConnection(java.net.Proxy.NO_PROXY);
            http.setConnectTimeout(1500);
            http.setReadTimeout(8000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestProperty("Authorization", "Bearer " + token);
            http.setRequestProperty("Cache-Control", "no-store");
            if (http.getResponseCode() != 204)
                throw new SQLException("Replicated writer authority is unavailable");
            String value = http.getHeaderField("X-Four-Project-MySQL-UUID");
            if (value == null) throw new SQLException("Replicated writer identity is unavailable");
            expected = UUID.fromString(value).toString();
            if (!expected.equals(value.toLowerCase(Locale.ROOT)))
                throw new SQLException("Invalid replicated writer identity");
        } catch (SQLException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new SQLException("Replicated writer authority is unavailable", failure);
        } finally {
            if (http != null) http.disconnect();
        }
        try (Statement statement = database.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT @@server_uuid,@@session.sql_log_bin,@@session.group_replication_consistency")) {
            if (!rows.next()) throw new SQLException("MySQL identity is unavailable");
            String actual = rows.getString(1);
            try {
                if (actual == null || !UUID.fromString(actual).toString().equals(expected))
                    throw new SQLException("Database is not the authorized replicated writer");
            } catch (IllegalArgumentException invalid) {
                throw new SQLException("Invalid MySQL instance identity", invalid);
            }
            String consistency = rows.getString(3);
            if (rows.getInt(2) != 1
                    || !("AFTER".equals(consistency) || "BEFORE_AND_AFTER".equals(consistency)))
                throw new SQLException("Database session does not guarantee replicated writes");
        }
    }
}
