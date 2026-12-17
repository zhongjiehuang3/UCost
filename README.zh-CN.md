# UCost

[English](README.md) · [简体中文](README.zh-CN.md)

UCost 是制造业成本核算工作区。当前维护的网页应用、测试与部署说明都在 `ucost-web/`。构建产物为 `ucost-web/target/ucost.war`。

在项目根目录运行 `sh ucost-web/scripts/build.sh`，核验成本计算公式、前端和 Java 后端并构建 WAR。需要 Java 21、Maven 和 Node.js。可用 `UCOST_MAVEN` 和 `UCOST_NODE` 指定可执行文件。

[网页应用说明](ucost-web/README.zh-CN.md)介绍构建选项、数据库结构、身份字段和升级步骤。云服务器的当前状态记录在本机 OneDrive 的 `Linux_Server_*/README.md` 中。

[项目资料说明](05_Project_Documentation/README.zh-CN.md)介绍制造数据模板、V2 离线原型、预览图和品牌资源。线上连接配置与凭据在项目目录外管理。

## 标识符复用

[标识符复用规则](docs/identifier-reuse.zh-CN.md)说明哪些数字编号可以安全复用、事务与代次要求，以及哪些标识符不得回收。

## 产品代码复用与明细保留

导入旧工作区或回退版本前，请先阅读[产品关联规则](ucost-web/docs/product-links.zh-CN.md)。产品代码仍可编辑。稳定引用能防止已删除产品的明细被关联到后来使用同一代码的其他产品。刷新旧标签页前请先导出尚未保存的数据。
