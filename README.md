# UCost

[English](README.md) · [简体中文](README.zh-CN.md)

UCost is a manufacturing cost accounting workspace. The maintained web application, tests and deployment instructions are in `ucost-web/`. Builds produce `ucost-web/target/ucost.war`.

Run `sh ucost-web/scripts/build.sh` from the project root to verify the costing formulas, frontend and Java backend and build the WAR. The build requires Java 21, Maven and Node.js. Set `UCOST_MAVEN` and `UCOST_NODE` to use particular executables.

The build options, database architecture, identity fields and upgrade instructions are in the [web application README](ucost-web/README.md). Current cloud server details are in the local OneDrive folder under `Linux_Server_*/README.md`.

The [project package guide](05_Project_Documentation/README.md) describes the manufacturing data templates, the V2 offline prototype and the preview and brand assets. Live connection settings and credentials are managed outside the project directory.

## Identifier reuse

See [identifier reuse policy](docs/identifier-reuse.md) for the current safe numeric-ID scope, transaction and generation requirements, and identifiers that must not be recycled.

## Product code reuse and retained details

See [safe product associations](ucost-web/docs/product-links.md) before importing old workspaces or rolling back this release. Product codes remain editable; stable references prevent deleted products' detail rows from attaching to a different product with the same code. Export unsaved data before refreshing an older tab.
