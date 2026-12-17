# UCost Manufacturing Cost Accounting

[English](README.md) · [简体中文](README.zh-CN.md)

The project package was assembled on 1 December 2026. UCost is the English product name. The U comes from the original Chinese brand, Youcheng. The development codename was CostPilot AI.

## Project purpose

UCost provides a prototype and tools for collecting, categorising, allocating and analysing manufacturing costs. It is designed around data from Kingdee ERP, Excel ledgers and manual bookkeeping.

## Package contents

- `01_Program_and_Source` contains the original offline Manufacturing V2 prototype, its source and CSV samples.
- `02_Data_Collection_and_Templates` contains a data collection and export guide and the V3 toolkit for Kingdee and manual Excel ledgers.
- `03_Interface_Previews` contains demonstration and interface screenshots.
- `04_Brand_and_Icons` contains the transparent icon and brand concept image. The website uses the 512 px icon in `ucost-web/ucost-icon.png`.
- `05_Project_Documentation` contains this guide.
- `ucost-web` contains the maintained website, backend, tests and deployment package.

The archived prototype, workbooks and images retain their original content, including Chinese text where present.

## How to use the package

1. Extract [the Manufacturing V2 archive](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) and open its offline HTML file in your browser. The archive also contains source, samples and documentation for the prototype.
2. Open the [Kingdee and manual Excel toolkit](../02_Data_Collection_and_Templates/CostPilot_Manufacturing_Kingdee_and_Manual_Excel_Toolkit_V3.xlsx) to collect cost data from the company's ERP, Excel ledgers or manual records.
3. For website maintenance, follow the [web application README](../ucost-web/README.md). Server rebuild and operations instructions are in the local OneDrive folder under `Linux_Server_*/README.md`.
4. Verify the calculations with fictional or de-identified data. Confirm the costing rules before preparing formal financial statements.

## Product scope

This package contains a prototype and working tools for manufacturing cost accounting. Automatic recognition of arbitrary Excel files, live Kingdee ERP integration, complete multi-stage cost transfers, financial close and audit traceability require further development or validation with real companies. The sample data is for demonstration. Availability of AI chat and cloud endpoints depends on the deployment.

## Data handling

Obtain the appropriate authorisation before handling customer information. Prefer a local or controlled environment approved by the company. Limit access to payroll, customer and supplier data and collect only the necessary fields. Obtain authorisation before uploading real company accounts or vouchers to an external cloud service.
