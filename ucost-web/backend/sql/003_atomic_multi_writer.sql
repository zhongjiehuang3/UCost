-- Run only while all writers are stopped, after verified backup and FK preflight.
CREATE TABLE IF NOT EXISTS ucost_atomic_guard (
 id TINYINT NOT NULL PRIMARY KEY,
 version BIGINT UNSIGNED NOT NULL
) ENGINE=InnoDB;
INSERT IGNORE INTO ucost_atomic_guard(id,version) VALUES(1,0);
CREATE TABLE IF NOT EXISTS ucost_atomic_config (
 id TINYINT NOT NULL PRIMARY KEY,
 protocol_version INT NOT NULL,
 migration_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
) ENGINE=InnoDB;
-- The maintainer inserts the verified migration marker explicitly.
CREATE TABLE IF NOT EXISTS ucost_auth_operations (
 operation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 actor_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 status_code SMALLINT NOT NULL,
 result_json JSON NOT NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;
