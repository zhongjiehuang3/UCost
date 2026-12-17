# UCost 制造业成本核算

[English](README.md) · [简体中文](README.zh-CN.md)

项目软件包于 1 十二月 2026 组装完成。UCost 是英文产品名称。U 来自中国原创品牌 Youcheng。开发代号为 CostPilot AI。

## 项目目的

UCost 提供了一个原型和工具，用于收集、分类、分配和分析制造成本。它是围绕来自Kingdee ERP、 Excel 分类账和手动记账的数据设计的。

## 包装内容

- `01_Program_and_Source` 包含原始离线 Manufacturing V2 原型、其源代码和 CSV 样本。
- `02_Data_Collection_and_Templates` 包含数据收集和导出指南以及用于 Kingdee 的 V 3 工具包和手动 Excel 分类账。
- `03_Interface_Previews` 包含演示和界面截图。
- `04_Brand_and_Icons` 包含透明图标和品牌概念图像。网站使用的 512 px 图标 `ucost-web/ucost-icon.png`.
- `05_Project_Documentation` 包含此指南。
- `ucost-web` 包含维护的网站、后端、测试和部署包。

存档的原型、工作簿和图像保留了其原始内容，包括存在的中文文本。

## 如何使用包

1. 摘录 [制造业V 2 档案](../01_Program_and_Source/CostPilot_Manufacturing_V2_Source_and_CSV_Samples.zip) 并在浏览器中打开其离线 HTML 文件。该档案还包含原型的源代码、样本和文档。
2. 打开 [Kingdee 和手册 Excel 工具包](../02_Data_Collection_and_Templates/CostPilot_Manufacturing_Kingdee_and_Manual_Excel_Toolkit_V3.xlsx) 从公司的ERP、 Excel 分类账或手动记录中收集成本数据。
3. 网站维护中，请按照以下步骤操作: [网页应用程序](../ucost-web/README.zh-CN.md). 服务器重建和操作说明在本地 OneDrive 文件夹下 `Linux_Server_*/README.md`.
4. 使用虚构或去身份识别的数据验证计算。在编制正式财务报表之前确认成本计算规则。

## 产品范围

该软件包包含一个原型和工作工具，用于制造成本会计。任意 Excel 文件的自动识别，实时 Kingdee ERP 集成，完整的多阶段成本转移，财务关闭和审计可追溯性需要进一步开发或与真实公司验证。样本数据仅供示例使用。AI 聊天和云端点的可用性取决于部署。

## 数据处理

在处理客户信息之前获得适当的授权。首选由公司批准的本地或受控环境。限制对薪资、客户和供应商数据的访问，仅收集必要的字段。在将真实公司账户或凭证上传到外部云服务之前获得授权。
