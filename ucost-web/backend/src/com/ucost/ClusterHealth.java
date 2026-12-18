package com.ucost;

import java.net.HttpURLConnection;

/** A private readiness endpoint supplies only an all-ready decision, never routing fallback. */
final class ClusterHealth {
    static final String FAILURE_MESSAGE = "服务器故障，请等待恢复";

    private ClusterHealth() {}

    static boolean ready(ServerConfiguration configuration) {
        if (!configuration.coordinatorActive()) return false;
        if (configuration.singleDatabase()) {
            if (ReplicatedTransaction.hasSingleSession())
                return ReplicatedTransaction.singleSessionReady();
            try {
                configuration.verifyRecovery();
                return true;
            } catch (Exception unavailable) {
                return false;
            }
        }
        if (configuration.clusterHealthUrl() == null) return !configuration.clusterHealthRequired();
        HttpURLConnection connection = null;
        try {
            connection =
                    (HttpURLConnection)
                            configuration
                                    .clusterHealthUrl()
                                    .toURL()
                                    .openConnection(java.net.Proxy.NO_PROXY);
            connection.setConnectTimeout(1500);
            connection.setReadTimeout(1500);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Cache-Control", "no-store");
            if (!configuration.clusterHealthToken().isEmpty())
                connection.setRequestProperty(
                        "Authorization", "Bearer " + configuration.clusterHealthToken());
            return connection.getResponseCode() == 204;
        } catch (Exception unavailable) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
