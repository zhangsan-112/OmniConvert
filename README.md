# OmniConvert

高还原度 Android 本地离线文档转换引擎（Kotlin + Jetpack Compose + Material 3）。无需联网上传文档，全部解析、排版、渲染与合并均在设备端本地完成。

## 安装包（APK）

- **仓库内直接获取**：[apk/OmniConvert-v1.0.0-debug.apk](./apk/OmniConvert-v1.0.0-debug.apk)
- **GitHub Releases**：前往本仓库 [Releases (`v1.0.0`)](../../releases) 下载签名可安装的 APK（Debug 签名，支持 Android 8.0 / API 26 及以上设备，实机已在 Android 15 模拟器与荣耀 Android 16 真机验证）。

---

## 核心功能

- **Word 转 PDF（`.docx → .pdf`）**
  - 二阶段引擎：Apache POI `5.2.5` + Aalto XML 解析 `.docx` 为 `DocumentIR`（保留页宽/页高、twips→pt 页边距、对齐方式、首行缩进、列宽权重与图像尺寸）；OpenPDF `1.3.43` 按字号 `1.35f` 行距排版，并在绘表/绘图标注前检查剩余页高防跨页截断。
- **PDF 转 Word（`.pdf → .docx`）**
  - 基于 PDFBox-Android `2.0.27.0` 坐标提取，按视觉基线、行间距与标点智能合并碎片断行，支持过滤页眉/页脚孤立页码并重组为自然段写入 `XWPFDocument`。
- **图片与 PDF 工具箱**
  - **图片转 PDF**：支持多图排序、留白等比适应 / 撑满宽度、图像质量调整。
  - **PDF 转图片**：使用系统 `PdfRenderer` 高清晰度（144 / 200 / 300 DPI）逐页导出 PNG。
  - **文本 / Markdown 转 PDF**：多字体回退渲染（支持生僻字与特殊符号）。
  - **合并 / 拆分 PDF**：无损顺序合并多份 PDF，或按页码范围表达式（如 `1-3, 5, 8`）提取新 PDF。
- **多字体回退引擎（`FontFallbackManager`）**
  - 优先尝试系统 CJK 字体、OEM 无衬线中文字体（含荣耀 `HONORSansVFCN.ttf` / `DroidSansChinese.ttf`）及衬线回退（`NotoSerifCJK-Regular.ttc`），通过内存 PDF 写入探针自动剔除 Android 15/16 中不被 OpenPDF 1.3.43 兼容的 `CFF2` 字体表，并对生僻字与特殊符号执行逐字符回退。
- **全链路导出文件重命名**
  - **转换前**：支持可选自定义导出文件名（自动锁定目标扩展名、清洗非法路径字符、防重名冲突追加序号）。
  - **转换后 & 历史记录**：结果卡片与历史列表均支持即时重命名底层导出文件并刷新 `FileProvider` URI 与历史持久化，`打开`（如 WPS 预览）、`分享`、`存下载`（`Download/OmniConvert`）均同步使用新文件名；支持多页 PNG 批量重命名与批量保存。

---

## 技术栈与构建要求

- **语言 / UI**：Kotlin `2.1.0`、Jetpack Compose（BOM `2025.12.01`）、Material 3、Navigation Compose `2.8.5`
- **构建工具**：AGP `8.7.3`、Gradle `8.10.2`、Java / Kotlin Target `17`、`minSdk = 26`、`compileSdk = 35`、`targetSdk = 35`
- **核心依赖**：`poi` / `poi-ooxml` `5.2.5`、`aalto-xml` `1.3.2`、`openpdf` `1.3.43`、`androidawt` `1.0.4`、`pdfbox-android` `2.0.27.0`、`coil-compose` `2.7.0`

### 本地编译与测试

请在 `local.properties` 配置本机 Android SDK 路径（如 `sdk.dir=E\:\\Android\\Sdk`），然后在项目根目录执行：

```bash
# 运行 JVM 单元测试并构建 Debug APK
./gradlew testDebugUnitTest assembleDebug

# 连接 Android 真机或模拟器后运行端到端 UI 与引擎测试
./gradlew connectedDebugAndroidTest
```
