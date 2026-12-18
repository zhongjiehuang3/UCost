# Data transaction retries

[English](transaction-retry.md) · [简体中文](transaction-retry.zh-CN.md)

`GET /api/data` and `POST /api/data` can make at most two database attempts. The second attempt requires proof that MySQL rolled back the entire transaction. Session and authentication endpoints, external provider calls and session side effects are outside this policy.

## Eligible errors

[`ReplicatedTransaction`](../backend/src/com/ucost/ReplicatedTransaction.java) applies the database mode and records the stage. [`ProvenRollback`](../backend/src/com/ucost/ProvenRollback.java) checks the exact error pair and rejects chained or suppressed exceptions.

| MySQL error | SQLState | Mode | Required evidence |
| --- | --- | --- | --- |
| `1213` | `40001` | Single database or replication | Physical SQL execution or commit |
| `3101` | `40000` | Replication | Physical SQL execution or commit |
| `1180` | `HY000` | Replication | `PHYSICAL_COMMIT` and the exact engine error 149 deadlock message in [`Commit149Evidence`](../backend/src/com/ucost/Commit149Evidence.java) |

A generic `1180`, SQLState `08007`, network failure, ambiguous close, permission failure or failed post-commit confirmation cannot trigger a retry. A commit can succeed before confirmation fails. Keep the original pending operation and query its result under the existing safeguards. An `UNKNOWN` result leaves execution uncertain.

## Retry conditions

The first attempt must roll back and close its connection without a cleanup error. At the retry check, the HTTP response must still be uncommitted and less than five seconds must have elapsed. The five-second limit governs when a retry can start. JDBC and network deadlines still apply to both attempts.

Each attempt opens a connection, obtains a fresh permit, checks the schema and global guard, and revalidates the original session version and generation. The authenticated user, operation ID, payload, digest and expected revision stay fixed. A newer revision causes a conflict and preserves the other writer's changes.

## Responses and diagnostics

- If a proven rollback cannot be retried and the response is still open, [`ApiServlet`](../backend/src/com/ucost/ApiServlet.java) returns HTTP 503 with `code=TRANSACTION_ROLLED_BACK`, `operationState=ROLLED_BACK` and the original `operationId`. The operation ran and rolled back. The state `NOT_STARTED` would be inaccurate.
- An uncertain outcome keeps the generic failure response. The browser retains the pending save on HTTP 503. Revision and changed-payload conflicts return HTTP 409.
- Each attempt resets the diagnostic stage. Failure diagnostics use the exception class, normalised five-character SQLState, numeric vendor code and stage. Logs exclude SQL, exception messages, payloads, account identifiers, keys and credentials.

An eligible retry can produce this log entry.

```text
UCost transaction retry: sqlState=40000 vendorCode=3101 stage=PHYSICAL_COMMIT attempt=1
```

## Verification history

The operator independently correlated the original public failure with `3101/40000` and a local Group Replication certification rollback. Data reconciliation was separate. Local tests cover the implementation. Production concurrency, operation content, peer, resource and fault checks require deployment evidence.

On 2026-11-13, an isolated two-node test with MySQL 26.10 and Connector/J 26.10 reproduced the exact commit error. One writer received dual confirmation. The other received the error, rolled back and closed successfully. After both workers stopped and bidirectional GTID barriers completed, both nodes held the winner's full payload and receipt. Neither node held a row for the other writer. Earlier production probes with uncertain outcomes retained their original status without replay.
