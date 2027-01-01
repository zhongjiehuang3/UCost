# UCost Web Application

[English](README.md) · [简体中文](README.zh-CN.md)

UCost calculates manufacturing costs in the browser. Tomcat and MySQL provide accounts and cloud saves.

## Local use and project files

Open [`index.html`](index.html) to work locally without signing in. **Load demo data** replaces the current workspace with an example. Export any unsaved data first. Sign-in, cloud saves and cookie management require a running backend.

The interface, new-workspace defaults and bundled demo use English. Existing names, units and other entered data appear as saved. The frontend also translates messages from the costing engine and server for display.

- [`app.js`](app.js) handles input, navigation, reports and file exchange. [`style.css`](style.css) defines the layout.
- [`engine.js`](engine.js) validates the workspace and calculates costs. [`i18n.js`](i18n.js) translates display text. [`product-links.js`](product-links.js) keeps detail rows linked to products as codes change.
- [`backend/src/`](backend/src/) contains the server code. [`backend/schema.sql`](backend/schema.sql) defines the database schema.
- [`test_engine.js`](test_engine.js) and `test_*.cjs` cover the engine and frontend. Maven runs [`backend/test/`](backend/test/). [`tests/`](tests/) holds standalone browser, API and session checks.
- The [original CostPilot Manufacturing archive](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) includes the v0.2 offline prototype.

## How the report balances

Enter amounts in CNY and quantities in the units shown for each product or material. Enter zero explicitly when it is known. Resolve missing inputs, unconfirmed ledgers and validation errors before exporting results.

| Cost | Calculation |
| --- | --- |
| Direct materials | For each row, multiply `issued − returned − abnormal` by the cost per material unit. Report abnormal usage separately at the same unit cost. |
| Direct labour and other direct costs | Multiply hours by the hourly rate in CNY. Add directly attributable power and other expenses at their entered amounts. |
| Overhead | Divide each nonzero pool amount by its allocation basis. For a variable pool, use total actual activity across eligible products. For a fixed pool, use the greater of total actual activity and normal capacity in the same units. Multiply the rate by each product’s driver. A missing recipient or a zero driver total blocks allocation. |
| Work in progress (WIP) | Manual mode uses the entered opening and closing amounts. Weighted-average mode calculates materials and conversion separately. For each, divide opening cost plus current cost by completed units plus closing equivalent units. Conversion includes labour, other direct costs and allocated overhead. |

Closing equivalent units equal the quantity still in progress times the completion percentage for that cost category. Multiply each category’s closing equivalent units by its own unit cost and add the two amounts to get closing WIP.

For example, a fixed pool of CNY 900 with 100 normal hours and 60 actual hours costs CNY 9 per hour. Products absorb CNY 540. The remaining CNY 360 stays outside product cost. For 20 units in closing WIP at 100% materials and 40% conversion, add 20 material units and 8 conversion units to the respective denominators.

The engine checks both balances before display rounding. Each absolute difference must be at most `1e-6 × max(1, left-hand total)`.

- Opening WIP + direct materials + direct labour + other direct costs + allocated overhead = closing WIP + finished cost.
- Total overhead pools = allocated overhead + unallocated overhead.

## Build and verification

Run the build from `ucost-web/` with JDK 21 or later, Maven 3.9 and Node.js.

```sh
sh scripts/build.sh
```

To check each stage separately with the default executables, run the same commands as [`scripts/build.sh`](scripts/build.sh).

```sh
node test_engine.js
node --test test_*.cjs
mvn --batch-mode verify
```

The build targets Java 21, pins dependency and plugin versions in [`pom.xml`](pom.xml) and produces the fixed path `target/ucost.war`. Set `UCOST_NODE` and `UCOST_MAVEN` to select executables and `JAVA_HOME` to select the JDK.

The default tests use isolated in-process databases and simulated browser environments. Use a dedicated isolated deployment for live cloud tests. Verify local source and deployed behaviour separately.

## Deployment configuration

Rebuild and redeploy the WAR to make source changes live. Current deployment, backup and recovery instructions are in the local OneDrive folder under `Linux_Server_*/README.md`. Full backups and restores use the reviewed single-database tools.

Use [`backend/database.properties.example`](backend/database.properties.example) as the configuration template. The current private server configuration is stored in `/var/lib/codex-validation/app-config/ucost.properties`. Set `url` to the application's data source, `public.origins` to a comma-separated list of exact HTTPS origins and `server.id` to the deployed server's assigned number. The interface shows that the server is unavailable when it cannot confirm its number. The sessionless public `GET /api/server` endpoint returns only the server number and disables caching.

## Architecture, compatibility and operation identity

The build uses Java 21, Jakarta Servlet 6.1 on Tomcat 11 and MySQL Connector/J 26.10.0. The build script prints frontend test results to the terminal. Java test reports are in `target/surefire-reports/`.

Both application servers use the same production MySQL database on server 2. Server 1 connects through a restricted SSH tunnel, and JDBC verifies the TLS identity. Each entry point forwards to its own local application. Tomcat replication covers sessions only. During a database outage, database reads and writes are unavailable through either server and local browser calculations remain available.

- Each **user** is identified by `identity_shard`, `id` and `generation`. The optional [user ID allocator](docs/user-id-reuse.md) checks references before reusing an ID and assigns a new generation. Existing data keeps its identifiers.
- Password changes revoke older **sessions** through `session_version`. The browser stores operation metadata to reconcile a password change. The request carries the password. If the response is lost, check the original operation record before signing in again.
- Each **cloud save** carries a UUID `operationId`. The snapshot’s `revision` protects against concurrent overwrites. The snapshot, request digest and result commit together in one InnoDB transaction under a shared guard. If the outcome is unknown, query the original ID. A retry must reuse the same ID, revision and content. The server rejects conflicting content.

Each application JVM has a connection pool capped at four connections and a prepared statement cache capped at 64 entries. A busy application can reject requests quickly, and response times vary with load. The single-database backup and isolated restore tools are in the Sumbrim project's `ops/single-database/` directory.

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
