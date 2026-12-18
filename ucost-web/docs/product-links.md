# Product links and code reuse

[English](product-links.md) · [简体中文](product-links.zh-CN.md)

UCost links material, labour and direct-expense rows to a product or batch through an immutable `productRef`. The visible product code is an editable business label. A code change preserves existing links. Duplicate visible codes still block calculation until corrected.

## Resolve unlinked rows

Deleting a product leaves each detail row with its original code and reference. A replacement product receives a new reference even if its code is identical. To restore the costing report, review unlinked rows in materials, labour and direct expenses. Assign each row to the intended product or resolve it explicitly. Cost pools keep their existing cost-centre and allocation rules.

## Import and export

| Input | How UCost handles the links |
| --- | --- |
| Legacy complete JSON from the cloud, a local draft or an import | On first load, UCost upgrades the data in memory. A trimmed code must match exactly one product. Missing and ambiguous matches remain unlinked. |
| Legacy product CSV without references | Imported products receive new identities. Existing detail rows retain their previous references and become unlinked if their products are missing. |
| Legacy material, labour or direct-expense CSV without references | All imported rows require explicit assignment, even when the visible code matches. |
| Current complete JSON and CSV exports | Valid imports preserve references, including orphan references. Invalid or mixed versions are rejected and the current workspace stays in place. |

Inspect the associations across all files before saving. An in-memory upgrade reaches the cloud or draft only after an explicit save. Export a backup when appropriate.

A legacy file cannot reveal which product an earlier code reuse should have linked to. Review those cases manually. Removing the version marker and every reference from a `v1` file makes it indistinguishable from legacy data. The altered file cannot establish the original identities.

## Save and recover

- Cloud saves use the original operation ID and revision. If the response is lost, query the original operation before editing again. A timeout leaves the outcome uncertain. Reconcile a stale revision against the cloud copy.
- Keep an older pending operation until its result is known. Only an explicit upgrade response indicating that the operation never started permits retiring that request and submitting reviewed data as a new save. Existing receipts remain queryable.
- Product references count toward the 2 MiB API request limit. A rejected save leaves the changes unsaved.
- Before refreshing an old tab, export unsaved work. Reload the app, engine and product-link scripts, then review or import the saved work. An old tab retains its offline calculation rules. The server rejects new legacy snapshot writes. Refreshing the page or changing a cache key cannot correct an existing association.

Before rolling back, check the [release compatibility and verification record](release-history/ucost-product-links.md).
