# UCost

[English](README.md) · [简体中文](README.zh-CN.md)

UCost is a manufacturing cost accounting workspace. The maintained web application, tests and deployment instructions are in `ucost-web/`. Builds produce `ucost-web/target/ucost.war`.

## Local use and build

Open [`ucost-web/index.html`](ucost-web/index.html) in a browser to try the costing engine. Sign-in, cloud saves and cookie management require a configured backend.

### Build and test

Use JDK 21, Maven 3.9 and Node.js. From the repository root, run the [build script](ucost-web/scripts/build.sh).

```sh
sh ucost-web/scripts/build.sh
```

The script runs the costing engine checks, the Node.js frontend tests and Maven verification in order. A successful build produces the WAR. Set `JAVA_HOME`, `UCOST_MAVEN` and `UCOST_NODE` to select the tools.

### Configuration and project files

The [web application README](ucost-web/README.md) covers build options, database architecture, identity fields and upgrades. Current cloud server details are in the local OneDrive folder under `Linux_Server_*/README.md`.

The [project package guide](05_Project_Documentation/README.md) describes the manufacturing data templates, the V2 offline prototype and the preview and brand assets. Live connection settings and credentials are managed outside the project directory.

## Identifier reuse

See the [identifier reuse policy](docs/identifier-reuse.md) for the current safe numeric-ID scope, transaction and generation requirements, and identifiers that must not be recycled.

## Product code reuse and retained details

See [safe product associations](ucost-web/docs/product-links.md) before importing old workspaces or rolling back this release. Product codes remain editable; stable references prevent deleted products' detail rows from attaching to a different product with the same code. Export unsaved data before refreshing an older tab.

## Release and recovery

Use `ucost.war` with Maven set to `current`. Record the Git commit, UTC time and package digest. Back up costing data and import templates separately by date, outside the serving hosts. Product codes and transaction identifiers remain unchanged.
