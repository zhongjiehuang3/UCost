package com.ucost;

import java.sql.Connection;
import java.sql.SQLException;

/** A commit authority can represent either a verified replica grant or one pinned database. */
interface CommitPermit {
    void bind(Connection database) throws SQLException;

    void same() throws SQLException;

    String confirm(Connection database, String operation) throws SQLException;
}
