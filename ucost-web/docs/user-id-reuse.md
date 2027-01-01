# UCost user ID reuse

[English](user-id-reuse.md) · [简体中文](user-id-reuse.zh-CN.md)

User ID reuse is off by default. [`ServerConfiguration`](../backend/src/com/ucost/ServerConfiguration.java) accepts `db.userIdReuse.enabled=true` only in the protected configuration for a reviewed single-database deployment.

Reuse applies only to vacant numeric user IDs. Existing rows keep their IDs. The allocator leaves MySQL `AUTO_INCREMENT`, product and batch codes, and operation UUIDs unchanged. UCost provides no account deletion API.

## How registration assigns an ID

1. [`ReplicatedTransaction`](../backend/src/com/ucost/ReplicatedTransaction.java) updates the shared guard in the registration transaction. The current thread must hold that single-database guard on the same connection.
2. [`UserIdAllocator`](../backend/src/com/ucost/UserIdAllocator.java) checks the visible foreign keys referencing `users` and the single-column unique index on `generation`.
3. The allocator finds the smallest positive Java `long` absent from `users.id`, `snapshots.user_id` and `ucost_operations.user_id`. An orphaned reference still reserves the ID, even if foreign-key checks were disabled when the row was written.
4. [`AtomicAccountService`](../backend/src/com/ucost/AtomicAccountService.java) inserts the ID explicitly with a fresh UUID in `generation`. Existing identity and revision checks, operation UUIDs and authentication receipts remain in effect.

## Checks before enabling reuse

The application can see only the metadata its database account is allowed to read. Before enabling or deploying reuse, an administrator must audit **all schemas** independently. Repeat the audit after any relevant DDL change.

- Confirm that the only foreign keys referencing `ucost_app.users(id)` are the restrictive references from `ucost_app.snapshots(user_id)` and `ucost_app.ucost_operations(user_id)`.
- Verify the unique index on `generation`, account privileges and controls over schema migrations.
- Confirm that no external writer bypasses the transaction guard. Verify that backups and restores are protected.

Keep reuse disabled if any check is incomplete or the metadata differs.

## Verification scope

The [integration tests](../backend/test/com/ucost/UserIdReuseIntegrationTest.java), [allocator tests](../backend/test/com/ucost/UserIdAllocatorTest.java) and [metadata tests](../backend/test/com/ucost/UserIdMetadataSafetyTest.java) use H2, synthetic SQL and simulated JDBC metadata. They cover guard ownership, gaps in IDs, child references, concurrent connections, rollback, replay after uncertain commits, stale sessions and login attempts, retained receipts and rejection of unexpected metadata.

These tests cannot establish production MySQL behaviour or coordination across JVMs. Before production enablement, run separately authorised, isolated MySQL integration tests with Connector/J 26.10 and independent-JVM concurrency tests. Include the case where a numeric ID is reused while an older session still refers to its previous generation (ABA). Preserve the original operation ID when the outcome is unknown and use it to check the result.
