# UCost 网页应用

[English](README.md) · [简体中文](README.zh-CN.md)

UCost 在浏览器中计算制造成本。Tomcat 和 MySQL 提供账户及云端保存功能。界面、新建工作区和示例默认使用英文。切换语言时，前端翻译引擎和服务器返回的消息，并保留用户输入的名称、单位和数据。

## 目录与本地使用

- `index.html`、`app.js`、`engine.js` 和 `style.css` 提供界面及成本计算引擎。
- `backend/src/` 包含服务端代码，`backend/test/` 包含 Maven 运行的 Java 测试。
- `test_engine.js` 和 `test_*.cjs` 检查计算公式及前端行为。`tests/` 提供独立的浏览器、接口和会话检查。
- 当前部署、备份和恢复说明保存在本机 OneDrive 的 `Linux_Server_*/README.md`。完整备份和恢复使用已审核的单库工具。

在浏览器中打开 [`index.html`](index.html) 即可使用本地界面。登录、云端保存和 Cookie 管理需要运行后端。[原始 CostPilot 制造资料包](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) 保留了 v0.2 离线原型。

## 构建与验证

使用 JDK 21 或更高版本、Maven 3.9 和 Node.js，在 `ucost-web/` 中执行 `sh scripts/build.sh`。构建目标为 Java 21，依赖和插件版本由 [`pom.xml`](pom.xml) 指定。可使用 `JAVA_HOME`、`UCOST_MAVEN` 和 `UCOST_NODE` 选择工具。

默认测试使用隔离的内存数据库和模拟浏览器。云端测试需要独立的测试环境。发布源码改动时需重新构建并部署 `target/ucost.war`，本地与部署后的应用应分别验证。

## 部署配置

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

- **用户**由 `identity_shard`、`id` 和 `generation` 共同标识。分配器检查引用并分配新一代标识后，可以复用空闲的数字 ID。现有数据保留原标识。
- **会话**通过 `session_version` 在密码变更后失效。密码随请求发送，浏览器保存操作元数据以便核对结果。若响应丢失，重新登录前先查询原操作记录。
- **保存**使用 UUID 作为 `operationId`，通过快照的 `revision` 防止并发覆盖。快照、请求摘要和结果在同一保护机制下由一个 InnoDB 事务提交到单库。重试时必须沿用原始 ID 和内容。服务器会拒绝同一 ID 下不同的内容。若提交结果不明，使用原始 ID 查询结果。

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
