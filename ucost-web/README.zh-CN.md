# UCost 網頁應用程式

[English](README.md) · [简体中文](README.zh-CN.md)

这是维护中的 UCost 网页应用程序。它在浏览器中计算制造成本。Tomcat 和一个单独的 MySQL 数据库提供帐户和云存储。

- `index.html`, `app.js`, `engine.js` 以及 `style.css` 提供接口和成本计算引擎。
- `backend/` 包含服务器代码和数据库模式。完整备份和还原使用所审查的单个数据库工具。
- `tests/` 以及 `test_engine.js` 涵盖成本计算逻辑、账户和界面。
- `scripts/build.sh` 生成部署包 `target/ucost.war`.
- 当前部署、备份和恢复说明位于本地 OneDrive 文件夹下 `Linux_Server_*/README.md`.

界面、新工作区默认设置和捆绑演示使用英语。现有名称、单位和其他输入的数据显示为已保存。前端还将成本计算引擎和服务器的消息转换为显示信息。

该 [原始 CostPilot 制造档案](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) 包括 v 0.2 离线原型。开放 `index.html` 在浏览器中使用本地维护的界面。登录、云保存和 cookie 管理需要运行后端。

重新构建和重新部署 WAR 以实现源更改。分别验证本地源和部署的应用程序。

## 构建和核实

运行 `sh scripts/build.sh` 使用 JDK 21 或更高版本，Maven 3.9 和 Node.js。构建目标是 Java 21，引脚依赖关系和插件版本，并生成固定路径 `target/ucost.war`. 集合 `UCOST_NODE` 以及 `UCOST_MAVEN` 选择可执行文件和 `JAVA_HOME` 选择 JDK。

默认测试使用隔离的进程中数据库和模拟的浏览器环境。使用专用隔离部署进行云测试。

## 部署配置

使用 `backend/database.properties.example` 作为配置模板。当前的私有服务器配置存储在 `/var/lib/codex-validation/app-config/ucost.properties`. 集合 `url` 应用程序的数据源， `public.origins` 到一个由逗号分隔的确切 HTTPS 源的列表，并且 `server.id` 将其分配给部署的服务器的分配号码。当服务器无法确认其号码时，接口会显示服务器不可用。无会话公众 `GET /api/server` endpoint 仅返回服务器号码并禁用缓存。

## 架构、兼容性和操作身份

该构建使用 Java 21， Jakarta Servlet 6.1 基于 Tomcat 11 和 MySQL 连接器/J 26.10.0。构建脚本将前端测试结果打印到终端。Java测试报告 `target/surefire-reports/`.

两个应用服务器使用服务器 2 上的相同的生产 MySQL 数据库。Server 1 通过受限 SSH 隧道连接，JDBC 验证 TLS 身份。每个入口点都转发到自己的本地应用程序。Tomcat 复制仅覆盖会话。在数据库中断期间，数据库读取和写入无法通过服务器进行，本地浏览器计算仍然可用。

结合 `identity_shard`, `id` 以及 `generation` 用户的个人信息密码更改通过撤销旧会话 `session_version`. 快照 `revision` 防止并发覆盖。分配器可以在检查引用并分配新一代后重用空闲的数字用户 ID。现有数据保留其标识符。保存带有一个 UUID `operationId`. 快照、请求摘要和结果提交在共享的保护下，在同一个 InnoDB 事务中进行。重试必须使用原始 ID 和内容。服务器拒绝冲突内容。如果响应不确定，请使用原始 ID 查询结果。写入在单个数据库中是持久的。

每个应用程序 JVM 都有一个连接池，其上限为四个连接，并且有一个准备好的语句缓存，其上限为 64 项。繁忙的应用程序可能会快速拒绝请求，响应时间随负载而变化。浏览器存储操作元数据以调节密码更改。密码作为请求的一部分发送。如果丢失响应，请在重新登录之前检查原始操作记录。当前操作程序位于本地 OneDrive 文件夹下 `Linux_Server_*/README.md`. 单个数据库备份和孤立还原工具位于 Sumbrim 项目的 `ops/single-database` 目录。

## 升级现有数据库

备份数据库并暂停 UCost 写入。运行 `sh scripts/build.sh` 从 `ucost-web/` 生成一个新的应用程序 `target/ucost/`. 迁移命令需要具有 DDL 权限的私有配置。

```sh
java -cp 'target/ucost/WEB-INF/classes:target/ucost/WEB-INF/lib/*' com.ucost.SchemaMigration /path/to/private-migration.properties
```

迁移填充用户代和快照所有者，并创建 `ucost_operations`. 它可以在同一个数据库中重新运行，并保留现有的代码。迁移后部署新的 WAR 并重新登录。

应用程序在启动时验证该架构。数据库端点返回 HTTP 503，而 MySQL 不可用或缺少所需的身份或操作表。经过身份验证的私有恢复探针会串行重试只读验证，并在成功后重新打开端点。无效配置或损坏的驱动程序会阻止初始化。备份和恢复与业务数据库的操作收据，以便重试可以调节。

## 并发事务回滚恢复

数据读取和保存保留原始请求身份，并可能重试一次已明确证明的整个数据库回滚。未知或提交后的结果永远不会自动重试。使用原始操作 ID 调节不确定的提交。

## 产品代码重用和保留的详细信息

请参阅 [安全产品协会](docs/product-links.zh-CN.md) 导入旧工作区或回滚此版本之前。产品代码仍然可以编辑; 稳定的引用防止删除的产品的详细信息行附加到具有相同代码的不同产品。在刷新旧选项卡之前导出未保存的数据。
