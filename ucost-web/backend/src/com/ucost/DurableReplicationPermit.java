package com.ucost;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/** An online, view-bound grant; success additionally requires durable GTID confirmation. */
final class DurableReplicationPermit implements CommitPermit {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> FIELDS =
            List.of(
                    "MySQL-UUID",
                    "View-ID",
                    "Epoch",
                    "Mode",
                    "Membership",
                    "Permit",
                    "Controller-Boot-ID");
    final URI authority;
    final String token;
    final Map<String, String> fields;

    private DurableReplicationPermit(URI uri, String token, Map<String, String> fields) {
        this.authority = uri;
        this.token = token;
        this.fields = Map.copyOf(fields);
    }

    static DurableReplicationPermit acquire(URI uri, String token) throws SQLException {
        HttpURLConnection http = null;
        try {
            uri = ReplicationAuthority.authority(uri.toString(), token);
            http = (HttpURLConnection) uri.toURL().openConnection(java.net.Proxy.NO_PROXY);
            configure(http, token);
            if (http.getResponseCode() != 204) throw unavailable();
            Map<String, String> fields = new LinkedHashMap<>();
            for (String name : FIELDS) fields.put(name, header(http, "X-Four-Project-" + name));
            if (!UUID.fromString(fields.get("MySQL-UUID"))
                            .toString()
                            .equals(fields.get("MySQL-UUID"))
                    || !UUID.fromString(fields.get("Controller-Boot-ID"))
                            .toString()
                            .equals(fields.get("Controller-Boot-ID"))) throw unavailable();
            if (!Set.of("dual", "single").contains(fields.get("Mode"))
                    || !fields.get("Membership").matches("[0-9a-f]{64}")
                    || !fields.get("Permit").matches("[0-9a-f]{64}")
                    || !fields.get("Epoch").matches("[1-9][0-9]{0,19}")) throw unavailable();
            return new DurableReplicationPermit(uri, token, fields);
        } catch (SQLException e) {
            throw e;
        } catch (Exception e) {
            throw unavailable();
        } finally {
            if (http != null) http.disconnect();
        }
    }

    public void same() throws SQLException {
        if (!fields.equals(acquire(authority, token).fields)) throw unavailable();
    }

    public void bind(Connection c) throws SQLException {
        try (Statement s = c.createStatement();
                ResultSet r =
                        s.executeQuery(
                                "SELECT @@server_uuid,@@session.sql_log_bin,@@session.group_replication_consistency,@@global.innodb_flush_log_at_trx_commit,@@global.sync_binlog,@@global.gtid_mode,@@global.innodb_doublewrite,@@global.group_replication_single_primary_mode,@@global.group_replication_enforce_update_everywhere_checks")) {
            if (!r.next()
                    || !fields.get("MySQL-UUID").equalsIgnoreCase(r.getString(1))
                    || r.getInt(2) != 1
                    || !"BEFORE_AND_AFTER".equals(r.getString(3))
                    || r.getInt(4) != 1
                    || r.getInt(5) != 1
                    || !"ON".equals(r.getString(6))
                    || !"ON".equals(r.getString(7))
                    || r.getInt(8) != 0
                    || r.getInt(9) != 1) throw unavailable();
        }
    }

    public String confirm(Connection c, String operation) throws SQLException {
        String gtid;
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT @@global.gtid_executed")) {
            if (!r.next() || (gtid = r.getString(1)) == null || gtid.isBlank()) throw unavailable();
        }
        HttpURLConnection http = null;
        try {
            http =
                    (HttpURLConnection)
                            authority
                                    .resolve("/confirm")
                                    .toURL()
                                    .openConnection(java.net.Proxy.NO_PROXY);
            configure(http, token);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type", "application/json");
            ObjectNode body =
                    JSON.createObjectNode()
                            .put("permit", fields.get("Permit"))
                            .put("gtidSet", gtid)
                            .put("operationId", operation);
            byte[] bytes = JSON.writeValueAsBytes(body);
            if (bytes.length > 65536) throw unavailable();
            http.setFixedLengthStreamingMode(bytes.length);
            try (var out = http.getOutputStream()) {
                out.write(bytes);
            }
            if (http.getResponseCode() != 204
                    || !fields.get("Mode").equals(header(http, "X-Four-Project-Durability")))
                throw unavailable();
            for (String name : FIELDS)
                if (!fields.get(name).equals(header(http, "X-Four-Project-" + name)))
                    throw unavailable();
            // The controller confirms both durable copies in the very same grant.
            return fields.get("Mode");
        } catch (SQLException e) {
            throw e;
        } catch (Exception e) {
            throw unavailable();
        } finally {
            if (http != null) http.disconnect();
        }
    }

    private static void configure(HttpURLConnection http, String token) {
        http.setConnectTimeout(2000);
        http.setReadTimeout(120000);
        http.setInstanceFollowRedirects(false);
        http.setUseCaches(false);
        http.setRequestProperty("Authorization", "Bearer " + token);
        http.setRequestProperty("Cache-Control", "no-store");
    }

    private static String header(HttpURLConnection http, String name) throws SQLException {
        String value = null;
        int count = 0;
        for (var field : http.getHeaderFields().entrySet())
            if (field.getKey() != null && name.equalsIgnoreCase(field.getKey()))
                for (String item : field.getValue()) {
                    count++;
                    value = item;
                }
        if (count != 1 || value == null || value.isBlank() || value.length() > 8192)
            throw unavailable();
        return value;
    }

    private static SQLException unavailable() {
        return new SQLTransientConnectionException(
                "Replicated outcome requires confirmation; retry/query with the original operation ID",
                "08007");
    }
}
