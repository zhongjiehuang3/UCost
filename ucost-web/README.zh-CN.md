# UCost 网页应用

[English](README.md) · [简体中文](README.zh-CN.md)

UCost 在浏览器中计算制造成本。Tomcat 和 MySQL 提供账户及云端保存功能。

## 目录与本地使用

在浏览器中打开 [`index.html`](index.html)，无需登录即可在本机核算。点击 **Load demo data** 会用示例替换当前工作区，请先导出尚未保存的数据。登录、云端保存和 Cookie 管理需要运行后端。

界面、新建工作区和示例默认使用英文。前端翻译核算引擎和服务器返回的消息，保留用户输入的名称、单位和数值。

- [`app.js`](app.js) 负责录入、页面切换、报表和文件导入导出。[`style.css`](style.css) 定义页面布局。
- [`engine.js`](engine.js) 校验工作区并计算成本。[`i18n.js`](i18n.js) 翻译显示文本。[`product-links.js`](product-links.js) 在产品代码变更时保留明细关联。
- [`backend/src/`](backend/src/) 包含服务端代码。[`backend/schema.sql`](backend/schema.sql) 定义数据库结构。
- [`test_engine.js`](test_engine.js) 和 `test_*.cjs` 检查核算引擎及前端行为。Maven 运行 [`backend/test/`](backend/test/) 下的 Java 测试。[`tests/`](tests/) 提供独立的浏览器、接口和会话检查。
- [原始 CostPilot 制造资料包](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) 保留了 v0.2 离线原型。

## 成本计算与勾稽

金额以人民币元填报，数量按各产品或材料的计量单位填报。已知为零时请明确填写 `0`。导出结果前，先补齐必填项、确认各台账并处理校验错误。

| 项目 | 计算方法 |
| --- | --- |
| 直接材料 | 每行按 `（领用量 − 退料量 − 异常耗用量）× 材料单价` 计算。异常耗用按相同单价单列。 |
| 直接人工和其他直接费用 | 人工费按工时乘以每小时人工成本计算。可直接归属的动力及其他费用按录入金额归集。 |
| 制造费用 | 非零费用池按受益产品的动因分摊。变动费用的分母为实际动因合计，固定费用的分母为同一单位下实际动因合计与正常产能中的较大值。费用池金额除以分母得到分配率，再乘以各产品的动因值。没有受益产品或动因合计为零时无法分摊。 |
| 在产品 | 手工填报时直接使用期初和期末金额。加权平均约当产量法分别计算材料和加工的单位成本，分子为该项期初成本加本期成本，分母为完工数量加该项期末约当量。加工成本包括人工、其他直接费用和已分配制造费用。 |

期末约当量等于期末在产品数量乘以该项完工百分比。材料和加工的期末约当量分别乘以对应的约当单位成本，两项相加即为期末在产品成本。

例如，某固定费用池为 900 元，正常产能为 100 小时，实际使用 60 小时。分配率为每小时 9 元，分配给产品 540 元，其余 360 元单列。若期末有 20 件在产品，材料完工程度为 100%，加工完工程度为 40%，则材料和加工的分母分别在完工数量上加 20 件和 8 件。

引擎在显示舍入前核对以下两式。每项差额的绝对值不得超过 `1e-6 × max(1, 等式左侧总额)`。

- 期初在产品成本 + 直接材料 + 直接人工 + 其他直接费用 + 已分配制造费用 = 期末在产品成本 + 完工成本。
- 制造费用池总额 = 已分配额 + 未分配额。

## 构建与验证

使用 JDK 21 或更高版本、Maven 3.9 和 Node.js，在 `ucost-web/` 中执行 `sh scripts/build.sh`。构建目标为 Java 21，依赖和插件版本由 [`pom.xml`](pom.xml) 指定。可使用 `JAVA_HOME`、`UCOST_MAVEN` 和 `UCOST_NODE` 选择工具。

使用默认工具时，也可以按 [`scripts/build.sh`](scripts/build.sh) 的顺序单独运行各项检查。

```sh
node test_engine.js
node --test test_*.cjs
mvn --batch-mode verify
```

默认测试使用隔离的内存数据库和模拟浏览器。云端测试需要独立的测试环境。发布源码改动时需重新构建并部署 `target/ucost.war`，本地与部署后的应用应分别验证。

## 部署配置

当前部署、备份和恢复说明保存在本机 OneDrive 的 `Linux_Server_*/README.md`。完整备份和恢复使用已审核的单库工具。

参考 [`backend/database.properties.example`](backend/database.properties.example) 配置服务。当前私有配置保存在 `/var/lib/codex-validation/app-config/ucost.properties`。

| 配置项 | 用途 |
| --- | --- |
| `url` | 应用连接数据库的 JDBC 地址 |
| `public.origins` | 允许访问的 HTTPS 来源列表，按完整来源匹配，使用逗号分隔 |
| `server.id` | 分配给当前服务器的编号 |

公开接口 `GET /api/server` 无需会话，仅返回服务器编号并禁用缓存。无法确认编号时，界面提示服务器不可用。

## 架构与操作标识

应用使用 Java 21、Tomcat 11、Jakarta Servlet 6.1 和 MySQL Connector/J 26.10.0。构建脚本在终端输出前端测试结果，Java 测试报告保存在 `target/surefire-reports/`。

两台应用服务器共用服务器 2 上的 MySQL 数据库。服务器 1 通过受限的 SSH 隧道连接，JDBC 验证 TLS 身份。每个入口将请求转发给本机应用，Tomcat 仅复制会话。数据库中断时，两个入口都无法读写数据库，浏览器仍可在本地计算。

- **用户**由 `identity_shard`、`id` 和 `generation` 共同标识。可选的[用户 ID 分配器](docs/user-id-reuse.zh-CN.md)在复用空闲数字 ID 前检查引用，并为新账户分配新的代次标识。现有数据保留原标识。
- **会话**通过 `session_version` 在密码变更后失效。密码随请求发送，浏览器保存操作元数据以便核对结果。若响应丢失，重新登录前先查询原操作记录。
- **保存**使用 UUID 作为 `operationId`，通过快照的 `revision` 防止并发覆盖。快照、请求摘要和结果在同一保护机制下由一个 InnoDB 事务提交到单库。若提交结果不明，使用原始 ID 查询结果。重试时必须沿用原始 ID、修订号和内容。服务器会拒绝同一 ID 下不同的内容。

每个应用 JVM 的连接池最多有 4 个连接，预编译语句缓存上限为 64 项。响应时间随负载变化，应用繁忙时可能立即拒绝请求。单库备份和隔离恢复工具位于 Sumbrim 项目的 `ops/single-database/` 目录。

## 升级现有数据库

先备份数据库并暂停 UCost 写入。在 `ucost-web/` 目录执行 `sh scripts/build.sh`，生成展开的应用目录 `target/ucost/`。使用具备 DDL 权限的私有配置执行迁移。

```sh
java -cp 'target/ucost/WEB-INF/classes:target/ucost/WEB-INF/lib/*' com.ucost.SchemaMigration /path/to/private-migration.properties
```

迁移会补齐用户代次和快照所有者，并创建 `ucost_operations` 表。可在同一数据库上重复执行，已有代次保持不变。迁移后部署新 WAR 并重新登录。

应用启动时校验数据库结构。如果 MySQL 不可用，或缺少必要的身份表或操作表，数据库相关接口会返回 HTTP 503。经过身份验证的内部恢复探针会串行重试只读校验，成功后恢复接口。无效配置或驱动故障会阻止初始化。操作回执应与业务数据一同备份和恢复，以便核对重试结果。

## 并发事务回滚恢复

读取和保存数据时保留原始请求身份。只有确认整个事务已回滚，才可能[重试一次](docs/transaction-retry.zh-CN.md)。提交后的异常和结果不明的操作不会自动重试。请使用原始操作 ID 核对结果。

## 产品代码复用与明细保留

导入旧工作区或回滚版本前，请阅读[产品关联规则](docs/product-links.zh-CN.md)。产品代码仍可编辑。稳定的引用可避免将已删除产品的明细关联到复用同一代码的新产品。刷新旧标签页前，请先导出未保存的数据。
