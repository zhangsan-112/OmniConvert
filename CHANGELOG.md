# Changelog

## [1.0.0] - 2026-12-03

### ✨ Features
- 实现基于 `DocumentIR` 与 `FontFallbackManager` 的本地离线文档双向转换引擎（Word ↔ PDF、图片 ↔ PDF、文本/Markdown → PDF、合并/拆分 PDF）。
- 新增全链路导出文件重命名支持：转换前可选自定义文件名、结果卡片重命名、历史记录弹窗重命名、多页 PNG 批量重命名，以及系统 `Download/OmniConvert` 同步导出。
- 内置 `OutputFileNameUtils` 文件名清洗、冲突防覆盖序号与多页展示前缀提取。

### 🐛 Fixes
- 修复 Android 15/16 系统上 OpenPDF 1.3.43 解析 `NotoSansCJK-Regular.ttc` 的 `CFF2` 表报错问题，通过 PDF 写入探针与多字体回退保障中文及生僻字稳定渲染。
- 补充荣耀 MagicOS / Android OEM 纯 TrueType 中文字体（`HONORSansVFCN.ttf`、`DroidSansChinese.ttf`）回退支持。
- 隔离工作台自定义文件名输入框状态重组，并修复高分屏窄宽度设备上 Compose `LazyColumn` UI 测试滚动定位问题。
