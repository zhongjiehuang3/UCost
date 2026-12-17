# UCost 标识符的重用:当前范围和审计

[English](identifier-reuse.md) · [简体中文](identifier-reuse.zh-CN.md)

## 决定

`users.id` 是唯一一个具有现有受保护重用实现的独立数据库业务整数。来源审计发现 **没有额外的独立数字业务表 ID 适合新分配器**. 不要仅为了扩大回收标识符的数量而引入新的架构迁移、帐户删除端点、额外服务或 UUID 的整数替换。

## 现有用户分配及其边界

观察到的部署设置启用了审查过的用户 ID 重用路径。在该路径中注册需要现有的单数据库原子护卫，获取新的 UUID 生成，验证所审查的架构的可见导出外部密钥和生成唯一性，并扫描占用的用户 ID 以及 `snapshots.user_id` 以及 `ucost_operations.user_id` 选择最低可用正值之前。应用程序必须通过插入和提交来保持事务保护; 错误会将事务倒退。使用旧整数的新账户有一个新的 `generation`; 登录/会话验证和保存操作查找绑定用户和生成。帐户和保存操作 UUID 和存储的结果仍可用于等位和未知结果查询。超时并不是回滚的证明; 在考虑重试之前解析原始操作 ID。

应用程序仅验证其帐户可见的元数据和显式审查的子表。管理员必须验证完整的跨架构 FK 清单和任何非 FK、JSON、导出、备份或外部客户端引用，然后才能更改架构或在另一个安装中启用重用。分配者拒绝未经审查的元数据； 不要禁用检查、重新编号用户、重置 AUTO_INCREMENT 或删除审计/操作结果以释放值。没有公共帐户删除 API; 没有声称用户 ID 可以按需释放。

## 其他识别资料

- `snapshots.user_id` 是拥有用户的主密钥和外部密钥，而不是单独分配的快照 ID。他的 `user_shard` 以及 `user_generation` 确定所有者； `revision` 是比较和设置版本，不得作为实体 ID 进行回收。
- `ucost_operations` 使用用户、生成和操作 UUID 来实现持久的等效性和结果检索。`ucost_auth_operations.operation_id` 是一种身份验证操作 UUID。两者都不是可用的业务整数池。
- `ucost_atomic_guard.id` 以及 `ucost_atomic_config.id` 是单一协议密钥。保护版本和迁移 UUID 是事务/配置状态，而不是要重用的业务 ID。
- 产品/批次 `id` 是 JSON 工作区内用户输入的业务代码，而不是服务器端的数值行分配器。当前的工作空间协议使用一个不可变的 `productRef` 将材料、劳动力和直接成本行连接起来。删除产品保留这些行及其原先的参考; 重新使用其可见代码的新产品不会重新链接它们。重命名保留原始引用和有效关联。现有完整的遗留工作区在内存负载时升级； 孤立或模糊的行需要用户做出明确的选择。新的云写入需要支持的链路协议，而早期的操作收据仍可查询。请参阅 [产品链接迁移和回滚](../ucost-web/docs/product-links.zh-CN.md),包括对已经模糊的历史记录和传统 CSV 导入的限制。

## 证据和界限

运营商报告了六个应用程序架构、 97 基表，并且启用了 UCost 重用设置。触发状态未由此源审计或孤立还原独立确定。应用程序的初始化 `backend/schema.sql` 包含级联声明; 所审查的重用实现需要限制性外键元数据，因此评估实际的迁移后架构，而不是假设初始文件描述了实时数据库。审计期间没有访问服务器，也没有改变数据、部署或故障测试。

相对于 `UCost/ucost-web`: `backend/src/com/ucost/UserIdAllocator.java`, `AtomicAccountService.java`, `ApiServlet.java`, `ReplicatedTransaction.java`, `ServerConfiguration.java`; `backend/schema.sql`, `backend/sql/003_atomic_multi_writer.sql`; `app.js`, `engine.js`, `cloud-operations.js` 以及 `auth-operations.js`. 请查看部署的应用程序和当前操作证据以了解实际运行时状态。
