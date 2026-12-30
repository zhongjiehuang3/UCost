package com.ucost;

import java.sql.SQLException;

/** Evidence predicate ONLY. It neither marks a transaction rolled back nor initiates retries. */
final class Commit149Evidence {
    static final String SERVER_MESSAGE =
            "Got error 149 - 'Lock deadlock; Retry transaction' during COMMIT";

    static boolean matches(SQLException failure, String stage) {
        return failure != null
                && "PHYSICAL_COMMIT".equals(stage)
                && failure.getErrorCode() == 1180
                && "HY000".equals(failure.getSQLState())
                && failure.getNextException() == null
                && failure.getSuppressed().length == 0
                && SERVER_MESSAGE.equals(failure.getMessage());
    }

    static String category(SQLException failure, String stage) {
        if (matches(failure, stage)) {
            return "HA_ERR_LOCK_DEADLOCK_149";
        }
        return "UNCLASSIFIED";
    }
}
