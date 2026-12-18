# 数据事务重试

[English](transaction-retry.md) · [简体中文](transaction-retry.zh-CN.md)

`GET /api/data` 和 `POST /api/data` 最多执行两次数据库操作。只有确认 MySQL 已回滚整个事务，才允许重试一次。此规则不适用于会话和身份验证接口，也不会重放外部服务调用或会话操作。

## 可重试的错误

[`ReplicatedTransaction`](../backend/src/com/ucost/ReplicatedTransaction.java) 根据数据库模式筛选错误并记录失败阶段。[`ProvenRollback`](../backend/src/com/ucost/ProvenRollback.java) 精确匹配错误码和 SQLState。若有链式异常或被抑制的异常，则不重试。

| MySQL 错误码 | SQLState | 模式 | 必要条件 |
| --- | --- | --- | --- |
| `1213` | `40001` | 单库或复制 | 底层执行 SQL 或提交事务时发生 |
| `3101` | `40000` | 复制 | 底层执行 SQL 或提交事务时发生 |
| `1180` | `HY000` | 复制 | 在 `PHYSICAL_COMMIT` 阶段发生，完整消息与 [`Commit149Evidence`](../backend/src/com/ucost/Commit149Evidence.java) 定义的引擎错误 149 死锁消息完全一致 |

普通的 `1180` 错误、SQLState `08007`、网络故障、连接关闭结果不明、权限校验失败或提交后确认失败，均不会触发重试。确认失败时事务可能已提交，必须保留原待处理操作，并在现有保护机制下查询结果。`UNKNOWN` 表示无法确定操作是否执行。

## 重试条件

首次尝试必须完成回滚并关闭连接，且清理过程未发生异常。检查重试条件时，HTTP 响应尚未提交，且经过的时间必须小于 5 秒。该时限只约束重试的启动时间。两次尝试仍受 JDBC 和网络超时设置约束。

每次尝试都要获取连接和新的许可，检查数据库结构及全局保护条件，重新校验原会话的版本和代次。用户身份、操作 ID、请求内容、摘要和预期修订号保持不变。若其他写入已推进修订号，服务器返回冲突，保留对方的修改。

## 响应与诊断

- 已确认回滚且无法继续重试时，若响应尚未提交，[`ApiServlet`](../backend/src/com/ucost/ApiServlet.java) 返回 HTTP 503，包含 `code=TRANSACTION_ROLLED_BACK`、`operationState=ROLLED_BACK` 和原始 `operationId`。操作已执行并回滚，因此不能标记为 `NOT_STARTED`。
- 结果不明时沿用通用失败响应。浏览器收到 HTTP 503 后保留原待保存操作。修订号冲突或同一操作 ID 的请求内容发生变化时，返回 HTTP 409。
- 每次尝试都会重置诊断阶段。故障诊断记录异常类、规范化的 5 位 SQLState、整数错误码和阶段。日志不包含 SQL、异常消息、请求内容、账户标识符、密钥或凭据。

符合条件的重试可产生以下日志。

```text
UCost transaction retry: sqlState=40000 vendorCode=3101 stage=PHYSICAL_COMMIT attempt=1
```

## 验证记录

运维人员独立确认，最初的公网故障与 `3101/40000` 及本地组复制认证回滚有关。数据已另行核对。本地测试覆盖实现逻辑。生产环境的并发、操作内容、对端一致性、资源与故障检查以部署记录为准。

2026-11-13，隔离的双节点环境使用 MySQL 26.10 和 Connector/J 26.10 复现了上述提交错误。一个写入方获得双节点确认，另一个收到该错误后成功回滚并关闭连接。两个进程停止且双向 GTID 屏障完成后，两个节点均保留成功方的完整数据和回执，均无失败方的记录。此前结果不明的生产探测保留原状态，未重放或重新归类。
