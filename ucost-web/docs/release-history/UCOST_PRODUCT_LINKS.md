[English](UCOST_PRODUCT_LINKS.md) · [简体中文](UCOST_PRODUCT_LINKS.zh-CN.md)

> Historical release record. Paths beginning `OneDrive root/` are relative to the `Zhongjie_Huang_s_Database` folder in OneDrive. Verify current settings and recovery material before acting on historical details.

# UCost product links and reused product codes

## What changes

UCost now associates a product or batch with material, labour and direct-expense rows through an immutable `productRef`, not through its visible product code. The visible code remains a user-entered business label. Editing that code keeps the product's existing linked rows; temporarily typing the same code as another product cannot redirect them. Duplicate visible codes still cause the existing calculation validation to fail until corrected.

Deleting a product preserves its detail rows, their original visible product code and their original reference. Those rows become unlinked and the costing report is blocked until the user explicitly assigns them to an existing product or otherwise resolves them. Creating another product with the same visible code gives the new object a fresh reference and does not automatically attach the deleted product's rows. Review the unlinked rows in each of materials, labour and direct expenses and select the intended product. Cost pools retain their existing cost-centre and allocation rules.

## Existing data and exchange files

A complete legacy JSON workspace loaded from the cloud, a local draft or a JSON import is upgraded **in memory** on first load. Rows whose original code, after trimming whitespace, matches exactly one product continue to be associated with that product. Missing or ambiguous matches are left unlinked for review. This upgrade is not written to the cloud or local draft until the user explicitly saves. Inspect the resulting associations, then save or export a backup as appropriate. The migration cannot infer a correct historical association if old data was already incorrectly re-associated by a previously reused code; review those cases manually. If an external process removes both the version marker and every reference from a v1 file, it becomes indistinguishable from a legacy file; the original identities and associations cannot be proven from that altered file alone.

New complete JSON and new CSV exports include product references. Re-importing valid new-format data preserves those references, including orphan references, and invalid or mixed-version inputs are rejected instead of silently replacing the current workspace. If a legacy products CSV has no references, its imported products are treated as new objects; existing detail rows are retained as unlinked when their old product identities are no longer present. A legacy material, labour or direct-expense CSV without references imports its rows as unlinked, even when a visible code matches: choose the product explicitly for each row. This avoids guessing. New-format CSVs can preserve the original relationship through their references; make sure all relevant files and their intended associations are reviewed before saving.

## Cloud saves and existing browser tabs

Cloud saves still use the existing revision check and original operation ID. If a save result is uncertain, check the original operation before making another change; a timeout does not prove rollback. A stale revision is rejected and must be reconciled against the cloud copy. Existing older-format pending operations are checked using their original ID; only an explicit not-started upgrade response permits retiring that pending request and submitting the reviewed current data as a new save. Existing receipts remain queryable.

Before refreshing an already open older UCost tab, export any unsaved work. Reload the page to obtain the current app, engine and product-link scripts, then import or review the saved work. A previously open old tab cannot be forced to apply the new association rules to its offline calculations. The server rejects newly attempted legacy-format snapshot writes under the current release, while retaining the result lookup for earlier operations. Neither browser refresh nor a new cache-busting URL can repair an incorrect association already stored in older data.

The existing 2 MiB API request-body limit remains in place; product-reference fields add some bytes to a snapshot. If a workspace exceeds the limit, the application must report the rejection rather than claim a save. No new database table, service, background coordinator or replacement of the existing account and transaction safeguards is required.

## Rollback and verification boundary

Do not blindly roll back to an older WAR after saving v1 product-link data. Older code may ignore the references and calculate by visible product code, silently associating the wrong rows. Before any rollback, preserve a current verified backup and review an explicit compatibility or data-migration plan; retain operation receipts and reconcile unknown saves. An isolated database restore is not by itself a test that the older UI understands the new association format.

The local candidate was checked with deterministic engine and JavaScript tests and headless browser tests for deletion, code reuse, explicit reassociation, rename, JSON/draft round trips and legacy CSV behavior. A separate browser test used a simulated HTTP cloud service for revision conflict and save/load behavior; it is not a claim of production data or provider testing. Refer to the actual deployment and validation receipts for release status.
