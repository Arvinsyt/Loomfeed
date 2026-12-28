# Android Compose 富文本 HTML 文章渲染方案调研

> **调研上下文**：对应 GitHub Issue #5，面向 Loomfeed Android 客户端工程基线进行一手权威资料调研。
>
> **工程基线**（取自 `gradle/libs.versions.toml` 与 `app/build.gradle.kts`）：
> - Android Gradle Plugin：`9.5.3`
> - Kotlin：`2.2.10`（纯 Android 应用，非 KMP）
> - Jetpack Compose BOM：`2026.02.01`（映射 `androidx.compose.ui` / `foundation` / `animation` / `runtime` 为 `1.10.4`，`androidx.compose.material3:material3` 为 `1.4.0`，`androidx.compose.material3.adaptive` 为 `1.2.0`）[Compose BOM Mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping)
> - SDK 配置：`minSdk = 24`、`compileSdk = 37`、`targetSdk = 37`、`JavaVersion.VERSION_11`

---

## 1. 执行摘要与推荐结论

综合渲染保真度、Material 3 主题同步、Coil 离线图片缓存复用、安全隔离与当前工具链兼容性，推荐 Loomfeed 采用 **方案 C（混合方案）**：

1. **主体采用原生 Compose 块级渲染**：使用 `org.jsoup:jsoup:1.24.1` 执行前置 HTML 净化与 DOM 解析，映射为领域层的不可变块级 AST（段落、标题、引用块、横向滚动代码块、有序/无序列表、图片/图注、分割线、脚注、简单表格），由 Compose `LazyColumn`（或中短文可选 `Column(verticalScroll)`）搭配 `AnnotatedString` 与 Coil `3.6.3` 原生渲染。
2. **复杂 HTML 节点按需降级**：对包含合并单元格（`colspan`/`rowspan`）或列数过多的复杂 `<table>`、无法可靠转译的特殊排版节点，提供降级入口（如点击展开独立只读沙箱 `WebView` 底部弹窗/全屏表格查看器，或阅读页顶栏一键切换只读沙箱 `WebView` / 原文）。
3. **打开原文统一走 `androidx.browser:browser:1.10.0`（Custom Tabs）**：尊重用户默认浏览器，不硬编码 Chrome 包名，按需启用 Partial Custom Tabs 并做好无浏览器异常兜底。

---

## 2. 方案全景对比

### 2.1 方案 A：原生 Compose 块级渲染

**管线架构**：`原始 RSS HTML` → `Jsoup Safelist 净化与相对 URL 解析` → `领域 Block/AST 列表` → `Compose LazyColumn + AnnotatedString / 自定义块 Composable + Coil AsyncImage`。

#### 核实：Compose 内置 `AnnotatedString.fromHtml` 的能力边界

Jetpack Compose 自 `androidx.compose.ui:ui:1.7.0` 起引入 `AnnotatedString.Companion.fromHtml(htmlString, linkStyles, linkInteractionListener)`，并在 `1.8.0-alpha07`（随 `1.8.0` 稳定）补充了 `<ul>`/`<li>` 项目符号列表支持 [Compose UI Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-ui) [Styling text in Compose](https://developer.android.com/develop/ui/compose/text/style-text)。

根据 Android 官方文档，其底层沿用 `HtmlCompat.fromHtml` / Android 平台 `Spanned` 体系，**官方支持范围**如下 [String resources — Styling with HTML markup](https://developer.android.com/guide/topics/resources/string-resource#StylingWithHTML) [Compose UI Text Reference](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/package-summary)：
- 行内样式：`<b>`、`<i>`、`<cite>`、`<dfn>`、`<em>`、`<u>`、`<s>`、`<strike>`、`<del>`、`<big>`、`<small>`、`<sup>`、`<sub>`、`<tt>`、`<font face="..." color="...">`、`<span style="color|background_color|text-decoration">`
- 链接：`<a href="...">`（可配合 `TextLinkStyles` 与 `LinkInteractionListener` 拦截点击并转交 Custom Tabs）
- 基础块与无序列表：`<p>`、`<div>`、`<br>`、`<ul>`、`<li>`（嵌套 `<ul>` **必须**直接位于父 `<li>` 内部）

**明确不支持 / 不可依赖的 RSS 常见标签** [String resources — Styling with HTML markup](https://developer.android.com/guide/topics/resources/string-resource#StylingWithHTML)：
- `<img>`（无法异步网络加载图片、无占位/圆角/点击放大交互；Compose 内联图片需 `InlineTextContent` 但仍不适合大幅异步图文混排）
- `<table>` / `<thead>` / `<tbody>` / `<tr>` / `<td>` / `<th>`（完全不支持网格布局，会丢失表格结构）
- `<ol>`（有序编号列表）、`<pre>` / `<code>`（横向滚动代码块与高亮）、`<blockquote>`（带竖线与容器色块的引用块）、`<figure>` / `<figcaption>`（图文组合）均不属于标准可靠映射边界。

**结论**：`AnnotatedString.fromHtml` **绝不能直接渲染整篇 RSS HTML**；但在自研 Jsoup DOM → Block 转换器中，行内节点（如段落内部的加粗、斜体、删除线、行内代码、链接）既可直接由 Jsoup 遍历构建 `buildAnnotatedString`，也可将清洗后的极简行内片段交给 `AnnotatedString.fromHtml`（推荐直接基于 Jsoup DOM 遍历构建 `buildAnnotatedString`，以便统一控制行内 `<code>` 背景色、M3 主题色、脚注上标标注与精确空白折叠）。

---

### 2.2 方案 B：主题化 `AndroidView(WebView)`

**管线架构**：`原始 RSS HTML` → `Jsoup Safelist 净化` → `注入本地 HTML 模板（CSS Custom Properties 承载 M3 颜色/字号/行距）` → `AndroidView(WebView)` + `androidx.webkit:webkit:1.17.1`（`WebViewAssetLoader` + `shouldInterceptRequest` + `shouldOverrideUrlLoading`）。

- **优势**：
  - 完整遵循浏览器排版引擎（Blink），天然支持复杂嵌套 `<table>`（含 `colspan`/`rowspan`）、复杂列表、`<figure>`、`<details>`/`<summary>`、CSS 排版与跨屏自由划词选字。
  - 可通过 `WebViewAssetLoader` 将本地 CSS、字体文件（`.ttf`/`.woff2`）映射到安全源 `https://appassets.androidplatform.net/assets/...`，规避不安全的 `file://` 协议 [Load in-app content](https://developer.android.com/develop/ui/views/layout/webapps/load-local-content)。
- **核心劣势**：
  - **首次初始化重**：WebView 首次创建会同步初始化 Chromium，阻塞主线程；需在应用早期调用 `androidx.webkit:webkit:1.16.0+` 已转正的 `WebViewCompat.startUpWebView(context, config, outcomeReceiver)` 异步预热 [AndroidX Webkit Releases](https://developer.android.com/jetpack/androidx/releases/webkit)。
  - **Compose 嵌套滚动不互通**：`rememberNestedScrollInteropConnection()` 仅服务于「`NestedScrollingParent3` View 父容器（如 `CoordinatorLayout`）包裹 Compose 子组件」方向 [Views in Compose](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/views-in-compose)；而 Android 原生 `WebView` **不实现 `NestedScrollingChild`**，将其放入 Compose `AndroidView` 时，无法直接驱动 Material 3 `TopAppBarDefaults.exitUntilCollapsedScrollBehavior()` 或与外层手势容器无缝联动，必须自行封装触摸拦截或子类化处理。
  - **无 JS 约束与动态调参冲突**：若严格关闭 `javaScriptEnabled = false`，当用户拖动阅读页字号/行距滑块或切换配色时，无法通过 `evaluateJavascript` 实时改写 `:root` CSS 变量，只能重载整页 HTML 并尝试恢复滚动比例，易出现白屏/跳动；若为实时调参而开启 JS，则会重新引入脚本执行面。
  - **离线缓存割裂**：WebView 维护独立 HTTP 缓存，与 Coil 磁盘缓存互不相通，强行打通需要复杂的 `shouldInterceptRequest` 后台线程流代理（详见第 4.4 节）。

---

### 2.3 方案 C：混合方案（原生 Compose 主体 + 复杂节点降级）

- **主体层**：95%+ RSS 文章由 Jsoup 解析为结构化 Block 列表并用 Compose 原生渲染，确保阅读页与 Material 3 视觉语言、动效、手势、TopAppBar 折叠与 Coil 缓存高度一致。
- **降级层**：
  - **一级降级（轻度表格）**：对于无 `colspan`/`rowspan` 的常规二维表格，使用原生 Compose 横向滚动表格块（`Modifier.horizontalScroll` + 等宽或按列测量的卡片网格）。
  - **二级降级（复杂 HTML 节点）**：当 Jsoup 检测到含 `colspan`/`rowspan` 的复杂 `<table>` 或深层嵌套不可简化节点时，在原位渲染一个原生 M3 卡片占位（展示行列摘要与“查看完整表格”按钮），点击后在独立受控的只读沙箱 `WebView` 弹窗/页面中渲染该片段（禁用 JS、离线资源隔离）；同时在阅读器顶栏保留「在浏览器打开原文（Custom Tabs）」与（可选）「网页视图模式」切换。

### 2.4 三方案横向总览表

| 评估维度 | 方案 A：纯原生 Compose 块渲染 | 方案 B：主题化 `AndroidView(WebView)` | 方案 C：混合方案（推荐） |
| :--- | :--- | :--- | :--- |
| 长图文内存与冷启动 | 优秀（无 Chromium 冷启动；`LazyColumn` 复用） | 较差（首启重，需 `startUpWebView` 预热；内存偏高） | 优秀（常规文章不触发 WebView 初始化） |
| 跨段落自由选字 | **弱**（`LazyColumn`+`SelectionContainer` 有结构性限制） | **优秀**（跨段、跨表、自动滚屏、系统菜单完整） | 中～良（主视图受 Compose 限制；需配合缓解策略或可选沙箱视图） |
| M3 主题/字号/行距实时同步 | **极佳**（Compose 状态即时重组，零闪烁） | 中（禁 JS 下需重载 HTML 恢复滚动位置） | **极佳**（主体完全原生 Compose） |
| Coil 离线图片缓存复用 | **原生无缝**（直接用 `AsyncImage` 共享全局 `ImageLoader`） | 复杂（需 `shouldInterceptRequest` 桥接 `DiskCache.Snapshot`） | **原生无缝**（主体直连 Coil） |
| 安全性（禁 JS / 防 XSS / 屏蔽追踪） | **极高**（无 JS 引擎与 DOM 执行环境） | 高（须多重加固：Jsoup + 禁 JS + 禁文件访问 + CSP + 拦截器） | **极高**（主体无 JS 引擎；降级沙箱仅在按需弹窗启用且禁 JS） |
| 复杂 HTML（嵌套表格/特殊布局） | 差（合并单元格表格实现成本极高） | **极佳**（Blink 原生完整支持） | **良～极佳**（常见块原生高颜值渲染 + 复杂表降级保底） |
| Compose 顶栏折叠/手势融合 | **原生支持**（`nestedScroll` 直接联动） | 差（`WebView` 非 `NestedScrollingChild`） | **原生支持** |
| 长期工程维护成本 | 中（需自研维护 Jsoup→Block 转换器与单测） | 中（需持续处理 WebView 碎片化、相对 URL、拦截器与内存释放） | 中（前期需维护转换器 + 轻量沙箱 WebView 兜底组件） |

---

## 3. 开源库成熟度、维护状态与业界 RSS 参考

### 3.1 Compose HTML / RichText / WebView / 解析相关开源库核查

> **关键兼容性提醒**：Loomfeed 当前锁定 `kotlin = "2.2.10"`、`agp = "9.5.3"`、`composeBom = "2026.02.01"`（Compose `1.10.4`）。2026 年下半年起部分 KMP/Compose 库已将最低 Kotlin 语言版本抬升至 `2.3`～`2.5`，选型时必须核对二进制元数据兼容性。

| 库 / 仓库 | 最新发布状态（截至 2026 年底） | 定位与能力 | 与 Loomfeed 基线兼容性及已知局限 | 来源 |
| :--- | :--- | :--- | :--- | :--- |
| **`org.jsoup:jsoup`** | **`1.24.1`**（2026-11） | 工业级 HTML5 DOM 解析、`Safelist` 净化与 CSS 选择器 | **推荐**：纯 Java 字节码，**无 Kotlin 版本锁定**，兼容 `minSdk = 24`；`1.23.1+` 已修复自定义 `Safelist` 的控制字符绕过漏洞（CVE-2026-71497）。 | [jhy/jsoup Releases](https://github.com/jhy/jsoup/releases) / [jsoup Safelist](https://jsoup.org/cookbook/cleaning-html/safelist-sanitizer) |
| **`Fleeksoft/ksoup`** | `0.2.6`（2026-02） | Jsoup 的 KMP 移植版 | `0.2.6` 基于 Kotlin `2.3.10` 构建（`0.2.5` 为 Kotlin `2.2.0`）。Loomfeed 为纯 Android 项目，直接用上游 `org.jsoup:jsoup` 更新更快、无跨版本风险。 | [Fleeksoft/ksoup](https://github.com/Fleeksoft/ksoup) |
| **`MohamedRejeb/Ksoup`** | `0.7.0` | 零依赖 KMP 流式（SAX 风格）HTML/XML 解析器 | 仅流式事件回调，**无 DOM 树与内建 `Safelist` 净化器**，做复杂 HTML 清洗与表格检测不如 Jsoup 便利。 | [MohamedRejeb/Ksoup](https://github.com/MohamedRejeb/Ksoup) |
| **`MohamedRejeb/compose-rich-editor`** | `1.1.0` / `1.0.0` | KMP 富文本**编辑器** + 只读 `RichText`（支持 HTML/MD 导入、Coil3 插件、16 种语言代码高亮） | **不推荐用于长文 RSS 阅读**：`1.0.0` 绑定 Kotlin `2.4.0` + Compose `1.11.1`，`1.1.0` 绑定 Kotlin `2.4.10` + Compose `1.11.1`（与本项目 `2.2.10` / `1.10.4` 不兼容，仅旧 `1.0.0-rc*` 兼容低版本）；且以单 `RichTextState` / `BasicTextField` 架构为主，非 `LazyColumn` 虚拟化阅读器，表格/引用块长期存在特性局限。 | [compose-rich-editor](https://github.com/MohamedRejeb/compose-rich-editor) / [Releases](https://github.com/MohamedRejeb/compose-rich-editor/releases) |
| **`google/accompanist` (`accompanist-webview`)** | **已废弃 / 归档** | 早期 Google 社区 Compose WebView 封装 | Google 已正式废弃且**无第一方 Compose WebView 替代组件**，官方建议直接使用 `AndroidView` 或自行 fork 维护。 | [google/accompanist](https://github.com/google/accompanist) / [Accompanist Web Docs](https://google.github.io/accompanist/web/) |
| **`KevinnZou/compose-webview-multiplatform`** | `2.0.3`（2025-08） | 基于 `accompanist-webview` 演进的 KMP WebView 封装（Android/iOS/KCEF/Wasm） | 面向 KMP 跨平台抽象；纯 Android 项目引入会增加不必要封装层，且对 `androidx.webkit` 新特性（`WebViewAssetLoader`、`startUpWebView`）控制不如直接写轻量 `AndroidView(WebView)` 透明。 | [compose-webview-multiplatform](https://github.com/KevinnZou/compose-webview-multiplatform) |
| **`halilozercan/compose-richtext`** | `1.0.0-alpha05`（2026 中期） | Compose RichText / CommonMark Markdown 渲染 | 长期处于 alpha 阶段未出正式 1.0，核心定位为 Markdown 渲染而非完整 HTML 文章引擎。 | [compose-richtext](https://github.com/halilozercan/compose-richtext) |
| **`cbeyls/HtmlConverterCompose`** | `1.1.1` | 现代跨平台 `Html.fromHtml` 替代（`KtXml` → `AnnotatedString`） | 仍局限在单 `AnnotatedString` 级别（无块级图片/横向滚动代码块/复杂表格），但可作轻量行内 HTML 参考（README 注明需 Compose `1.8.0+` 以规避 `1.7.x` `maxLines`+`LinkAnnotation` 崩溃）。 | [HtmlConverterCompose](https://github.com/cbeyls/HtmlConverterCompose) |
| **`ch4rl3x/HtmlText`** / **`ireward/compose-html`** / **`Aghajari/AnnotatedText`** | `3.0.0-beta02` / `1.0.2` / 社区维护 | 轻量 `HtmlCompat` / `Spanned` 到 `AnnotatedString` 桥接 | 全部限于行内文本 `Text` 级渲染，无法支撑 RSS 长图文块级布局。 | [HtmlText](https://github.com/ch4rl3x/HtmlText) / [compose-html](https://github.com/ireward/compose-html) / [AnnotatedText](https://github.com/Aghajari/AnnotatedText) |
| **`mikepenz/multiplatform-markdown-renderer`** | `0.46.0` / `0.47.0-rc01`（2026-12） | GFM Markdown 渲染器 | 面向 Markdown 而非 HTML（HTML→Markdown→Compose 存在二次转译信息丢失）；2026 年底新版本已升级至 Kotlin `2.5.0` / Compose Multiplatform `1.13`。 | [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) |
| **关键配套：`io.coil-kt.coil3`（Coil 3）** | **`3.6.3`**（2026-09-18） / `3.7.0`（2026-12-08） | Compose 异步图片加载与磁盘缓存 | **务必选 `3.6.3`**：`3.6.3` 专门修复了 **AGP `9.4.0+` 与 R8** 因 Kotlin module metadata 导致的构建失败（契合本项目 `agp = 9.5.3`）；而 `3.7.0` 将最低 Kotlin 语言版本提高到 **`2.3`**（由 Kotlin `2.5.0` 构建），与本项目 `kotlin = 2.2.10` 不兼容。 | [Coil Changelog](https://coil-kt.github.io/coil/changelog/) |
| **关键配套：`androidx.webkit:webkit`** | **`1.17.1`**（2026-09-23） | AndroidX WebView 兼容扩展 | `1.16.0` 起 `minSdk` 升至 `24`（与本项目一致）并转正 `startUpWebView`；**`1.17.1` 专门移除了库内直接 Kotlin 依赖以解除 `kotlinc` 版本冲突**，对 Kotlin `2.2.10` 友好。 | [AndroidX Webkit Releases](https://developer.android.com/jetpack/androidx/releases/webkit) |

### 3.2 开源 Android RSS 阅读器一手仓库架构参考

1. **Capy Reader (`jocmp/capyreader`)**：
   - 在项目架构文档（`CLAUDE.md` 与 `technotes/Native Reader.md`）中明确采用 **原生 Jetpack Compose 阅读器**，而非传统 WebView [jocmp/capyreader](https://github.com/jocmp/capyreader)。
   - 核心思路是将 HTML 解析拆分为独立 Gradle 模块 **`mallet`**，把文章 HTML 扁平化（flatten）为可预测的结构化原生元素列表，再交给 Compose UI 渲染（并支持 KaTeX/TeX 数学公式等扩展）——证明“独立纯领域 HTML→Block 扁平化模块 + Compose 原生渲染”在现代 Android RSS 客户端中具备极佳可测性与架构清晰度。
   - *注：公开索引未完整暴露 `mallet` 内部针对跨 item `SelectionContainer` 的源码级处理细节，该局部实现需后续直接检视仓库源码核实。*
2. **FeedFlow (`prof18/feed-flow`)**：
   - 在共享 KMP 管线中统一使用 **`Klead`**（正文提取/清理引擎）与 **`KsoupHtmlParser`**，由 Compose UI 渲染无干扰 Reader Mode，而非依赖平台 WebView [prof18/feed-flow](https://github.com/prof18/feed-flow)。
   - 值得借鉴的工程实践：设置了显式准入闸门（`ReaderModeEligibility.canOpenReaderMode`），对不适合提取渲染的链接（非 HTTP(S)、PDF、直接下载文件、YouTube、Telegram 等）直接优雅降级至应用内或外部浏览器。
3. **Read You (`ReadYouApp/ReadYou`)**：
   - 全量 Jetpack Compose UI，同时提供 **Native 渲染器** 与 **WebView 渲染器** 两种文章展示引擎，并结合 Jsoup 做正文清理 [ReadYouApp/ReadYou](https://github.com/ReadYouApp/ReadYou)。
   - 从仓库近期 PR/Issue 记录（如 `#1277` 文件访问权限调整、`#1338` HTML5 视频全屏 `WebChromeClient`、`#1350` 文章相对链接解析）可见，维护 WebView 阅读器需要持续投入安全边界与边角交互修补成本。
4. **Feeder (`spacecowboy/Feeder`)**：
   - 长期采用原生解析（Jsoup/TagSoup）+ Jetpack Compose 阅读页（含 `AnnotatedString` 与朗读高亮联动、独立可缩放看图器），原文跳转系统浏览器 [spacecowboy/Feeder](https://github.com/spacecowboy/Feeder)。

---

## 4. 关键能力与安全深度对比

### 4.1 长图文性能与生命周期管理

- **原生 Compose `LazyColumn`**：
  - 本项目 Compose BOM `2026.02.01` 对应的 Compose Foundation `1.10.4` 已默认启用 **pausable composition in lazy prefetch**，并在 `1.7`/`1.8` 周期起保留离屏项 subcomposition 复用，可显著降低长图文快速滑动掉帧 [Compose Foundation Releases](https://developer.android.com/jetpack/androidx/releases/compose-foundation)。
  - **关键注意事项**：Jsoup DOM 解析、清洗与 `AnnotatedString` 构建**严禁在组合阶段（主线程）执行**，应在 `Dispatchers.Default` 异步完成后缓存为不可变 Block 列表供 `LazyColumn` 消费。
- **`AndroidView(WebView)`**：
  - 若在页面或列表中使用 `AndroidView` 托管 `WebView`，必须配置 `onRelease` 调用 `view.stopLoading(); view.destroy()` 防止原生内存泄漏；如涉及复用场景则需配置 `onReset` 加载 `"about:blank"` 清空旧状态 [Views in Compose](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/views-in-compose)。
  - 若启用降级沙箱 WebView，可按需在后台空闲期通过 `WebViewCompat.startUpWebView` 预热以减少首次弹出卡顿 [AndroidX Webkit Releases](https://developer.android.com/jetpack/androidx/releases/webkit)。

### 4.2 文本选中与复制（重点：`LazyColumn` 跨 item 选字限制）

Jetpack Compose 中 `Text` 默认不可选，需通过 `SelectionContainer`（配合局部 `DisableSelection`）开启选字 [Text user interactions](https://developer.android.com/develop/ui/compose/text/user-interactions)。

然而，**`SelectionContainer` 与 `LazyColumn` 存在已被官方 Issue Tracker 长期记录的结构性冲突**：
1. **单 item 内包裹 `SelectionContainer`**：每个 Block 独立选区，用户**无法跨段落拖选文本**。
2. **外层 `SelectionContainer` 包裹整个 `LazyColumn`**：`LazyColumn` 会在 item 滑出视口后回收/销毁对应节点，而 `SelectionContainer` 依赖选区两端布局节点常驻组合树。由此会引发：
   - 选中内容滑出屏幕后选区手柄消失或状态破坏（[Issue 195049010](https://issuetracker.google.com/issues/195049010)）；
   - 复制/操作浮动工具栏在列表滚动时锚点错位（[Issue 298067102](https://issuetracker.google.com/issues/298067102)、[Issue 313292268](https://issuetracker.google.com/issues/313292268)）；
   - 动态变更或拖拽边界竞态下可能触发 `IllegalStateException: SelectionLayout must not be empty`（[Issue 325307463](https://issuetracker.google.com/issues/325307463)）。

**原生 Compose 的工程缓解策略**：
- **段落合并**：在 AST 扁平化阶段，将连续的纯文本段落（未被图片/代码块/表格打断的相邻 `<p>`）合并为同一文本块或有限段组，大幅降低常规选字跨 item 的概率。
- **按长度分流容器**：对短/中篇图文（例如块数 ≤ 阈值且图片数可控）可采用 `SelectionContainer { Column(Modifier.verticalScroll(...)) }` 获得完整跨段选字能力（但图片仍需控制尺寸与解码内存）；超长图文回退 `LazyColumn` + 按块 `SelectionContainer` + 块级长按菜单（「复制本段」「复制全文」「分享摘录」）。
- **对比 WebView**：Blink 引擎天然支持全篇跨段/跨表拖选与边拖边滚屏，是 WebView 方案相对原生 Compose 最显著的体验优势。

### 4.3 Material 3（含 Expressive）色彩、字体与动态字号/行距同步

> **基线版本核实**：Compose BOM `2026.02.01` 映射 `androidx.compose.material3:material3:1.4.0` [Compose BOM Mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping)。根据官方 Material 3 发布说明，**Material 3 Expressive 稳定版 API（如 `MaterialExpressiveTheme` 及新增 Expressive 组件）是在 `material3:1.5.0` 转正的** [Compose Material 3 Releases](https://developer.android.com/jetpack/androidx/releases/compose-material3)。若 Loomfeed 后续要使用稳定版 M3 Expressive API，需升级 BOM 或显式升级 `material3` 至 `1.5.0+`；而在当前 `1.4.0` 上，`MaterialTheme.colorScheme`（含 Android 12+ 动态取色）与 `MaterialTheme.typography` 已完全可用。

- **原生 Compose**：所有文本块、引用块左边框与容器底色（`surfaceContainerLow` / `primary`）、代码块底色（`surfaceContainerHighest`）、链接色直接读取 `MaterialTheme.colorScheme` 与阅读设置 `StateFlow`（字号、行高倍数、字距、字体族）。调节滑动条时即时重组、零闪烁且保持当前阅读锚点。
- **主题化 WebView**：
  - 通过将 `MaterialTheme.colorScheme` 的 ARGB 颜色转为 CSS Hex 注入模板 `:root` 变量（`--surface`、`--on-surface`、`--primary`、`--surface-container` 等），再由 `WebViewAssetLoader` 托管本地字体文件，可达到极高视觉还原度。
  - **必须关闭系统算法暗黑化**：Android 13+（API 33+）虽默认 `setAlgorithmicDarkeningAllowed(false)`，但仍应显式确保不启用算法反色，并在模板中声明 `<meta name="color-scheme" content="light dark">`，以免系统对已定制的 M3 深色主题二次反色 [Darken web content in WebView](https://developer.android.com/develop/ui/views/layout/webapps/dark-theme)。
  - **动态调参痛点**：在禁用 JS 的安全前提下，修改字号/行距/主题无法通过 `evaluateJavascript` 变更 CSS 变量，必须 `loadDataWithBaseURL` 重载 HTML 并自行保存/还原 `scrollY` 比例。

### 4.4 离线图片缓存对接（Coil 3 磁盘缓存）

- **原生 Compose**：直接使用 Coil `3.6.3`（`io.coil-kt.coil3:coil-compose` + 网络模块），与文章列表封面图共享同一套 `ImageLoader` 内存缓存、磁盘缓存（`DiskCache`）、自定义请求头（防盗链 `Referer` / `User-Agent`）与离线预抓策略。离线阅读时无需任何桥接层即可命中磁盘缓存。
- **主题化 WebView**：WebView 默认走独立 Chromium 网络栈与 HTTP 缓存（`androidx.webkit:webkit:1.17.0+` 可通过 `Profile#getHttpCache` 控制配额 [AndroidX Webkit Releases](https://developer.android.com/jetpack/androidx/releases/webkit)），与 Coil 缓存分离。若需打通 Coil 离线磁盘缓存：
  - 在 `WebViewClientCompat.shouldInterceptRequest(view, request)` 中拦截图片 URL；官方文档明确该函数在**后台线程**回调，**严禁在回调内直接访问 WebView 实例的 UI 方法** [WebViewClient Reference](https://developer.android.com/reference/android/webkit/WebViewClient)。
  - 调用 `imageLoader.diskCache?.openSnapshot(cacheKey)` 读取磁盘条目并包装为 `WebResourceResponse(mimeType, null, inputStream)` [Coil GitHub](https://github.com/coil-kt/coil)。
  - **工程风险**：Coil 3 官方文档明确 `DiskCache.Snapshot` 在关闭前会**锁定**该磁盘缓存条目，必须包装自定义 `FilterInputStream` 确保 WebView 读完或取消时调用 `snapshot.close()`，同时还需处理 MIME 类型推断、SVG/WebP/GIF 兼容与缓存未命中时的回源下载，维护复杂度显著高于原生 `AsyncImage`。

### 4.5 安全性（禁 JS、防 XSS、屏蔽追踪像素与第三方脚本）

#### 共用基线：前置 Jsoup `1.24.1` 净化管道（所有方案必备）
1. 使用 **不可变自定义 `Safelist`**（基于 `Safelist.relaxed()` 收窄）：
   - 显式禁止 `<script>`、`<style>`、`<iframe>`、`<object>`、`<embed>`、`<form>`、`<input>`、`<meta>`、`<link>` 及一切 `on*` 事件属性与行内 `style`（或极严格白名单）；
   - 限制 `href`/`src` 协议仅为 `http` / `https`（剔除 `javascript:`、`data:text/html`、`file:`）；
   - 利用文章 `baseUri` 将相对路径解析为绝对 URL（`abs:href`、`abs:src`）。
2. **线程安全与 CVE 防护**：使用 `jsoup >= 1.23.1`（推荐 `1.24.1`）以规避自定义 `Safelist` 下的 CVE-2026-71497 控制字符绕过漏洞；遵循 `1.22.2` 文档要求，**多线程共享 `Cleaner` 时不得在运行期修改 `Safelist` 实例** [jhy/jsoup Releases](https://github.com/jhy/jsoup/releases) [jsoup Safelist](https://jsoup.org/cookbook/cleaning-html/safelist-sanitizer)。
3. **屏蔽追踪像素**：在 Jsoup DOM 阶段直接剥离符合特征的 `<img>`（例如 `width="1"`/`height="1"` 或 `width="0"`/`height="0"`、`style` 含 `display:none`/`visibility:hidden`，以及常见统计追踪路径/域名黑名单）。

#### 渲染层安全差异
- **原生 Compose**：不存在 JS 引擎、Cookie 罐或隐藏导航帧，从架构上免疫 XSS、第三方脚本执行与恶意跳转；所有图片请求经由应用自有 OkHttp/Coil 管线，便于统一拦截器审计。
- **WebView（含混合方案中的降级沙箱 WebView）**：必须实施纵深防御 [Unsafe WebView configurations](https://developer.android.com/privacy-and-security/risks/unsafe-webview-configurations) [Load in-app content](https://developer.android.com/develop/ui/views/layout/webapps/load-local-content)：
  - `settings.javaScriptEnabled = false`
  - `settings.allowFileAccess = false`（**API ≤ 29 默认为 `true`**，Loomfeed `minSdk = 24` 必须显式关闭！）
  - `settings.allowContentAccess = false`
  - 使用 `WebViewAssetLoader` 替代 `file://`
  - HTML 头部注入严格 CSP：`<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: http:; style-src 'unsafe-inline' https://appassets.androidplatform.net; font-src https://appassets.androidplatform.net;">`
  - `shouldInterceptRequest` 拦截并拒绝非白名单源的子资源（返回空 `WebResourceResponse`）
  - `shouldOverrideUrlLoading` 拦截所有主框架点击跳转，禁止 WebView 直接加载外部网页，一律转交 Custom Tabs。

### 4.6 复杂 HTML 元素表现对照

| HTML 结构 | 原生 Compose 块级渲染实现方式与表现 | 主题化 WebView 表现 |
| :--- | :--- | :--- |
| **嵌套列表 (`<ul>`/`<ol>`)** | Jsoup 递归解析列表层级（`depth`），按层级渲染有序序号（`1.`/`a.`）与实心/空心项目符号，左侧缩进稳定可控。 | 原生完整支持。 |
| **代码块 (`<pre><code>`)** | 独立 `Surface` 卡片 + `Modifier.horizontalScroll` + 等宽字体 + 右上角「一键复制」与语言标签，阅读体验**优于**默认 WebView。 | 需自定义 CSS `overflow-x: auto`，复制按钮在禁 JS 下无法内嵌在代码块内。 |
| **引用块 (`<blockquote>`)** | 支持多层嵌套左侧色条 + M3 `surfaceContainerLow` 圆角底板，视觉与主题浑然一体。 | CSS `border-left` 易实现。 |
| **图文 (`<figure>`/`<figcaption>`)** | 组合块渲染：Coil `AsyncImage`（圆角、自适应宽高比、支持点击进入原生全屏手势缩放）+ 下方居中/左对齐 `bodySmall` 图注。 | 需 JS 桥接才能支持点击调用原生全屏看图器（禁 JS 时只能降级或放弃）。 |
| **脚注 (`<sup><a href="#fn-1">`)** | 解析文档内锚点映射（`#fn-*` → 脚注文本），点击上标弹出原生 **Material 3 `ModalBottomSheet`** 即时预览脚注内容，无需来回跳转滚动位置，体验显著优于网页。 | 纯 HTML 锚点跳转会打断当前阅读滚动位置。 |
| **表格 (`<table>`)** | 常规小表格可由原生横向滚动网格渲染；**含 `colspan`/`rowspan` 或超多列复杂表格实现与测量成本高**，建议触发混合方案的二级降级（点击展开只读沙箱 WebView 卡片/弹窗）。 | 原生 Blink 完整支持任意复杂表格与合并单元格。 |

---

## 5. 打开原文兜底方案（`androidx.browser:browser`）

### 5.1 最新稳定版本与核心能力

- **最新稳定版本**：`androidx.browser:browser:1.10.0`（2026 年 3 月 25 日发布；截至 2026 年底无 `1.11` 稳定版）[AndroidX Browser Releases](https://developer.android.com/jetpack/androidx/releases/browser)。
- **关键现代 API（`1.5.0` → `1.10.0`）** [AndroidX Browser Releases](https://developer.android.com/jetpack/androidx/releases/browser) [Custom Tabs Guide](https://developer.chrome.com/docs/android/custom-tabs/guide-get-started)：
  - **明/暗主题色同步**：使用 `CustomTabColorSchemeParams.Builder()` 配置 `setToolbarColor` / `setNavigationBarColor`，并通过 `CustomTabsIntent.Builder#setDefaultColorSchemeParams` 与 `setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_DARK, ...)` 同步 Loomfeed 当前 Material 3 色彩方案。
  - **Partial Custom Tabs（半屏底页 / 侧边栏）**：
    - 竖屏底页：`setInitialActivityHeightPx(heightPx, resizeBehavior)`（`1.5.0+`），支持用户拖拽展开至全屏 [Partial Custom Tabs](https://developer.chrome.com/docs/android/custom-tabs/guide-partial-custom-tabs)。
    - 大屏/横屏侧边栏：`setInitialActivityWidthPx`、`setActivitySideSheetBreakpointDp`、`setActivitySideSheetPosition`（`1.9.0+`）[AndroidX Browser Releases](https://developer.android.com/jetpack/androidx/releases/browser)。
    - **前置条件**：Partial Custom Tabs 必须绑定 `CustomTabsSession` 或通过 `ActivityResultLauncher`（`startActivityForResult`）启动，仅靠无 session 的 `launchUrl()` 不会生效 [Partial Custom Tabs](https://developer.chrome.com/docs/android/custom-tabs/guide-partial-custom-tabs)。
  - **其他能力**：`1.9.0` 新增 `setBookmarksButtonEnabled`、`setDownloadButtonEnabled`、`setTranslateLanguage`、Ephemeral Browsing 能力检测及 Auth Tabs；`1.10.0` 移除了 `@ExperimentalOpenInBrowser` 注解并增强 Custom Tab Session ID 与 TWA Share Target。

### 5.2 非 Chrome 浏览器（Firefox 等）与未安装 Chrome 时的行为

1. **标准 Custom Tabs 的多浏览器兼容**：
   - Custom Tabs 基于 Android `ACTION_VIEW` Intent + 额外 extras 构建，并非 Chrome 独占。包括 **Google Chrome、Firefox、Firefox Focus、Samsung Internet、Microsoft Edge、Brave、Vivaldi** 在内的主流 Android 浏览器均支持标准 Custom Tabs [Custom Tabs Browser Support](https://developer.chrome.com/docs/android/custom-tabs/browser-support)。
   - **切勿硬编码 `setPackage("com.android.chrome")`**。当未强制指定包名、或通过 `CustomTabsClient.getPackageName(context, ...)` 优先尊重用户默认浏览器时：若用户未安装 Chrome 但默认浏览器为 Firefox，系统将直接拉起 **Firefox Custom Tab**（共享用户的 Firefox 登录态、密码管理器与广告拦截扩展）。
2. **Partial Custom Tabs 在非 Chrome 浏览器上的行为**：
   - Partial Custom Tabs 的实现由各浏览器厂商各自决定，并非所有支持 Custom Tabs 的浏览器都支持半屏高度/侧边栏参数 [Partial Custom Tabs](https://developer.chrome.com/docs/android/custom-tabs/guide-partial-custom-tabs) [Custom Tabs Browser Support](https://developer.chrome.com/docs/android/custom-tabs/browser-support)。
   - *注：公开一手文档未提供 Firefox / Samsung Internet / Edge 对 Partial Custom Tabs 各子特性的逐版本号完整支持矩阵，建议实机验证。*
   - **自动降级保障**：官方规范明确，若目标浏览器不支持 Partial Custom Tabs，高度/宽度 extras 会被安全忽略，自动回退为**全屏 Custom Tab**，不会崩溃 [Partial Custom Tabs](https://developer.chrome.com/docs/android/custom-tabs/guide-partial-custom-tabs)。
3. **默认浏览器不支持 Custom Tabs 或设备无浏览器时的行为**：
   - 若用户默认浏览器不支持 Custom Tabs，`customTabsIntent.launchUrl(context, uri)` 会自动降级为普通 `ACTION_VIEW`，在默认浏览器中打开常规标签页 [Custom Tabs Guide](https://developer.chrome.com/docs/android/custom-tabs/guide-get-started)。
   - 若设备**未安装任何可处理 `http(s)` 的浏览器**（如精简 ROM / 受限工作配置），`launchUrl()` 会抛出 **`ActivityNotFoundException`** [Custom Tabs Guide](https://developer.chrome.com/docs/android/custom-tabs/guide-get-started)。

### 5.3 推荐优雅降级策略与 Android 11+ 配置

1. **声明 `<queries>`（`targetSdk = 37` 必需）**：Android 11（API 30）起受包可见性限制，必须在 `AndroidManifest.xml` 中声明，否则 `CustomTabsClient.getPackageName()` 与 `queryIntentActivities()` 将无法发现已安装浏览器 [Custom Tabs Guide](https://developer.chrome.com/docs/android/custom-tabs/guide-get-started)：
   ```xml
   <queries>
       <intent>
           <action android:name="android.support.customtabs.action.CustomTabsService" />
       </intent>
       <intent>
           <action android:name="android.intent.action.VIEW" />
           <category android:name="android.intent.category.BROWSABLE" />
           <data android:scheme="https" />
       </intent>
   </queries>
   ```
2. **四级优雅降级链**：
   - **L1（优先）**：调用 `CustomTabsClient.getPackageName(context, emptyList())` 检测用户**默认浏览器**是否支持 Custom Tabs；若支持，以该包名（并配置 M3 明/暗 `CustomTabColorSchemeParams`）启动 Custom Tab（正文内短链接可考虑 Partial Custom Tab 预览，点“打开原文”建议全屏 Custom Tab）。
   - **L2**：若默认浏览器不支持 Custom Tabs，可按产品策略二选一：直接以无包名 `CustomTabsIntent` 走 `ACTION_VIEW`（尊重用户默认浏览器），或查询全部 `ACTION_VIEW` 浏览器传入 `CustomTabsClient.getPackageName(context, allBrowsers, ignoreDefault = true)` 选择次选 Custom Tabs 浏览器（推荐提供用户偏好开关：“优先使用默认外部浏览器 / 应用内 Custom Tabs”）。
   - **L3**：以 `try / catch (e: ActivityNotFoundException)` 包裹 `launchUrl()`，捕获异常后再尝试裸 `Intent(Intent.ACTION_VIEW, uri)`。
   - **L4（最终兜底）**：若仍无任何浏览器可响应，则打开应用内受限只读 WebView 或弹出 Snackbar 提示“未检测到可用浏览器”并提供“复制链接”操作。

---

## 6. 给 Loomfeed 后续落地的具体建议与待确认边界

### 6.1 推荐依赖选型（适配当前 `kotlin = 2.2.10` / `agp = 9.5.3` / `composeBom = 2026.02.01`）

- HTML 解析与净化：`org.jsoup:jsoup:1.24.1`
- 图片异步加载与离线缓存：`io.coil-kt.coil3:coil-compose:3.6.3` + `io.coil-kt.coil3:coil-network-okhttp:3.6.3`（升级 Kotlin 至 `2.3+` 前勿升 Coil `3.7.0`）
- 打开原文：`androidx.browser:browser:1.10.0`
- 复杂表格/特殊节点降级沙箱：`androidx.webkit:webkit:1.17.1`

### 6.2 需在原型/实现阶段实机验证的事项（一手资料未能完全覆盖的边界）

1. **选字体验验证**：在 `minSdk = 24` 与 Android 15/16 真机上对比「中短文 `Column(verticalScroll)` + `SelectionContainer`」与「长文 `LazyColumn` + 合并相邻段落 + 块级长按复制」的内存占用与交互手感，确定长度切换阈值。
2. **Partial Custom Tabs 实机兼容**：在 Firefox、Samsung Internet、国产 OEM 浏览器上验证阅读页内链接拉起 Partial Custom Tabs 时的降级体验与返回栈行为。
3. **Material 3 Expressive 版本规划**：若阅读器 UI 计划使用 `MaterialExpressiveTheme` 及 Expressive 组件，需评估是否将 Compose BOM 升级至包含 `androidx.compose.material3:material3:1.5.0+` 的版本（同步评估 Kotlin 版本升级窗口）。

---

## 7. 一手参考资料索引

- Jetpack Compose BOM 映射：`https://developer.android.com/develop/ui/compose/bom/bom-mapping`
- Jetpack Compose UI Release Notes：`https://developer.android.com/jetpack/androidx/releases/compose-ui`
- Jetpack Compose Foundation Release Notes：`https://developer.android.com/jetpack/androidx/releases/compose-foundation`
- Jetpack Compose Material 3 Release Notes：`https://developer.android.com/jetpack/androidx/releases/compose-material3`
- Styling text in Compose (`AnnotatedString.fromHtml`)：`https://developer.android.com/develop/ui/compose/text/style-text`
- Android String resources — Styling with HTML markup：`https://developer.android.com/guide/topics/resources/string-resource#StylingWithHTML`
- Compose `androidx.compose.ui.text` Reference：`https://developer.android.com/reference/kotlin/androidx/compose/ui/text/package-summary`
- Compose Text User Interactions (`SelectionContainer` / `DisableSelection`)：`https://developer.android.com/develop/ui/compose/text/user-interactions`
- Google Issue Tracker (`SelectionContainer` + `LazyColumn`)：`https://issuetracker.google.com/issues/195049010`、`https://issuetracker.google.com/issues/298067102`、`https://issuetracker.google.com/issues/313292268`、`https://issuetracker.google.com/issues/325307463`
- Views in Compose (`AndroidView` `onReset`/`onRelease` & Nested Scroll Interop)：`https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/views-in-compose`
- AndroidX Webkit Releases：`https://developer.android.com/jetpack/androidx/releases/webkit`
- Load in-app content (`WebViewAssetLoader`)：`https://developer.android.com/develop/ui/views/layout/webapps/load-local-content`
- Darken web content in WebView：`https://developer.android.com/develop/ui/views/layout/webapps/dark-theme`
- Unsafe WebView configurations：`https://developer.android.com/privacy-and-security/risks/unsafe-webview-configurations`
- `WebViewClient` API Reference (`shouldInterceptRequest`)：`https://developer.android.com/reference/android/webkit/WebViewClient`
- AndroidX Browser Releases：`https://developer.android.com/jetpack/androidx/releases/browser`
- Chrome Custom Tabs Get Started：`https://developer.chrome.com/docs/android/custom-tabs/guide-get-started`
- Partial Custom Tabs Guide：`https://developer.chrome.com/docs/android/custom-tabs/guide-partial-custom-tabs`
- Custom Tabs Browser Support：`https://developer.chrome.com/docs/android/custom-tabs/browser-support`
- jsoup Releases & Safelist 文档：`https://github.com/jhy/jsoup/releases`、`https://jsoup.org/cookbook/cleaning-html/safelist-sanitizer`
- Coil 3 Changelog & GitHub：`https://coil-kt.github.io/coil/changelog/`、`https://github.com/coil-kt/coil`
- 开源库官方仓库：`https://github.com/MohamedRejeb/compose-rich-editor`、`https://github.com/google/accompanist`、`https://github.com/KevinnZou/compose-webview-multiplatform`、`https://github.com/halilozercan/compose-richtext`、`https://github.com/cbeyls/HtmlConverterCompose`、`https://github.com/ch4rl3x/HtmlText`、`https://github.com/ireward/compose-html`、`https://github.com/Aghajari/AnnotatedText`、`https://github.com/Fleeksoft/ksoup`、`https://github.com/MohamedRejeb/Ksoup`、`https://github.com/mikepenz/multiplatform-markdown-renderer`
- 开源 Android RSS 阅读器参考仓库：`https://github.com/jocmp/capyreader`、`https://github.com/prof18/feed-flow`、`https://github.com/ReadYouApp/ReadYou`、`https://github.com/spacecowboy/Feeder`
