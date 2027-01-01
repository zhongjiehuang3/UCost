/* UCost display-only localisation. Accounting data and request payloads are never translated. */
(function (root, factory) {
  const api = factory(root);
  if (typeof module === 'object' && module.exports)
    module.exports = api;
  else
    root.UCostI18n = api;
})(typeof globalThis !== 'undefined' ? globalThis : this, function (root) {
  'use strict';
  const EN = Object.freeze({
    "仅必要": "Necessary only",
    "接受全部": "Accept all",
    "自定义": "Customize",
    "Cookie 分类": "Cookie categories",
    "必要 Cookie": "Necessary cookies",
    "始终启用": "Always on",
    "用于登录、安全检查和云端保存。": "Keep sign-in, security checks and cloud saving working.",
    "可选偏好": "Optional preferences",
    "在此浏览器记住所选界面语言。": "Remember your chosen interface language in this browser.",
    "保存设置": "Save settings",
    "不使用 Cookie，仅在本机继续": "Continue locally without cookies",
    "必要 Cookie 用于登录和云端保存。你可以选择让此浏览器记住界面偏好。本站不使用分析或广告 Cookie。":
      "Necessary cookies support sign-in and cloud saving. You can let this browser remember your preferences. UCost uses no analytics or advertising cookies.",
    "会话剩余": "Session expires in",
    "会话到期时间": "Session expires at",
    "会话已到期": "Session expired",
    "当前会话已到期，请重新登录。": "Your session has expired. Sign in again.",
    "会话有效": "Session active",

    "登录身份已改变，请重新核对。": "The session identity changed. Check again.",
    "结果尚未确认，请查询上次结果；原操作编号与内容已保留。":
      "The outcome is unknown. Check the previous result. The original operation ID and content are retained.",
    "上次保存已确认；当前修改若有变化，请另行保存。":
      "The previous save was confirmed. Save again to include later changes.",
    "请刷新页面以升级产品关联后再保存；未保存的数据请先导出 JSON。":
      "Export any unsaved data as JSON, then reload the page to upgrade product links before saving.",
    "产品关联标识无效，请核对数据；现有云端数据未更改。":
      "The product links are invalid. Review the workspace. Your cloud data is unchanged.",
    "事务已回滚，请保留原操作编号重试":
      "The transaction rolled back. Retry with the original operation ID.",
    '保存未开始，请先读取并核对云端数据。':
      'The save did not start. Load and review the cloud data first.',
    '旧版保存未开始，请重新保存当前数据。':
      'The old-format save did not start. Please save the current data again.',
    'CSV 表头重复': 'CSV contains duplicate headers.',
    '产品身份编号无效或重复': 'Product identity is invalid or duplicated.',
    '产品关联版本缺失或无效': 'Product link version is missing or invalid.',
    '产品关联数据格式无效': 'Product link data is invalid.',
    '明细产品身份编号无效': 'The detail row product identity is invalid.',
    '请选择有效产品': 'Select a valid product.',
    '旧版明细需要重新选择产品。': 'Select a product for each imported legacy detail row.',
    "请求未开始，请稍后重试；如有先前未确认的操作，请先查询结果。":
      "This request did not start. Try again later; check any earlier unconfirmed operation first.",
    "共": "Total:",
    "行": "rows",
    "项": "items",
    "人工": "Labour",
    "优成": "",
    "元。": " CNY.",
    "全厂": "All centres",
    "公式": "Formula",
    "关闭": "Close",
    "单位": "unit",
    "变动": "Variable",
    "另有": "Another",
    "固定": "Fixed",
    "密码": "Password",
    "导入": "Import",
    "尚无": "No",
    "操作": "Action",
    "材料": "Materials",
    "条)": " entries)",
    "登录": "Sign in",
    "账号": "Account",
    "车间": "Workshop",
    "项）": " items)",
    "例：米": "e.g. metres",
    "分摊率": "Allocation rate",
    "工作台": "Workspace",
    "已分配": "Allocated",
    "已导入": "Imported",
    "待核对": "To review",
    "待确认": "To confirm",
    "新密码": "New password",
    "未分配": "Unallocated",
    "未命名": "Unnamed",
    "未登录": "Not signed in",
    "用户名": "Username",
    "费用池": "Cost pool",
    "退料量": "Returned quantity",
    "需补充": "Outstanding:",
    "领用量": "Issued quantity",
    "；差额": "; difference",
    "个费用池": "cost pools",
    "产品编号": "Product ID",
    "人工工时": "Labour hours",
    "企业名称": "Company name",
    "修改密码": "Change password",
    "分摊依据": "Allocation basis",
    "分摊动因": "Allocation driver",
    "前往补充": "Complete input",
    "单位成本": "Unit cost",
    "受益产品": "Benefiting product",
    "完工成本": "Finished cost",
    "工作步骤": "Workflow steps",
    "已登录：": "Signed in: ",
    "归集类别": "Cost category",
    "当前密码": "Current password",
    "成本中心": "Cost centre",
    "操作失败": "The operation failed",
    "文件为空": "The file is empty",
    "期初在产": "Opening WIP",
    "期末在产": "Closing WIP",
    "本期完工": "Completed this period",
    "材料台账": "Material ledger",
    "材料名称": "Material name",
    "材料耗用": "material usage",
    "查看报表": "View report",
    "核算期间": "Accounting period",
    "核算结果": "Results",
    "核算设置": "Accounting setup",
    "核算货币": "Accounting currency",
    "注册账号": "Create account",
    "直接人工": "Direct labour",
    "直接费用": "direct costs",
    "确认修改": "Confirm change",
    "确认注册": "Confirm registration",
    "行\">×": "\">×",
    "计量单位": "Measurement unit",
    "读取云端": "Load from cloud",
    "费用分配": "Cost allocation",
    "费用性质": "Cost behaviour",
    "费用总额": "Total cost",
    "退出登录": "Sign out",
    "选择产品": "Select a product",
    "+ 未分配": "+ unallocated",
    "= 已分配": "= allocated",
    "← 上一步": "← Previous",
    "⚠ 无产品": "⚠ No products in",
    "⚠ 未关联": "⚠ Unlinked",
    "下一步 →": "Next →",
    "企业与方法": "Company and method",
    "例：零件A": "e.g. Component A",
    "保存到云端": "Save to cloud",
    "保存失败：": "Save failed: ",
    "其他直接费": "Other direct costs",
    "分配制造费": "Allocated overheads",
    "制造费用池": "Overhead cost pools",
    "加权平均法": "weighted-average method",
    "动因使用量": "Driver usage",
    "勾稽差额：": "Reconciliation difference: ",
    "工序/岗位": "Process / role",
    "当前账号：": "Current account: ",
    "未命名产品": "Unnamed product",
    "核心公式：": "Core formula: ",
    "正在注册…": "Creating account…",
    "正在登录…": "Signing in…",
    "没有数据行": "There are no data rows",
    "自定义动因": "Custom driver",
    "读取失败：": "Load failed: ",
    "费用池名称": "Cost-pool name",
    "\">删除对象": "\">Delete object",
    "+ 添加产品": "+ Add product",
    "+ 直接人工": "+ direct labour",
    "+ 直接材料": "+ direct materials",
    "= 完工成本": "= finished cost",
    "· 数据错误": "· Invalid data",
    "下载 CSV": "Download CSV",
    "两种分配公式": "Two allocation formulas",
    "例：焊缝长度": "e.g. Weld length",
    "保存本机草稿": "Save local draft",
    "其他直接费用": "Other direct costs",
    "再次输入密码": "Confirm password",
    "制造费用分摊": "Overhead allocation",
    "变动制造费用": "Variable overheads",
    "固定制造费用": "Fixed overheads",
    "基本核算信息": "Basic accounting information",
    "多种动因分配": "Allocate by driver",
    "完工数量单位": "Completed-quantity unit",
    "实际动因总量": "Actual driver total",
    "导入 CSV": "Import CSV",
    "成本对象 #": "Cost object #",
    "成本对象数量": "Number of cost objects",
    "成本核算对象": "Cost objects",
    "成本核算报告": "Cost report",
    "本期完工数量": "Quantity completed this period",
    "材料实际耗用": "Actual material usage",
    "检查当前数据": "Review current data",
    "生产成本勾稽": "Production-cost reconciliation",
    "直接燃料动力": "Direct fuel and power",
    "直接费用项目": "Direct-cost item",
    "确定核算口径": "Define the cost basis",
    "约当产量法按": "Equivalent-unit costing uses the ",
    "自定义作业量": "Custom activity measure",
    "计入材料成本": "Capitalised material cost",
    "读取本机草稿": "Load local draft",
    "费用池平衡：": "Cost-pool balance: ",
    "载入演示数据": "Load demo data",
    "非正常耗用量": "Abnormal quantity",
    "面积 / ㎡": "Area / m²",
    "（未填编号）": "(ID missing)",
    "+ 其他直接费": "+ other direct costs",
    "+ 分配制造费": "+ allocated overheads",
    "= 期初在产品": "= opening WIP",
    "− 期末在产品": "− closing WIP",
    "产品 / 批次": "Product / batch",
    "人工工时(h)": "Labour hours (h)",
    "人工工时与电费": "Labour and power",
    "人民币 CNY": "Chinese yuan · CNY",
    "件/米/㎡/吨": "pieces / m / m² / tonnes",
    "在产品计算方法": "WIP costing method",
    "导入 JSON": "Import JSON",
    "导出 JSON": "Export JSON",
    "成本勾稽与导出": "Reconcile and export",
    "成本暂不能出具": "The cost report is not ready",
    "数据行格式无效": "Invalid data-row format",
    "无法读取草稿：": "Unable to load the draft: ",
    "服务器：确认中": "Connecting to server",
    "期初在产品成本": "Opening WIP cost",
    "期末在产品成本": "Closing WIP cost",
    "期末在产品数量": "Closing WIP quantity",
    "材料领退料记录": "Material issues and returns",
    "查看下一项 ›": "Next item ›",
    "浏览器本地计算": "Calculated in your browser",
    "登录 / 注册": "Sign in / register",
    "登记完工及在产": "Completed output and WIP",
    "直接人工与动力": "Direct labour and power",
    "缺少必要表头：": "Required columns are missing: ",
    "耗用与异常损失": "Usage and abnormal losses",
    "自定义动因单位": "Custom-driver unit",
    "自定义动因名称": "Custom-driver name",
    "自定义成本动因": "Custom cost driver",
    "至少 12 位": "At least 12 characters",
    "计算口径及隐私": "Cost basis and privacy",
    "费用金额(元)": "Cost amount (CNY)",
    "\">+ 添加一行": "\">+ Add row",
    "· 缺失或未确认": "· Missing or unconfirmed",
    "● 本地计算引擎": "● Local calculation engine",
    "✓ 平衡检查通过": "✓ Balance checks passed",
    "产品成本核算方式": "Product-costing method",
    "加工完工程度 %": "Conversion completion %",
    "加权平均约当产量": "Weighted-average equivalent units",
    "单价(元/单位)": "Unit price (CNY / unit)",
    "多费用池分摊规则": "Multiple cost-pool allocation",
    "完工入库产品成本": "Cost of completed output",
    "已读取云端数据。": "Cloud data loaded.",
    "成本数据核对助手": "Cost-data review assistant",
    "本期直接材料成本": "Direct materials this period",
    "机器工时 / h": "Machine hours / h",
    "材料完工程度 %": "Material completion %",
    "查询上次请求结果": "Query previous request",
    "清空当前核算数据": "Clear current cost data",
    "生产对象与在产品": "Cost objects and WIP",
    "生产批次 / 次": "Production batches / count",
    "生成成本报告 →": "Create cost report →",
    "直接人工工时台账": "Direct-labour hours ledger",
    "记录数量超过限制": "The record count exceeds the limit",
    "CSV 导入失败：": "CSV import failed: ",
    "CSV 引号未闭合": "Unclosed CSV quotation",
    "Cookie 设置": "Cookie settings",
    "· 产品分配详情（": "· Product allocation details (",
    "不含单列非正常耗用": "Excludes separately reported abnormal usage",
    "不启用，仅本地使用": "Continue locally without cookies",
    "产品 / 批次名称": "Product / batch name",
    "例：SKU-001": "e.g. SKU-001",
    "加工重量 / kg": "Processed weight / kg",
    "各产品完工成本明细": "Finished cost by product",
    "固定制造费用未分配": "Unallocated fixed overheads",
    "如何选择核算方法？": "Which costing method should I use?",
    "已保存到个人云端。": "Saved to your cloud account.",
    "成本中心 / 车间": "Cost centre / workshop",
    "所属车间/成本中心": "Workshop / cost centre",
    "手工已核定期末在产": "Manually verified closing WIP",
    "期初在产品加工成本": "Opening WIP conversion cost",
    "期初在产品材料成本": "Opening WIP material cost",
    "本期制造费用已分配": "Overheads allocated this period",
    "本期完工产品总成本": "Total finished cost this period",
    "本期实际金额(元)": "Actual amount this period (CNY)",
    "第 1 / 6 步": "Step 1 / 6",
    "CSV 文件读取失败": "Unable to read the CSV file",
    "JSON 导入失败：": "JSON import failed: ",
    "全厂 / 全成本中心": "All workshops / cost centres",
    "删除本机已保存的草稿": "Delete the saved local draft",
    "制造业成本核算工作台": "Manufacturing cost workspace",
    "含附加用工成本/小时": "Total employment cost / hour",
    "在产品成本（WIP）": "Work in progress (WIP)",
    "导出成本结果 CSV": "Export cost results as CSV",
    "展开逐条计算追溯 (": "Calculation trace (",
    "核对状态必须是布尔值": "Confirmation flags must be boolean values",
    "注册已完成，请登录。": "Registration completed. Please sign in.",
    "浏览器存储无法访问：": "Browser storage is unavailable: ",
    "确认删除这一条记录？": "Delete this record?",
    "非正常消耗与闲置产能": "Abnormal usage and idle capacity",
    "两次输入的密码不一致。": "The passwords do not match.",
    "云端还没有保存的数据。": "No cloud data has been saved yet.",
    "产品 / 批次唯一编号": "Unique product / batch ID",
    "共享制造费用池分摊明细": "Shared-overhead allocation details",
    "可供分配的本期生产成本": "Production cost available for allocation",
    "启用必要 Cookie": "Enable necessary cookies",
    "打印 / 存为 PDF": "Print / save as PDF",
    "数据已通过当前规则校验": "The data passes the current validation rules",
    "服务器故障，请等待恢复": "The server is unavailable. Please wait for recovery.",
    "本机保存的草稿已清除。": "The saved local draft has been deleted.",
    "材料非正常耗用（单列）": "Abnormal material usage (separate)",
    "项未显示，请逐步补充。": "more items are hidden. Complete them step by step.",
    "UCost_制造业数据_": "UCost_ManufacturingData_",
    "✓ 核算完成 · 可复核": "✓ Calculation complete · Ready to review",
    "产品核对状态必须是布尔值": "Product confirmation flags must be boolean values",
    "例：XX机械制造有限公司": "e.g. Example Manufacturing Ltd",
    "当前输入未触发额外警示。": "The current inputs raise no additional warnings.",
    "数据留在本机，不自动上传": "Data stays here until you choose to upload",
    "期末在产品成本（已核定）": "Verified closing WIP cost",
    "核算说明、警示与追溯公式": "Notes, warnings and calculation trace",
    "固定费正常产能(动因单位)": "Normal capacity for fixed costs (driver units)",
    "请再次输入密码后确认注册。": "Enter the password again, then confirm registration.",
    "\">下载 CSV 模板/数据": "\">Download CSV template / data",
    "UCost_制造业成本核算_": "UCost_ManufacturingCost_",
    "尚不支持多步骤逐步结转分步法": "does not support step-by-step multistage cost transfers",
    "本版不自动重算原材料出库单价": "This version does not recalculate material issue prices",
    "行。请检查页面的待确认问题。": "rows. Review the outstanding questions on the page.",
    "规则驱动 · 不猜测缺失数据": "Rule based · Missing data is never guessed",
    "修改密码后所有设备需重新登录。": "Changing your password signs out all devices.",
    "各产品成本相加，不混合单位成本": "Adds product costs, without mixing unit costs",
    "不是有效的 UCost 数据结构": "This is not a valid UCost data structure",
    "可直接归属的燃料、动力及其他费用": "Directly attributable fuel, power and other costs",
    "\" aria-label=\"删除第": "\" aria-label=\"Delete row ",
    "仍有缺失或错误项目，不能导出结果。":
      "Complete or correct the outstanding items before exporting results.",
    "密码修改已完成，请使用新密码登录。":
      "Password change completed. Sign in with your new password.",
    "3–32 位字母、数字或 . _ -": "3–32 letters, digits, or . _ -",
    "登录后可手动保存和读取个人云端数据。":
      "Sign in to save or load your own cloud data manually.",
    "，不能将其当作已实现的财务结账功能。":
      ". It must not be treated as a financial close system.",
    "分摊机器/管理费用不等于重复计入直接工资":
      "Allocating equipment or management overheads does not add direct wages a second time",
    "删除此浏览器中 UCost 保存的草稿？": "Delete the UCost draft saved in this browser?",
    "展开分配动因（按选用的费用分摊依据填写）":
      "Allocation drivers (complete the drivers used by your cost pools)",
    "无法保存到浏览器，请使用导出 JSON：": "Unable to save in the browser. Use Export JSON: ",
    "读取本机草稿将覆盖当前工作台，是否继续？":
      "Loading the local draft replaces the current workspace. Continue?",
    "载入演示数据将覆盖当前工作台，是否继续？":
      "Loading demo data replaces the current workspace. Continue?",
    "上次请求已完成，请核对当前账号状态后继续。":
      "The previous request completed. Check the current account state before continuing.",
    "上次请求未成功；可以核对或更改输入后再试。":
      "The previous request was unsuccessful. Review or change the inputs before trying again.",
    "优成 UCost · 制造业成本核算工作台": "UCost · Manufacturing cost workspace",
    "导出前请由熟悉企业生产过程的成本会计复核。":
      "Ask a cost accountant familiar with your production process to review this before export.",
    "已核对该产品全部材料台账（无材料也需确认）":
      "All material entries for this product have been reviewed (confirm even when none apply)",
    "已核对该产品全部直接人工（无人工也需确认）":
      "All direct labour for this product has been reviewed (confirm even when none applies)",
    "无法关闭 Cookie，请检查连接后重试。":
      "Unable to disable cookies. Check the connection and try again.",
    "登录和云端保存需要启用必要 Cookie。":
      "Necessary cookies must be enabled for sign-in and cloud saving.",
    "CSV 文件超过 20 MB，请拆分后重试。":
      "The CSV file exceeds 20 MB. Split it into smaller files and try again.",
    "使用该 JSON 替换当前工作台的所有数据？":
      "Replace all data in the current workspace with this JSON file?",
    "记录。没有该项业务也必须在核对项中明确确认。":
      "records. Confirm the review item even when this activity does not apply.",
    "还没有产品。请添加第一个产品或导入 CSV。":
      "No products yet. Add your first product or import a CSV file.",
    "JSON 文件超过 20 MB，请拆分后重试。":
      "The JSON file exceeds 20 MB. Split it into smaller files and try again.",
    "按企业的实际成本核算方法，配置范围与计算口径。":
      "Configure the scope and basis to match your company's actual costing method.",
    "尚未取得明确结果，请稍后查询，或使用原内容重试。":
      "No definite result is available yet. Query again later or retry with the original contents.",
    "清空当前会话的所有成本核算数据？此操作无法撤销。":
      "Clear all cost data in this session? This cannot be undone.",
    "尚未确认请求结果；请查询上次结果或保留原内容重试。":
      "The request result is unconfirmed. Query the previous result or retry with the original contents.",
    "没有找到此浏览器保存的 CostPilot 草稿。": "No UCost draft was found in this browser.",
    "上一笔保存已确认；当前修改尚未保存，请再次点击保存。":
      "The previous save is confirmed. The current edits are not saved yet; click Save again.",
    "当前为单节点降级运行；这段时间的新写入仅有一份副本。":
      "Running in degraded single-node mode. New writes currently have only one copy.",
    "请妥善保存密码。当前版本没有邮箱验证和自助找回密码。":
      "Keep your password safe. This version has no email verification or self-service password recovery.",
    "先确定核算期间、核算对象与成本口径，避免不同口径混算。":
      "Define the period, cost objects and cost basis before combining figures.",
    "分配依据、分配率、成本中心及未分配固定费用都可逐条追溯。":
      "Review each allocation basis, rate, cost centre and unallocated fixed cost.",
    "数据？将替换当前页面该类记录；请先导出 JSON 备份。":
      "data? This replaces records of this type in the current workspace. Export a JSON backup first.",
    "正常产能不足时未分配部分单列为期间费用，不自动计入存货。":
      "When normal capacity is not met, the unallocated amount is shown separately as a period cost, not automatically included in inventory.",
    "费用池总额 ÷ 受益产品实际动因合计 × 各产品动因值。":
      "Cost-pool total ÷ total actual driver usage of benefiting products × each product's driver usage.",
    "\" style=\"margin-left:6px\">去补数": "\" style=\"margin-left:6px\">Complete input",
    "一套账对应一个核算期间；跨月、跨车间的成本请按相同口径归集。":
      "Each dataset covers one accounting period. Use a consistent basis when collecting costs across months or workshops.",
    "优成 UCost 制造业成本核算工作台，本地计算与数据核对。":
      "UCost manufacturing cost workspace, with local calculation and data review.",
    "优成 UCost · 原型版（非ERP、非审计或正式结账系统）":
      "UCost · Prototype (not an ERP, audit or financial close system)",
    "依据：企业产品成本核算制度（试行）、企业会计准则第1号——存货":
      "Reference: Enterprise Product Cost Accounting System (Trial) and Accounting Standard for Business Enterprises No. 1 — Inventories",
    "各项目是成本流转汇总。两处差额必须为 0（允许浮点显示误差）。":
      "These figures summarise the cost flow. Both differences must be zero, allowing for floating-point display error.",
    "已确认本期间所有应分配的生产制造费用池均已登记（没有也需确认）":
      "All production-overhead pools for this period have been entered (confirm even when none apply)",
    "登记领料、退料与异常耗用，自动按材料计量单位计算直接材料成本。":
      "Record material issues, returns and abnormal usage to calculate direct material costs in each material's unit.",
    "退出登录将清空当前工作台；未保存的数据请先保存或导出。继续吗？":
      "Signing out clears the current workspace. Save or export any unsaved data first. Continue?",
    "不直接构成上述产品存货成本的金额单列，需结合会计政策和凭证核对。":
      "Amounts outside these products' inventory costs are shown separately and must be reviewed against your policies and supporting records.",
    "查看完工产品成本、单位成本、在产品、费用分摊明细与核算勾稽校验。":
      "Review finished costs, unit costs, work in progress, allocation details and reconciliation checks.",
    "每个共同费用池可以选择不同的分配动因；固定制造费用考虑正常产能。":
      "Choose a driver for each shared cost pool. Fixed overhead allocation considers normal capacity.",
    "已核对所有可直接归属的燃料动力及其他生产费用（没有填报项也需确认）":
      "All directly attributable fuel, power and other production costs have been reviewed (confirm even when none apply)",
    "读取云端数据会替换当前工作台。建议先导出 JSON 备份，是否继续？":
      "Loading cloud data replaces the current workspace. Export a JSON backup first. Continue?",
    "为防止把缺少的数字当作0，本系统在必要数据缺失或账目异常时停止出具结果。":
      "To avoid treating missing amounts as zero, results are withheld when required data is missing or inconsistent.",
    "按产品品种或生产批次建立成本对象，并确定完工数量、费用动因与在产品成本。":
      "Create cost objects by product or batch, then define completed quantities, allocation drivers and work-in-progress costs.",
    "按人工工时乘以单位人工成本，并单独归集可追溯的生产燃料、动力等直接费用。":
      "Calculate labour from hours and hourly cost, and record directly traceable fuel, power and other costs separately.",
    "这些数字代表当前成本中心、当前期间该产品对应的实际作业量；不是单件用量。":
      "Enter actual activity for this product, cost centre and period. These are not per-unit quantities.",
    "不同计量单位采用各自的完工量计算单位成本；不出具无意义的“全厂平均单价”。":
      "Each product's unit cost uses its own completed quantity. An incomparable factory-wide average unit price is not calculated.",
    "已将草稿保存在本机这个浏览器中。公共电脑或共用账号不建议保存敏感财务数据。":
      "The draft is saved in this browser. Avoid saving sensitive financial data on public computers or shared accounts.",
    "该账号已有云端数据。保存将替换云端数据；如需保留，请先读取或备份。继续吗？":
      "This account already has cloud data. Saving replaces it. Load or back it up first if you need to keep it. Continue?",
    "没发生的金额请明确填 0；不清楚的金额先保持空白，防止系统给出虚假的准确结果。":
      "Enter zero explicitly when an amount does not apply. Leave unknown amounts blank so the system does not imply false precision.",
    "费用池总额 ÷ max(实际动因总量，正常产能动因总量) × 各产品实际动因。":
      "Cost-pool total ÷ max(actual driver total, normal-capacity driver total) × each product's actual driver usage.",
    "只填可以直接追溯到某个产品的费用；共同生产电费、厂房租金等填在下一步制造费用池。":
      "Enter only costs directly traceable to a product. Put shared production power, rent and similar costs in the next step's overhead pools.",
    "每个对象单独计算完工成本；不同产品的计量单位可以不同，不会直接相加计算单位成本。":
      "Finished costs are calculated separately for each object. Products may use different units; unlike unit costs are never added together.",
    "逐产品、逐材料输入不同单位：公斤、米、平方米、张、件均可；费用自动按对应单价计算。":
      "Enter each product and material in its own unit, such as kg, metres, square metres, sheets or pieces. Costs use the matching unit price.",
    "可以进入「核算报告」查看成本明细与费用分摊。注意：系统无法替代企业对原始凭证真实性的核对。":
      "Open the Cost Report to review costs and allocations. The system cannot verify the authenticity of your source records.",
    "按产品实际工时 × 综合人工小时费率归集，费率应包含企业所采用口径下的工资及相关人工成本。":
      "Use actual product labour hours × the comprehensive hourly rate, including wages and related employment costs under your chosen basis.",
    "同一个产品可以承担多个费用池；不同费用池可以使用面积、机器工时、人工工时、批次数等不同动因。":
      "A product may receive costs from several pools, each using its own driver such as area, machine hours, labour hours or batch count.",
    "常见动因已内置工时、机器工时、平方米、重量、件数和批次数；这里可以额外定义一个工厂特有指标。":
      "Built-in drivers include labour and machine hours, area, weight, units and batches. Add a factory-specific measure here if needed.",
    "例如电费 ¥12,000，A 产品机器工时 130、B 产品 90，则 A 分配 ¥7,090.91。":
      "For example, power costs of ¥12,000 with 130 machine hours for A and 90 for B allocate ¥7,090.91 to A.",
    "例：A 产品组装工时 180 小时 × ¥42/小时 = ¥7,560。人工工时也可以用于多个费用池的动因分摊，但":
      "Example: 180 assembly hours for A × ¥42/hour = ¥7,560. Labour hours can also be used to allocate overhead pools, but ",
    "这是一份管理核算报告，不自动生成总账凭证，不包含存货跌价测试、各批次产成品发出计价、税务处理或复杂多步骤成本结转。":
      "This management-cost report does not create general-ledger entries or perform inventory impairment tests, finished-goods issue valuation, tax processing or complex multistage cost transfers.",
    "导入 CSV <input type=\"file\" class=\"sr-only\" data-import-csv=\"":
      "Import CSV <input type=\"file\" class=\"sr-only\" data-import-csv=\"",
    "大批连续生产、按同种产品归集通常采用品种法；订单型、小批量生产通常采用分批法。复杂的多步骤生产可建立不同成本对象进行管理分析，但本版":
      "Continuous mass production commonly uses product costing; order-based or small-batch production commonly uses batch costing. Separate cost objects can support analysis of complex processes, but this version ",
    "计算材料与加工两类约当单位成本。仅适用于所选成本对象的单阶段、合适的工艺与完工程度口径；材料可一次投入、加工费逐步发生。跨工序转入/转出、联副产品、返工成本需单独建模。":
      "to calculate separate material and conversion equivalent-unit costs. It applies only to a suitable single stage and completion basis. Materials may be added at once while conversion costs accrue gradually. Interstage transfers, joint/by-products and rework require separate modelling.",
    "登录和云端保存需要必要 Cookie，用于保持登录和安全验证。关闭后仍可使用本地核算；本站目前不使用分析或广告 Cookie。你的选择会保存在本机，可随时通过页面底部的“Cookie 设置”更改。":
      "Necessary cookies maintain your login and security checks for sign-in and cloud saving. Local costing remains available without them. This site uses no analytics or advertising cookies. Your choice stays in this browser and can be changed through Cookie settings in the footer.",
    "注意：面积可作为共享场地费用的受益依据，但固定厂房费用使用的“正常产能”与面积是否可比需要企业会计政策核定；不同工序、不同生产线及联产品共同成本，需要根据真实工艺决定受益对象。此版不自动优化或判断分摊标准是否合理。": "Area may be suitable for shared premises costs, but your accounting policy must establish whether it is comparable with normal capacity for fixed premises costs. Processes, production lines and joint costs need beneficiaries based on the actual production flow. This version does not choose or optimise an allocation basis.",
    "可资本化材料成本 =（领用量 − 退料量 − 单列的非正常耗用量）× 单价。正常生产损耗仍包含在实际耗用中；非正常耗用另列为损失候选项，不能再次计入产品成本。单价必须来自企业已确定的存货计价政策（如先进先出、加权平均），":
      "Capitalised material cost = (issues − returns − separately reported abnormal usage) × unit price. Normal production losses remain in actual usage. Abnormal usage is listed separately and must not be counted again in product cost. Unit prices must follow your established inventory valuation policy, such as FIFO or weighted average. ",
    "直接材料按「实际领用 − 退料 − 单列的非正常耗用」乘以材料单价归集；直接人工按工时 × 含用工成本的小时费率计；制造费用按每个费用池指定的动因分摊。核算在浏览器内完成；本机草稿保存在当前浏览器。登录后可手动保存到个人云端或读取云端数据，不会自动上传。":
      "Direct materials use (issues − returns − separately reported abnormal usage) × unit price. Direct labour uses hours × the comprehensive hourly rate. Each overhead pool uses its specified driver. Calculations run in your browser and local drafts stay here. Cloud saving and loading are manual after sign-in; nothing uploads automatically.",
    "机器工时（小时）": "Machine hours (h)",
    "直接人工工时（小时）": "Direct labour hours (h)",
    "占用面积（㎡）": "Occupied area (m²)",
    "完工产品数量（单位需可比）": "Completed quantity (comparable units required)",
    "加工重量（kg）": "Processed weight (kg)",
    "生产批次数（次）": "Production batch count",
    "直接材料成本（元）": "Direct material cost (CNY)",
    "直接人工成本（元）": "Direct labour cost (CNY)",
    "品种法 · 产品品种": "Product costing · Product type",
    "分批法 · 生产批次": "Batch costing · Production batch",
    "完工产量": "Completed quantity",
    "期初在产品": "Opening WIP",
    "期末在产品": "Closing WIP",
    "期末在产品材料完工程度（%）": "Closing WIP material completion (%)",
    "期末在产品加工完工程度（%）": "Closing WIP conversion completion (%)",
    "异常耗用量": "Abnormal usage quantity",
    "材料单位成本": "Material unit cost",
    "实际人工工时": "Actual labour hours",
    "全口径小时人工成本": "Comprehensive hourly labour cost",
    "金额": "Amount",
    "正常产能": "Normal capacity",
    "核算方式只支持品种法或分批法；分步法不在本版范围内。":
      "Only product and batch costing are supported. Multistage process costing is outside this version's scope.",
    "请填写核算期间（建议按月）。": "Enter the accounting period, preferably a month.",
    "请至少添加一个产品品种或生产批次。": "Add at least one product type or production batch.",
    "请确认制造费用池已经完整录入；没有共同制造费用，也需要明确确认。":
      "Confirm that all overhead pools are entered, including when no shared overheads apply.",
    "请确认直接燃料动力和其他直接费用是否完整录入（没有请勾选已核对）。":
      "Confirm that direct fuel, power and other direct costs are complete; confirm the review even when none apply.",
    "存在因正常产能不足而未分配的固定制造费用：应作为当期费用单独核对，不计入存货。":
      "Fixed overheads remain unallocated because normal capacity was not met. Review them separately as period costs, outside inventory.",
    "存在非正常材料耗用：已单列、不计入产品成本；其会计处理请与企业实际凭证核对。":
      "Abnormal material usage is reported separately and excluded from product cost. Review its accounting treatment against supporting records.",
    "不同产品的完工单位不同，却使用“数量”分配制造费用；可能缺乏可比性，建议改用工时、面积或标准工时。":
      "Products have different completed-quantity units but use quantity to allocate overheads. Consider labour hours, area or standard hours if the units are not comparable.",
    "没有制造费用池。请确认生产间接费用确实为0，而不是漏录。":
      "There are no overhead pools. Confirm that production overheads are genuinely zero rather than missing.",
    "计算结果超出可表示范围，请检查输入数据。":
      "The calculated values exceed the supported numeric range. Check the inputs.",
    "云端数据已被其他设备更新，请先读取并核对，或导出本地 JSON 备份":
      "Another device updated the cloud data. Load and review it, or export a local JSON backup.",
    "云端版本已到达上限": "The cloud revision has reached its limit.",
    "保存操作编号无效，请刷新页面后重试":
      "The save operation ID is invalid. Refresh the page and try again.",
    "同一保存操作编号不能用于不同内容":
      "The same save operation ID cannot be reused for different contents.",
    "密码已修改，请重新登录": "Password changed. Please sign in again.",
    "已保存到云端": "Saved to the cloud.",
    "已退出登录": "Signed out.",
    "当前密码不正确": "The current password is incorrect.",
    "必要 Cookie 已关闭": "Necessary cookies have been disabled.",
    "接口不存在": "The requested endpoint does not exist.",
    "操作编号已绑定其他内容；请先核对原操作结果":
      "The operation ID is bound to different contents. Check the original result first.",
    "操作编号无效": "Invalid operation ID.",
    "数据格式无效": "Invalid data format.",
    "新密码须为 12–128 位": "The new password must contain 12–128 characters.",
    "无法创建保存操作编号": "Unable to create a save operation ID.",
    "无法创建请求编号，请稍后重试": "Unable to create a request ID. Try again later.",
    "服务器编号暂不可用": "The server number is temporarily unavailable.",
    "未完成的保存记录无效，请先导出本地数据并核对云端":
      "The pending save record is invalid. Export local data and check the cloud copy first.",
    "查询内容无效": "Invalid query contents.",
    "注册成功，请登录": "Registration succeeded. Please sign in.",
    "用户名已被使用": "That username is already in use.",
    "用户名或密码不正确，或账号暂时锁定":
      "The username or password is incorrect, or the account is temporarily locked.",
    "用户名格式无效": "Invalid username format.",
    "用户名须为 3–32 位英文字母、数字或 . _ -；密码须为 12–128 位":
      "Use a 3–32 character username with English letters, digits or . _ -, and a 12–128 character password.",
    "登录凭据已改变，请重新登录": "The sign-in credentials changed. Please sign in again.",
    "登录已失效，请重新登录": "The session expired. Please sign in again.",
    "登录成功": "Signed in.",
    "登录身份不完整，请重新登录": "The sign-in identity is incomplete. Please sign in again.",
    "登录身份已改变，请重新登录": "The sign-in identity changed. Please sign in again.",
    "请先登录": "Please sign in first.",
    "请先登录后查询密码修改结果": "Sign in before querying the password-change result.",
    "请先退出当前账号": "Sign out of the current account first.",
    "请求格式无效或数据过大": "The request format is invalid or the data is too large.",
    "请求验证失败": "The request could not be verified.",
    "请求验证失败，请刷新页面后重试":
      "The request could not be verified. Refresh the page and try again.",
    "需要有效的操作编号，请保留原编号重试":
      "A valid operation ID is required. Retry with the original ID."
});

  const own = (o, k) => Object.prototype.hasOwnProperty.call(o, k);
  const escapeRegExp = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const matcher =
    new RegExp(Object.keys(EN).sort((a, b) => b.length - a.length).map(escapeRegExp).join('|'), 'g');

  function literal(value) {
    return String(value).replace(matcher, key => EN[key]);
  }

  function text(key) {
    const s = String(key);
    return own(EN, s) ? EN[s] : literal(s);
  }

  // Translate static fragments only. Interpolated values can contain user input.
  function ui(strings, ...values) {
    let output = '';
    for (let i = 0; i < strings.length; i++) {
      output += literal(strings[i]);
      if (i < values.length) output += String(values[i]);
    }
    return output;
  }

  function message(value) {
    const s = String(value ?? '');
    return own(EN, s) ? EN[s] : s;
  }

  const SUFFIX = {
    '缺少产品/批次编号。': ' is missing a product/batch ID.',
    '缺少产品名称。': ' is missing a product name.',
    '缺少完工产量计量单位。': ' is missing a completed-quantity unit.',
    '缺少成本中心/车间。': ' is missing a cost centre/workshop.',
    '请选择在产品核算方式。': ': select a WIP costing method.',
    '的产品编号未在产品清单中找到。': ': the product ID is not in the product list.',
    '缺少材料名称。': ' is missing a material name.',
    '缺少材料计量单位。': ' is missing a material unit.',
    '：退料量 + 异常耗用量不能超过领用量。':
      ': returns plus abnormal usage cannot exceed the issued quantity.',
    '缺少工序/岗位名称。': ' is missing a process/role name.',
    '缺少费用项目名称。': ' is missing a cost-item name.',
    '费用类型应为直接燃料动力或其他直接费用。': ': choose direct fuel/power or other direct costs.',
    '缺少费用池名称。': ' is missing a cost-pool name.',
    '类型必须为固定或变动。': ': the cost behaviour must be fixed or variable.',
    '分摊依据不支持。': ': the allocation basis is unsupported.',
    '缺少成本中心。': ' is missing a cost centre.',
    '未找到所属成本中心的产品；检查费用池与产品的车间名称是否一致。':
      ': no products were found in this cost centre. Check that the pool and product workshop names match.',
    '：受益产品的分配动因合计为0，不能将费用随意平均分摊。':
      ': the total allocation driver is zero. Costs cannot be allocated equally without a basis.'
  };

  function suffix(s) {
    if (own(SUFFIX, s)) return SUFFIX[s];
    const m = s.match(
      /^([\s\S]*?)必须是(非负|至少 ([^，]+))的有限数字(?:，且不超过 ([^。]+))?。$/);
    if (m) {
      const condition =
        m[2] === '非负' ? 'a finite non-negative number' : 'a finite number of at least ' + m[3];
      return ' ' + text(m[1]) + ' must be ' + condition + (m[4] ? ', no greater than ' + m[4] : '') +
        '.';
    }
    return ' ' + text(s);
  }

  const NUM = '([-+0-9.eE]+)';
  const traceFixed =
    new RegExp('^([\\s\\S]*)：固定费用 ' + NUM + ' ÷ max\\(实际作业量 ' + NUM + ', 正常作业量 ' +
      NUM + '\\) = 单位分配率 ' + NUM + '；分配金额 ' + NUM + '，未分配 ' + NUM + '。$');
  const traceVariable = new RegExp('^([\\s\\S]*)：变动费用 ' + NUM + ' ÷ 实际作业量 ' + NUM +
    ' = 单位分配率 ' + NUM + '；分配金额 ' + NUM + '，未分配 ' + NUM + '。$');
  const traceEquivalent = new RegExp('^([\\s\\S]*)：加权平均约当产量（材料 ' + NUM + '，加工 ' + NUM +
    '）；材料约当单位成本 ' + NUM + '、加工约当单位成本 ' + NUM + '；完工成本 ' + NUM +
    '，期末在产品 ' + NUM + '。$');
  const traceFinished =
    new RegExp('^([\\s\\S]*)：完工成本 = 期初在产品 ' + NUM + ' \\+ 本期直接材料 ' + NUM +
      ' \\+ 直接人工 ' + NUM + ' \\+ 其他直接费用 ' + NUM + ' \\+ 分配制造费用 ' + NUM +
      ' - 期末在产品 ' + NUM + ' = ' + NUM + '；单位完工成本 ' + NUM + ' 元/([\\s\\S]*)。$');

  function engineMessage(value, state) {
    const s = String(value);
    if (own(EN, s)) return EN[s];
    let m;
    if ((m = s.match(/^第 (\d+) 个产品([\s\S]+)$/))) return 'Product ' + m[1] + suffix(m[2]);
    if ((m = s.match(/^(材料|人工|直接费用)第 (\d+) 行([\s\S]+)$/)))
      return text(m[1]) + ' row ' + m[2] + suffix(m[3]);
    if ((m = s.match(/^制造费用池第 (\d+) 行（([\s\S]*)）([\s\S]+)$/))) {
      const name = state?.pools?.[Number(m[1]) - 1]?.name ? m[2] : text('未命名');
      return 'Overhead pool row ' + m[1] + ' (' + name + ')' + suffix(m[3]);
    }
    if ((m = s.match(/^产品\/批次编号重复：([\s\S]*)。$/)))
      return 'Duplicate product/batch ID: ' + m[1] + '.';
    if ((m = s.match(
           /^请确认「([\s\S]*)」的全部材料领用、退料、异常耗用已录入。$/)))
      return 'Confirm that all material issues, returns and abnormal usage for “' + m[1] +
        '” have been entered.';
    if ((m = s.match(/^请确认「([\s\S]*)」的直接人工工时与人工费已录入。$/)))
      return 'Confirm that direct labour hours and costs for “' + m[1] + '” have been entered.';
    if ((m = s.match(
           /^请填写「([\s\S]*)」的期初与期末在产品金额（没有填0）。$/)))
      return 'Enter opening and closing WIP costs for “' + m[1] + '” (enter zero when none apply).';
    if ((m = s.match(/^请填写「([\s\S]*)」的([\s\S]*)（没有填0）。$/)))
      return 'Enter ' + text(m[2]) + ' for “' + m[1] + '” (enter zero when none applies).';
    if ((m = s.match(/^「([\s\S]*)」需要填写([\s\S]*)，用于分摊「([\s\S]*)」。$/))) {
      const custom = state?.pools?.some(p => p.name === m[3] && p.driver === 'custom');
      return 'Enter ' + (custom ? m[2] : text(m[2])) + ' for “' + m[1] + '” to allocate “' + m[3] +
        '”.';
    }
    if (
      (m = s.match(
         /^「([\s\S]*)」属于固定费用，请填写与分摊依据同单位的正常产能\/正常作业量。$/)))
      return '“' + m[1] +
        '” is a fixed-cost pool. Enter normal capacity/activity in the same units as its allocation basis.';
    if ((m = s.match(
           /^「([\s\S]*)」期末在产品金额超过本期可归集成本（([\s\S]*)）。$/)))
      return 'Closing WIP for “' + m[1] + '” exceeds the available production cost (' + m[2] + ').';
    if (
      (m = s.match(
         /^「([\s\S]*)」的期末在产品成本采用人工填报，需另外保留可靠的计量与凭据。$/)))
      return 'Closing WIP for “' + m[1] +
        '” is manually entered. Retain reliable measurements and supporting records.';
    if ((m = s.match(/^「([\s\S]*)」约当产量必须大于0。$/)))
      return 'Equivalent units for “' + m[1] + '” must be greater than zero.';
    if ((m = s.match(/^「([\s\S]*)」计算的完工成本为负，请核对。$/)))
      return 'The calculated finished cost for “' + m[1] + '” is negative. Review the inputs.';
    if ((m = s.match(/^成本勾稽校验不平衡，请排查数据：差额 ([\s\S]*)$/)))
      return 'Production-cost reconciliation is out of balance. Review the data; difference: ' + m[1];
    if ((m = s.match(/^制造费用池分配与未分配金额不平衡：差额 ([\s\S]*)$/)))
      return 'Allocated and unallocated overheads do not balance; difference: ' + m[1];

    if ((m = s.match(traceFixed)))
      return m[1] + ': fixed cost ' + m[2] + ' ÷ max(actual activity ' + m[3] + ', normal activity ' +
        m[4] + ') = allocation rate ' + m[5] + '; allocated ' + m[6] + ', unallocated ' + m[7] + '.';
    if ((m = s.match(traceVariable)))
      return m[1] + ': variable cost ' + m[2] + ' ÷ actual activity ' + m[3] + ' = allocation rate ' +
        m[4] + '; allocated ' + m[5] + ', unallocated ' + m[6] + '.';
    if ((m = s.match(traceEquivalent)))
      return m[1] + ': weighted-average equivalent units (materials ' + m[2] + ', conversion ' +
        m[3] + '); material cost per equivalent unit ' + m[4] +
        ', conversion cost per equivalent unit ' + m[5] + '; finished cost ' + m[6] +
        ', closing WIP ' + m[7] + '.';
    if ((m = s.match(traceFinished)))
      return m[1] + ': finished cost = opening WIP ' + m[2] + ' + current direct materials ' + m[3] +
        ' + direct labour ' + m[4] + ' + other direct costs ' + m[5] + ' + allocated overheads ' +
        m[6] + ' - closing WIP ' + m[7] + ' = ' + m[8] + '; finished unit cost ' + m[9] + ' CNY/' +
        m[10] + '.';

    // Unknown engine text is preserved, rather than rewriting any user field.
    return s;
  }

  // Keep the numeric report and ledgers intact while translating messages for display.
  function engineResult(result, state) {
    return {
      ...result,
      errors: result.errors.map(s => engineMessage(s, state)),
      warnings: result.warnings.map(s => engineMessage(s, state)),
      traces: (result.traces || []).map(s => engineMessage(s, state)),
      questions: result.questions.map(q => ({ ...q, text: engineMessage(q.text, state) }))
    };
  }

  function updateValidity(input) {
    input.setCustomValidity('');
    const validity = input.validity;
    if (validity.valueMissing) {
      input.setCustomValidity('Complete this field.');
    } else if (validity.patternMismatch) {
      input.setCustomValidity(
        'Use 3–32 English letters, digits or . _ -, starting with a letter or digit.');
    } else if (validity.tooShort) {
      input.setCustomValidity('Use at least ' + input.minLength + ' characters.');
    } else if (validity.tooLong) {
      input.setCustomValidity('Use no more than ' + input.maxLength + ' characters.');
    }
  }

  function bindAccountValidation() {
    for (const input of root.document.querySelectorAll('#accountForm input,#passwordForm input')) {
      const update = () => updateValidity(input);
      input.addEventListener('input', update);
      input.addEventListener('invalid', update);
      update();
    }
  }

  if (root.document?.readyState === 'loading') {
    root.document.addEventListener('DOMContentLoaded', bindAccountValidation, { once: true });
  } else if (root.document) {
    bindAccountValidation();
  }

  return Object.freeze({ text, ui, message, engineMessage, engineResult });
});
