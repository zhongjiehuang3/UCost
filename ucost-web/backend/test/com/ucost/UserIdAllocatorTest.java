package com.ucost;

import java.sql.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** H2 checks candidate arithmetic and reference handling, not MySQL metadata visibility. */
class UserIdAllocatorTest {
    String url;

    @BeforeEach
    void prepare() throws Exception {
        url = "jdbc:h2:mem:ids_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1";
        try (Connection c = open();
                Statement q = c.createStatement()) {
            q.execute("CREATE TABLE users(id BIGINT PRIMARY KEY)");
            q.execute("CREATE TABLE snapshots(user_id BIGINT PRIMARY KEY)");
            q.execute(
                    "CREATE TABLE ucost_operations(user_id BIGINT,operation_id VARCHAR(36),PRIMARY KEY(user_id,operation_id))");
        }
    }

    Connection open() throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    @Test
    void choosesSmallestPositiveIdNotPresentInUserOrEitherChild() throws Exception {
        try (Connection c = open();
                Statement q = c.createStatement()) {
            q.execute("INSERT INTO users VALUES(1),(3),(6)");
            q.execute("INSERT INTO snapshots VALUES(2)");
            q.execute("INSERT INTO ucost_operations VALUES(4,'retained')");
            assertEquals(5, UserIdAllocator.allocate(c));
            q.execute("INSERT INTO users VALUES(5)");
            assertEquals(7, UserIdAllocator.allocate(c));
        }
    }

    @Test
    void handlesEmptyZeroAndLargeIdentifiersWithoutTruncation() throws Exception {
        try (Connection c = open();
                Statement q = c.createStatement()) {
            assertEquals(1, UserIdAllocator.allocate(c));
            q.execute("INSERT INTO users VALUES(0),(1),(2147483648)");
            assertEquals(2, UserIdAllocator.allocate(c));
        }
    }

    @Test
    void unavailableChildTableFailsClosed() throws Exception {
        try (Connection c = open();
                Statement q = c.createStatement()) {
            q.execute("DROP TABLE snapshots");
            assertThrows(SQLException.class, () -> UserIdAllocator.allocate(c));
        }
    }
}
