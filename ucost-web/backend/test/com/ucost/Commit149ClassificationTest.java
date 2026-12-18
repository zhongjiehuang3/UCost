package com.ucost;

import java.sql.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Commit149ClassificationTest {
    SQLException error(String text, String state, int code) {
        return new SQLException(text, state, code);
    }

    @Test
    void exactInner149OnlyAtPhysicalCommit() {
        SQLException e = error(Commit149Evidence.SERVER_MESSAGE, "HY000", 1180);
        assertInstanceOf(ProvenRollback.class, ProvenRollback.classify(e, "PHYSICAL_COMMIT"));
        for (String stage :
                new String[] {
                    "GUARD_SQL",
                    "STATEMENT_SQL",
                    "POSTCOMMIT_CONFIRM",
                    "PRECOMMIT_AUTHORITY",
                    "CLOSE",
                    "UNCLASSIFIED"
                }) assertSame(e, ProvenRollback.classify(e, stage));
    }

    @Test
    void generic1180AndOtherInnerErrorsRemainUnknown() {
        for (String msg :
                new String[] {
                    "Got error 146 - 'Lock wait timeout exceeded' during COMMIT",
                    "Got error 149 - 'wrong text' during COMMIT",
                    Commit149Evidence.SERVER_MESSAGE + " trailing",
                    null
                }) {
            SQLException e = error(msg, "HY000", 1180);
            assertSame(e, ProvenRollback.classify(e, "PHYSICAL_COMMIT"));
        }
        for (String state : new String[] {"08007", "08S01", "40000", "40001"}) {
            SQLException e = error(Commit149Evidence.SERVER_MESSAGE, state, 1180);
            assertSame(e, ProvenRollback.classify(e, "PHYSICAL_COMMIT"));
        }
    }

    @Test
    void ambiguityStillPreventsClassificationOrRetry() {
        SQLException chain = error(Commit149Evidence.SERVER_MESSAGE, "HY000", 1180);
        chain.setNextException(error("network", "08007", 0));
        assertSame(chain, ProvenRollback.classify(chain, "PHYSICAL_COMMIT"));
        SQLException suppressed = error(Commit149Evidence.SERVER_MESSAGE, "HY000", 1180);
        suppressed.addSuppressed(error("close", "08006", 0));
        assertSame(suppressed, ProvenRollback.classify(suppressed, "PHYSICAL_COMMIT"));
        ProvenRollback known =
                (ProvenRollback)
                        ProvenRollback.classify(
                                error(Commit149Evidence.SERVER_MESSAGE, "HY000", 1180),
                                "PHYSICAL_COMMIT");
        assertTrue(ProvenRollback.retry(known, 0, System.nanoTime(), false));
        assertFalse(ProvenRollback.retry(known, 1, System.nanoTime(), false));
        assertFalse(ProvenRollback.retry(known, 0, System.nanoTime() - 6_000_000_000L, false));
        assertFalse(ProvenRollback.retry(known, 0, System.nanoTime(), true));
    }
}
