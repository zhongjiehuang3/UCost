# Product links in version `v1`

[English](ucost-product-links.md) · [简体中文](ucost-product-links.zh-CN.md)

> This historical record uses `OneDrive root/` for the `Zhongjie_Huang_s_Database` folder in OneDrive. Verify current settings and recovery material before acting on it.

Version `v1` introduced stable product references in complete workspaces and CSV exports. It retained the existing account and transaction safeguards and required no new database table, service or background coordinator. See [product links and code reuse](../product-links.md) for the rules for legacy imports, unlinked rows, old browser tabs and pending saves.

## Rollback compatibility

An older WAR may ignore references and silently attach rows by visible product code. Before reverting, preserve a verified current backup, retain operation receipts, reconcile uncertain saves and review a compatibility or migration plan. Test the older interface with the saved associations separately from the database restore.

## Verification scope

The local candidate passed deterministic engine and JavaScript checks. Headless browser tests covered deletion, code reuse, explicit reassignment, renaming, JSON and draft round trips, and legacy CSV behaviour. A simulated HTTP service covered revision conflicts and cloud save and load operations. Production and provider validation require separate deployment and verification receipts.
