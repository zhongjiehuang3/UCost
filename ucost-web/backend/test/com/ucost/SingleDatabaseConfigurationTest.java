package com.ucost;

import org.junit.jupiter.api.Test;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

class SingleDatabaseConfigurationTest {
    private Properties settings() {
        Properties p = new Properties();
        p.setProperty("db.deployment", "single-database");
        p.setProperty("db.mysqlUuid", "11111111-1111-4111-8111-111111111111");
        p.setProperty("db.single.transport", "local-or-verified-ssh-tunnel");
        p.setProperty("db.single.mysqlPort", "332");
        p.setProperty("url", "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY");
        p.setProperty("transaction.backend", "atomic");
        p.setProperty("replication.enabled", "true");
        p.setProperty("atomic.migrationId", "22222222-2222-4222-8222-222222222222");
        p.setProperty("idempotency.secret", "synthetic-idempotency-secret-with-adequate-length");
        p.setProperty("cluster.health.token", "synthetic-recovery-token-with-adequate-length");
        p.setProperty("cluster.health.required", "true");
        p.setProperty("cluster.health.url", "http://127.0.0.1:1/old-controller");
        return p;
    }

    @Test
    void explicitModeRetainsAtomicOperationsAndRejectsUnhealthyDatabase() {
        ServerConfiguration c = new ServerConfiguration(settings());
        assertTrue(c.singleDatabase());
        assertTrue(c.replicated());
        assertFalse(ClusterHealth.ready(c));
    }

    @Test
    void missingUuidBadPortOrTlsDowngradeAreRejected() {
        for (String url :
                new String[] {
                    "jdbc:mysql://127.0.0.1:332/ucost_app",
                    "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=DISABLED",
                    "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY&sslMode=DISABLED",
                    "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY&useSSL=false",
                    "jdbc:mysql://8.8.8.8:332/ucost_app?sslMode=VERIFY_IDENTITY",
                    "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY&%73slMode=DISABLED"
                }) {
            Properties p = settings();
            p.setProperty("url", url);
            assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(p));
        }
        Properties bad = settings();
        bad.setProperty("db.mysqlUuid", "not-a-uuid");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(bad));
        Properties wrong = settings();
        wrong.setProperty("db.single.mysqlPort", "3306");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(wrong));
        Properties disabled = settings();
        disabled.setProperty("replication.enabled", "false");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(disabled));
    }

    @Test
    void reuseIsExplicitAndNeverPermittedInLegacyTopology() {
        Properties p = settings();
        assertFalse(new ServerConfiguration(p).reuseUserIds());
        p.setProperty("db.userIdReuse.enabled", "true");
        assertTrue(new ServerConfiguration(p).reuseUserIds());
        p.setProperty("db.deployment", "replicated");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(p));
        p.setProperty("db.deployment", "single-database");
        p.setProperty("db.userIdReuse.enabled", "sometimes");
        assertThrows(IllegalArgumentException.class, () -> new ServerConfiguration(p));
    }
}
