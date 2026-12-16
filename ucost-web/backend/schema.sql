CREATE DATABASE `ucost_app` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `ucost_app`;
CREATE TABLE users (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  identity_shard SMALLINT NOT NULL DEFAULT 1,
  generation CHAR(36) NOT NULL UNIQUE,
  username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
  password_salt VARBINARY(16) NOT NULL,
  password_hash VARBINARY(32) NOT NULL,
  password_iterations INT UNSIGNED NOT NULL,
  failed_attempts INT UNSIGNED NOT NULL DEFAULT 0,
  locked_until DATETIME(6) NULL,
  session_version BIGINT UNSIGNED NOT NULL DEFAULT 1,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;
CREATE TABLE snapshots (
  user_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  user_shard SMALLINT NOT NULL,
  user_generation CHAR(36) NOT NULL,
  revision BIGINT UNSIGNED NOT NULL,
  payload JSON NOT NULL,
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT ucost_snapshot_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE ucost_operations (
  user_id BIGINT UNSIGNED NOT NULL,
  user_shard SMALLINT NOT NULL,
  user_generation CHAR(36) NOT NULL,
  operation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  result_json JSON NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY(user_id,user_generation,operation_id),
  CONSTRAINT ucost_operation_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
