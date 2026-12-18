package com.ucost;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StatementCacheConfigTest {
    @Test
    void configuredValuesCannotOverrideBoundsOrSecurity() {
        String url =
                ServerConfiguration.atomicUrl(
                        "jdbc:mysql://127.0.0.1:332/ucost_app?sslMode=VERIFY_IDENTITY&cachePrepStmts=false&PREPSTMTCACHESIZE=9999&prepStmtCacheSqlLimit=999999&autoReconnect=true");
        assertTrue(
                url.contains(
                        "cachePrepStmts=true&prepStmtCacheSize=64&prepStmtCacheSqlLimit=4096"));
        assertFalse(url.contains("cachePrepStmts=false"));
        assertFalse(url.contains("PREPSTMTCACHESIZE=9999"));
        assertFalse(url.contains("prepStmtCacheSqlLimit=999999"));
        assertTrue(url.contains("autoReconnect=false"));
        assertTrue(url.contains("sslMode=VERIFY_IDENTITY"));
    }
}
