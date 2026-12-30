# UCost Web Application

[English](README.md) · [简体中文](README.zh-CN.md)

This is the maintained UCost web application. It calculates manufacturing costs in the browser. Tomcat and MySQL provide accounts and cloud saves.

- `index.html`, `app.js`, `engine.js` and `style.css` provide the interface and costing engine.
- `backend/` contains the server code and database schema. Full backups and restores use the reviewed single-database tools.
- `backend/test/` contains the Java tests that Maven runs.
- `test_engine.js` and `test_*.cjs` cover the costing engine and frontend. The `tests/` directory holds standalone browser, API and session checks.
- `scripts/build.sh` produces the deployment package at `target/ucost.war`.
- Current deployment, backup and recovery instructions are in the local OneDrive folder under `Linux_Server_*/README.md`.

The interface, new-workspace defaults and bundled demo use English. Existing names, units and other entered data appear as saved. The frontend also translates messages from the costing engine and server for display.

The [original CostPilot Manufacturing archive](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) includes the v0.2 offline prototype. Open `index.html` in a browser to use the maintained interface locally. Sign-in, cloud saves and cookie management require a running backend.

Rebuild and redeploy the WAR to make source changes live. Verify the local source and deployed application separately.

## Build and verification

From `ucost-web/`, run the build with JDK 21 or later, Maven 3.9 and Node.js.

```sh
sh scripts/build.sh
```

To check each stage separately with the default executables, run the same commands as [`scripts/build.sh`](scripts/build.sh).

```sh
node test_engine.js
node --test test_*.cjs
mvn --batch-mode verify
```

The build targets Java 21, pins dependency and plugin versions and produces the fixed path `target/ucost.war`. Set `UCOST_NODE` and `UCOST_MAVEN` to select executables and `JAVA_HOME` to select the JDK.

The default tests use isolated in-process databases and simulated browser environments. Use a dedicated isolated deployment for cloud tests.

## Deployment configuration

Use [`backend/database.properties.example`](backend/database.properties.example) as the configuration template. The current private server configuration is stored in `/var/lib/codex-validation/app-config/ucost.properties`. Set `url` to the application's data source, `public.origins` to a comma-separated list of exact HTTPS origins and `server.id` to the deployed server's assigned number. The interface shows that the server is unavailable when it cannot confirm its number. The sessionless public `GET /api/server` endpoint returns only the server number and disables caching.

## Architecture, compatibility and operation identity

The build uses Java 21, Jakarta Servlet 6.1 on Tomcat 11 and MySQL Connector/J 26.10.0. The build script prints frontend test results to the terminal. Java test reports are in `target/surefire-reports/`.

Both application servers use the same production MySQL database on server 2. Server 1 connects through a restricted SSH tunnel, and JDBC verifies the TLS identity. Each entry point forwards to its own local application. Tomcat replication covers sessions only. During a database outage, database reads and writes are unavailable through either server and local browser calculations remain available.

The combination of `identity_shard`, `id` and `generation` identifies a user. Password changes revoke older sessions through `session_version`. Snapshot `revision` protects against concurrent overwrites. The allocator can reuse a vacant numeric user ID after checking references and assigning a new generation. Existing data keeps its identifiers. A save carries a UUID `operationId`. The snapshot, request digest and result commit in the same InnoDB transaction under a shared guard. A retry must use the original ID and content. The server rejects conflicting content. If a response is uncertain, query the result using the original ID. Writes are durable in a single database.

Each application JVM has a connection pool capped at four connections and a prepared statement cache capped at 64 entries. A busy application can reject requests quickly, and response times vary with load. The browser stores operation metadata to reconcile a password change. Passwords are sent as part of the request. If a response is lost, check the original operation record before signing in again. Current operating procedures are in the local OneDrive folder under `Linux_Server_*/README.md`. The single-database backup and isolated restore tools are in the Sumbrim project's `ops/single-database` directory.

## Upgrade an existing database

Back up the database and pause UCost writes. Run `sh scripts/build.sh` from `ucost-web/` to generate the unpacked application in `target/ucost/`. The migration command requires a private configuration with DDL privileges.

```sh
java -cp 'target/ucost/WEB-INF/classes:target/ucost/WEB-INF/lib/*' com.ucost.SchemaMigration /path/to/private-migration.properties
```

The migration fills in user generations and snapshot owners and creates `ucost_operations`. It can be rerun against the same database and preserves existing generations. Deploy the new WAR after the migration and sign in again.

The application validates the schema on startup. Database endpoints return HTTP 503 while MySQL is unavailable or required identity or operation tables are missing. An authenticated private recovery probe retries read-only validation serially and reopens the endpoints after it succeeds. Invalid configuration or a broken driver prevents initialisation. Back up and restore the operation receipts with the business database so that retries can be reconciled.

## Concurrent transaction rollback recovery

Data reads and saves retain the original request identity and may [retry once](docs/transaction-retry.md) after a proven full transaction rollback. Unknown or postcommit outcomes are never automatically retried. Reconcile an uncertain commit using the original operation ID.

## Product code reuse and retained details

See [safe product associations](docs/product-links.md) before importing old workspaces or rolling back this release. Product codes remain editable. Stable references prevent deleted products' detail rows from attaching to a different product with the same code. Export unsaved data before refreshing an older tab.
