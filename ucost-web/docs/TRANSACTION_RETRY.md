# Bounded data transaction rollback recovery

[English](TRANSACTION_RETRY.md) · [简体中文](TRANSACTION_RETRY.zh-CN.md)

GET /api/data and POST /api/data may make at most two complete database attempts. A second attempt is allowed only after an exact MySQL whole-transaction rollback error observed at the physical SQL/commit boundary: vendor 1213 with SQLState 40001, or vendor 3101 with SQLState 40000. The retry starts only if the first attempt failed within five seconds and the response is uncommitted. Five seconds is a retry-initiation budget, not a whole-request/second-attempt timeout; existing JDBC/network deadlines still apply.

The failed connection is rolled back and closed before retry. Suppressed cleanup errors, chained SQL exceptions, an already committed response, or a second failure prevent another attempt. Each attempt opens a new physical connection and obtains/binds a fresh replication permit, executes the existing schema/global-guard checks, and revalidates the original session version/generation. Save operation ID, payload/hash and expected revision remain unchanged. Concurrent revision advancement returns the existing CAS conflict; it never adopts the newer revision or overwrites another writer.

Permission/authority/confirmation failures, SQLState 08007, network failures, postcommit errors and close ambiguity are never retried by this policy. A failed durable confirmation can follow a successful commit and must retain the original pending operation for reconciliation. Result/UNKNOWN queries remain guarded; UNKNOWN is not proof of no execution. Session, authentication and other endpoints are outside the retry wrapper. No external provider calls or session side effects are replayed.

An exhausted proven rollback returns HTTP 503 with code TRANSACTION_ROLLED_BACK, operationState ROLLED_BACK and the original operation ID. This does not claim NOT_STARTED. Ordinary unknown outcomes retain the existing generic failure; the browser preserves the original pending save on 503. Existing revision and changed-payload conflicts keep their 409 behavior.

Safe diagnostics log only exception class, normalized five-character SQLState, integer vendor code and fixed stage. An eligible retry emits `UCost transaction retry: sqlState=40000 vendorCode=3101 stage=PHYSICAL_COMMIT attempt=1` (or the exact other approved code/stage). Logs do not include SQL, exception messages, payload, account identifiers, keys or credentials. Per-attempt diagnostic stage is reset without changing operation identity or authority.

The original public failure was independently correlated by the root operator with 3101/40000 and a local GR certification rollback; the data was reconciled separately. This implementation's local tests do not by themselves establish a production fix. Final public concurrency/operation-content/peer checks and resource/fault acceptance belong to the deployment record.

## Current MySQL 26.10 physical commit deadlock

A direct physical COMMIT error 1180 / HY000 is retryable only when the entire server message exactly identifies engine error 149 (lock deadlock), with no chained or suppressed exception. Generic error 1180, network errors, authority failures, and post-commit confirmation failures remain indeterminate and are never automatically replayed. The original operation ID, payload, expected revision and authenticated identity stay fixed; at most one retry may start within the existing five-second initiation budget, using a new connection and fresh authority. This budget does not promise an absolute five-second HTTP response deadline.

On 2026-11-13, an isolated two-node test against the installed MySQL 26.10 and Connector/J 26.10 reproduced the exact error. One writer received Dual confirmation; the other returned the exact physical-commit error, rolled back and closed successfully. After both workers stopped and bidirectional GTID barriers completed, the winner had the expected complete payload and receipt on both nodes and the loser had no row on either node. Earlier unknown production-probe results were preserved and were not replayed or retrospectively relabelled.
