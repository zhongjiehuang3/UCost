# UCost 用户 ID 复用

[English](user-id-reuse.md) · [简体中文](user-id-reuse.zh-CN.md)

用户 ID 复用默认关闭。只有经过审核的单库部署才能在受保护的运行配置中设置 `db.userIdReuse.enabled=true`。[`ServerConfiguration`](../backend/src/com/ucost/ServerConfiguration.java) 会拒绝在其他部署模式下启用此设置。

复用仅适用于空闲的数字用户 ID。现有记录保留原 ID，MySQL 的 `AUTO_INCREMENT`、产品和批次代码以及操作 UUID 均保持不变。UCost 不提供删除账户的接口。

## 注册时如何分配 ID

1. [`ReplicatedTransaction`](../backend/src/com/ucost/ReplicatedTransaction.java) 在注册事务中更新共享保护记录。当前线程必须通过同一连接持有该单库事务的写入保护。
2. [`UserIdAllocator`](../backend/src/com/ucost/UserIdAllocator.java) 检查当前数据库账户可见的、指向 `users` 的外键，以及 `generation` 上的单列唯一索引。
3. 分配器从 Java `long` 的正整数范围内，选出未在 `users.id`、`snapshots.user_id` 和 `ucost_operations.user_id` 中出现的最小值。即使写入时曾关闭外键检查，只要子表仍引用某个 ID，该 ID 就不能复用。
4. [`AtomicAccountService`](../backend/src/com/ucost/AtomicAccountService.java) 写入选定的 ID，并使用新的 UUID 作为账户的代次标识 `generation`。原有身份校验、修订号检查、操作 UUID 和账户操作回执继续有效。

## 启用前的检查

应用只能读取数据库账户有权查看的元数据。启用或部署复用功能前，管理员必须独立审查**所有数据库模式**。相关数据定义语句（DDL）发生变更后，需重新审查。

- 确认指向 `ucost_app.users(id)` 的外键仅来自 `ucost_app.snapshots(user_id)` 和 `ucost_app.ucost_operations(user_id)`，并限制对被引用记录的删除和更新。
- 核实 `generation` 的唯一索引、数据库账户权限和数据库结构迁移的管控措施。
- 确认没有外部写入方绕过事务保护，并核实备份与恢复过程受到保护。

任何一项未核实或元数据不符时，保持复用功能关闭。

## 验证范围

[集成测试](../backend/test/com/ucost/UserIdReuseIntegrationTest.java)、[分配器测试](../backend/test/com/ucost/UserIdAllocatorTest.java)和[元数据测试](../backend/test/com/ucost/UserIdMetadataSafetyTest.java)使用 H2、合成 SQL 和模拟的 JDBC 元数据。测试覆盖事务保护的归属、空闲 ID、子表引用、并发连接、回滚、提交结果不明时的重放、过期会话和旧登录请求、历史回执保留及异常元数据的拒绝。

这些测试无法证明生产 MySQL 上的行为或多个 JVM 之间的协调结果。在生产环境启用前，需另行授权并在隔离环境中使用 Connector/J 26.10 运行 MySQL 集成测试和独立 JVM 并发测试。测试应包括数字 ID 已被复用、旧会话仍指向上一代账户的场景（ABA）。结果不明时保留原操作 ID，并用它查询结果。
