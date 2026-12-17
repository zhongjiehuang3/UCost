# UCost identifier reuse: current scope and audit

[English](identifier-reuse.md) · [简体中文](identifier-reuse.zh-CN.md)

## Decision

`users.id` is the sole independent database business integer with an existing guarded reuse implementation. The source audit found **no additional independent numeric business-table ID suitable for a new allocator**. Do not introduce a new schema migration, account-deletion endpoint, extra service, or an integer replacement for UUIDs just to expand the count of recycled identifiers.

## Existing user allocation and its boundaries

The observed deployment setting enables the reviewed user-ID reuse path. Registration in that path requires the existing single-database atomic guard, obtains a fresh UUID generation, verifies the reviewed schema's visible exported foreign keys and generation uniqueness, and scans occupied user IDs together with `snapshots.user_id` and `ucost_operations.user_id` before selecting the lowest available positive value. The application must hold the transaction guard through insert and commit; errors roll the transaction back. A new account using an old integer has a new `generation`; login/session validation and save-operation lookup bind the user and generation. Account and save operation UUIDs and stored results remain available for idempotency and unknown-result queries. A timeout is not proof of rollback; resolve the original operation ID before considering a retry.

The application verifies only metadata visible to its account and the explicitly reviewed child tables. An administrator must verify the full cross-schema FK inventory and any non-FK, JSON, export, backup or external-client references before changing schema or enabling reuse in another installation. The allocator refuses unreviewed metadata; do not disable checks, renumber users, reset AUTO_INCREMENT or delete audit/operation results to free a value. There is no public account-deletion API; no claim is made that a user ID can be freed on demand.

## Other identifiers

- `snapshots.user_id` is the owning user's primary key and foreign key, not a separately allocated snapshot ID. Its `user_shard` and `user_generation` identify the owner; `revision` is a compare-and-set version and must not be recycled as an entity ID.
- `ucost_operations` uses user, generation and operation UUID for durable idempotency and result retrieval. `ucost_auth_operations.operation_id` is an authentication operation UUID. Neither is an available pool of business integers.
- `ucost_atomic_guard.id` and `ucost_atomic_config.id` are singleton protocol keys. Guard version and migration UUID are transaction/configuration state, not business IDs to reuse.
- A product/batch `id` is a user-entered business code inside the JSON workspace, not a server-side numeric row allocator. The current workspace protocol uses an immutable `productRef` to link material, labour and direct-expense rows. Deleting a product preserves those rows and their former reference; reusing its visible code for a new product does not relink them. Renaming keeps the original reference and valid associations. Existing full legacy workspaces are upgraded in memory on load; orphan or ambiguous rows require an explicit user choice. New cloud writes require the supported link protocol, while earlier operation receipts remain queryable. See [product-link migration and rollback](../ucost-web/docs/product-links.md), including the limits for already ambiguous history and legacy CSV imports.

## Evidence and boundaries

The operator reports six application schemas, 97 base tables, and that the UCost reuse setting is enabled. Trigger status was not independently established by this source audit or by the isolated restore. The application's initial `backend/schema.sql` contains cascade declarations; the reviewed reuse implementation requires restrictive foreign-key metadata, so assess the actual post-migration schema rather than assuming the initial file describes the live database. No server was accessed and no data, deployment or failure test was changed by this audit.

Source index, relative to `UCost/ucost-web`: `backend/src/com/ucost/UserIdAllocator.java`, `AtomicAccountService.java`, `ApiServlet.java`, `ReplicatedTransaction.java`, `ServerConfiguration.java`; `backend/schema.sql`, `backend/sql/003_atomic_multi_writer.sql`; `app.js`, `engine.js`, `cloud-operations.js` and `auth-operations.js`. See the deployed application and current operations evidence for actual runtime status.
