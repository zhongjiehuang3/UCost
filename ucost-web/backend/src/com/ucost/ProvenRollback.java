package com.ucost;

import java.sql.SQLException;

/** Only exact server whole-transaction rollback errors observed at physical DML/commit. */
final class ProvenRollback extends SQLException {
    final String stage;

    private ProvenRollback(SQLException cause, String stage) {
        super("Whole transaction rolled back", cause.getSQLState(), cause.getErrorCode(), cause);
        this.stage = stage;
    }

    static SQLException classify(SQLException failure, String stage) {
        if (failure.getSuppressed().length != 0 || failure.getNextException() != null)
            return failure;
        boolean exact =
                (failure.getErrorCode() == 1213 && "40001".equals(failure.getSQLState()))
                        || (failure.getErrorCode() == 3101
                                && "40000".equals(failure.getSQLState()));
        return (exact || Commit149Evidence.matches(failure, stage))
                ? new ProvenRollback(failure, stage)
                : failure;
    }

    static boolean retry(
            ProvenRollback failure, int attempt, long started, boolean responseCommitted) {
        return attempt == 0
                && !responseCommitted
                && failure.getSuppressed().length == 0
                && System.nanoTime() - started < 5_000_000_000L;
    }

    static void rollback(java.sql.Connection c, Exception failure) {
        try {
            c.rollback();
        } catch (SQLException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }
}
