# Android/Kotlin Feed 解析、自动发现、OPML 与网络库调研

> **关联 Issue**：`Arvinsyt/Loomfeed#4`
> **目标工程基线**（源自 `gradle/libs.versions.toml` 与 `app/build.gradle.kts`）：纯 Android 应用（`com.android.application`，非 KMP）、Kotlin `2.2.10`、AGP `9.5.3`、`minSdk = 24`、`compileSdk = 37`、`targetSdk = 37`、`JavaVersion.VERSION_11`、Jetpack Compose BOM `2026.02.01`。
> **调研原则**：所有关键版本号、API 行为与规范细节均核查自官方 GitHub 仓库/Releases、官方文档、Maven Central 与协议标准（RSS 2.0 / Atom RFC 4287 / JSON Feed 1.1 / OPML 2.0 / WHATWG HTML）；无法从一手公开来源直接核实的指标（如实测 R8 裁剪后 DEX 体积、部分最新 Artifact `.module` 中精确内嵌的 Kotlin 元数据版本）已在文末单独标注。

---

## 0. 结论速览与选型建议

| 能力域 | 推荐方案 | 核心依据 | 关键工程注意项 |
| :--- | :--- | :--- | :--- |
| **Feed 解析**（RSS 2.0 / Atom 1.0 / JSON Feed 1.1） | **自研轻量解析层**：Android 内置 `XmlPullParser` + `kotlinx-serialization-json` | 全格式覆盖（含 JSON Feed 1.1）、零重型依赖、完全掌控脏日期/编码/`xml:base` 相对 URL 与主流命名空间 | Kotlin `2.2.10` 对应锁定 `kotlinx-serialization-json:1.9.0`（`1.10+` 面向 Kotlin `2.3+`） |
| **主页自动发现与 HTML 解析** | **`org.jsoup:jsoup`**（最新 `1.24.1`） | 零运行时依赖、内置 `<base>` 感知的 `abs:href`、`<meta charset>` 检测、`StreamParser` 可在 `</head>` 后提前终止 | `minSdk = 24` 需启用 `isCoreLibraryDesugaringEnabled = true` + `com.android.tools:desugar_jdk_libs_nio:2.1.5` |
| **OPML 1.0/2.0 读写** | **Android 内置 `XmlPullParser` + `XmlSerializer`** | 零依赖、流式低内存、天然兼容任意嵌套 `<outline>` 与野生大小写变体 | 写入前必须过滤 XML 1.0 非法控制字符（`< 0x20` 且非 `\t/\n/\r`），防止 `KXmlSerializer` 抛 `IllegalArgumentException` |
| **HTTP 客户端与图片复用** | **`OkHttp`**（`4.12.1` 或 `5.5.1`）+ **`okhttp-brotli`** + **Coil 3 `coil-network-okhttp`** | `priorResponse` 链可精确追踪 `301`/`308` 永久重定向；内置 Gzip + 官方 Brotli；通过 `newBuilder()` 与 Coil 3 共享 `ConnectionPool`/`Dispatcher` | 提供给 Coil 3 的 `OkHttpClient` **勿配置 OkHttp `Cache`**（由 Coil `DiskCache` 统一缓存）；引入 `OkHttp 5.x` / `Coil 3.7.0` 前需核对 Kotlin `2.2.10` 元数据兼容性 |

### 工程前置风险提示：Kotlin `2.2.10` 元数据兼容边界

根据 Kotlin 官方 JVM 元数据兼容性规则，Kotlin 编译器仅保证对高一个次版本（N+1）元数据的向前兼容，跨两个及以上次版本编译的二进制产物会导致编译失败（[Kotlin Metadata JVM 文档](https://kotlinlang.org/docs/kotlin-metadata-jvm.html)）。调研期间多个 Kotlin 生态库最新版本已推进至 Kotlin `2.4+`/`2.5`：

- `kotlinx.serialization`：`1.9.0` 对应 Kotlin `2.2.0`，`1.10.0` 面向 Kotlin `2.3.0`，`1.13.0` 基于 Kotlin `2.4.10`（[kotlinx.serialization Releases](https://github.com/Kotlin/kotlinx.serialization/releases)）。
- `prof18/RSS-Parser`：`6.2.0` 构建升级至 Kotlin `2.4.21`（[RSS-Parser Releases](https://github.com/prof18/RSS-Parser/releases)）。
- `Coil 3`：`3.7.0` 将最低 Kotlin 语言版本提升至 `2.3` 并使用 Kotlin `2.5.0` 构建（[Coil Releases](https://github.com/coil-kt/coil/releases)）。
- `MohamedRejeb/Ksoup`：`0.7.0` 要求 Kotlin `2.5.x`（[Ksoup Releases](https://github.com/MohamedRejeb/Ksoup/releases)）。

因此，**若项目暂保持 `kotlin = "2.2.10"`**，接入上述 Kotlin 库时必须挑选对应 Kotlin `2.2`/`2.3` 兼容版本并经 Gradle 实测编译通过；若计划直接采用生态最新版本（如 `Coil 3.7.0`、`kotlinx.serialization 1.13.0`），建议先行评估升级工程 Kotlin 版本。

---

## 1. Feed 解析库对比（RSS 2.0 / Atom 1.0 / JSON Feed 1.1）

### 1.1 候选方案横向对比

| 方案 / Artifact | 最新版本与维护状态 | 格式支持（RSS 2.0 / Atom 1.0 / JSON Feed 1.1） | 底层解析与 Android 兼容性 | 真实世界脏数据与命名空间能力 | 依赖与包体特征 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`com.prof18.rssparser:rssparser`** ([GitHub](https://github.com/prof18/RSS-Parser)) | **`6.2.0`**，活跃维护（KMP 路线）([Releases](https://github.com/prof18/RSS-Parser/releases)) | RSS / Atom / RDF：**支持**；JSON Feed：**不支持** | Android/JVM 使用 OkHttp 网络层；6.x 面向 KMP 引入多平台 XML 支持（详见 1.2 节说明）；`6.2.0` 升级至 Kotlin `2.4.21` | 支持编码自动推断与自定义 `Charset`、`6.2.0` 支持畸形源 HTML 命名实体解码与全量 `media:content`（`rawMediaContents`）、`content:encoded`、`dc:creator`、`itunes:*`、`youtube:*`；但 `pubDate` 仅返回原始 `String?`、**不内置日期解析与 `xml:base` 相对 URL 解析** | 引入 KMP 运行时与网络/XML 依赖（未直接测得精确 AAR/DEX 体积） |
| **`com.rometools:rome`** + `rome-modules` ([GitHub](https://github.com/rometools/rome)) | **`2.2.0`**（2026-12-23），持续维护（Java 8+）([Releases](https://github.com/rometools/rome/releases)) | RSS 0.90–2.0 / Atom 0.3–1.0：**支持**；JSON Feed：**不支持** | 依赖 `org.jdom:jdom2` + `javax.xml.parsers`；Android 上存在 `rome.properties` 类加载问题（[#335](https://github.com/rometools/rome/issues/335)）、JDOM2 遗留包袱（[#537](https://github.com/rometools/rome/issues/537)）及需配置 R8/ProGuard 反射保活规则 | 规范覆盖最全（`rome-modules` 含 MediaRSS、iTunes、Dublin Core、Content），日期解析成熟，但对部分非标准 XML/脏数据较严格，扩展定制需覆写属性文件与反射注册 | 需同时引入 `rome`、`rome-utils`、`rome-modules`、`jdom2`、`slf4j-api`，重型 JVM 风格依赖树 |
| **`com.apptasticsoftware:rssreader`** ([w3stling/rssreader](https://github.com/w3stling/rssreader)) | **`3.12.0`**，活跃维护（Java 11+）([Releases](https://github.com/w3stling/rssreader/releases)) | RSS / Atom：**支持**；JSON Feed：**不支持** | **不兼容 Android 原生环境**：内置使用 `javax.xml.stream`（StAX）与 `java.net.http.HttpClient`，两者均不包含在 Android SDK 核心运行库中（[Android 开发者文档](https://developer.android.com/develop/connectivity/network-ops/xml)） | 面向标准 JVM 服务端设计，需自行补齐 StAX 实现且无法直接复用内置 `HttpClient` | 服务端零三方依赖，但 Android 端无法开箱即用 |
| **`com.github.ivanisidrowu:KtRssReader`** ([GitHub](https://github.com/ivanisidrowu/KtRssReader)) | **`2.2.4`**，未归档但聚焦窄场景 ([Releases](https://github.com/ivanisidrowu/KtRssReader/releases)) | RSS 2.0 / iTunes / Google Play：**支持**；Atom / JSON Feed：**不支持** | Android/Kotlin 原生 | 仅覆盖 RSS 2.0 与播客标签，缺乏 Atom 1.0 与 JSON Feed 1.1 支持 | 较轻量，但不满足通用阅读器格式需求 |
| **`com.einmalfel:earl`** ([einmalfel/Earl](https://github.com/einmalfel/Earl)) | **`1.2.0`**，长期停滞/静态维护 | RSS / Atom：**支持**；JSON Feed：**不支持** | 基于 Android `XmlPullParser` | 早期 Android 库，缺乏现代命名空间维护与 JSON Feed 支持 | 轻量但已过时 |
| **自研轻量解析层**（Android `XmlPullParser` + `kotlinx-serialization-json`） | 随工程完全可控 | RSS 2.0 / Atom 1.0 / JSON Feed 1.1：**全覆盖** | `android.util.Xml` 自 API 1 内置（[Android Reference](https://developer.android.com/reference/android/util/Xml)）；`kotlinx-serialization-json` 官方 Kotlin 库（Kotlin `2.2.10` 对应 `1.9.0`） | 完全按需求针对性容错：HTTP `Content-Type`/BOM/XML prolog 编码嗅探、多格式脏日期降级、`xml:base` 与相对 URL 解析、CDATA 与全主流扩展命名空间按需映射 | XML 侧 **零新增依赖**；JSON 侧复用 `kotlinx-serialization-json`（通用序列化基础设施） |

### 1.2 重点候选深度评估

#### 1) `prof18/RSS-Parser`（`com.prof18.rssparser:rssparser:6.2.0`）
- **优势**：Kotlin-first API（`RssChannel` / `RssItem`），支持协程取消（`6.2.0` 起取消协程会同时取消抓取与解析，PR #350）、支持 HTML 命名实体容错解码（PR #351）、完整提取 `media:content` 列表（`rawMediaContents`，PR #344）、`content:encoded`、`dc:creator`、`itunes:*` 与 YouTube `media:group` 元数据（[RSS-Parser Releases](https://github.com/prof18/RSS-Parser/releases)、[RSS-Parser README](https://github.com/prof18/RSS-Parser)）。
- **局限（对 Loomfeed 的关键短板）**：
  1. **不支持 JSON Feed 1.1**：仍需额外自研 JSON Feed 解析与统一领域模型映射层。
  2. **网络与解析耦合边界不理想**：其核心入口 `getRssChannel(url)` 内部封装了网络请求，若 Loomfeed 需要精细控制 `ETag`/`Last-Modified`、`304 Not Modified`、`301`/`308` 永久重定向回写及自定义 HTTP 编码探测，只能改调 `parse(rawRssFeed: String)`——这迫使应用层仍要自己完成字节流编码检测，并失去直接流式解析 `InputStream` 的内存优势。
  3. **日期与相对路径未标准化**：`RssItem.pubDate` 为原始 `String?`，不负责多格式日期解析，也不处理 Atom `xml:base` 与正文/链接相对路径解析。
  4. **Kotlin 基线与内部实现演进**：`6.2.0` 构建依赖已升级至 Kotlin `2.4.21`（[RSS-Parser 6.2.0 Release](https://github.com/prof18/RSS-Parser/releases)），与 Loomfeed 当前 `kotlin = "2.2.10"` 存在元数据版本跨代不兼容风险。另注：其 6.x 在向 JS/Wasm 全平台演进过程中同时涉及 `AndroidXmlParser`（基于 `XmlPullParser`）与 `io.github.pdvrieze.xmlutil` 依赖，Android 端 `6.2.0` 精确传递依赖树建议以 Gradle 实际解析结果为准。

#### 2) `rometools/rome`（`com.rometools:rome:2.2.0`）
- **优势**：Java 生态最老牌的 RSS/Atom 套件，2026 年 12 月仍有 `2.1.2`（12-15）与 `2.2.0`（12-23）更新，Java 8+ 兼容，结合 `rome-modules` 对各类历史 RSS 变体和扩展模块覆盖度极高（[ROME Releases](https://github.com/rometools/rome/releases)）。
- **在 Android 上的结构性问题**：
  1. **DOM 内存模型与 JDOM2 依赖**：基于 `org.jdom:jdom2` 构建完整 DOM 树而非流式 pull 解析，内存占用远高于 `XmlPullParser`；官方已在探讨移除 JDOM2（[Issue #537](https://github.com/rometools/rome/issues/537)）。
  2. **`javax.xml` / `java.beans` 生态差异**：Android 缺少桌面 JDK 的完整 `java.beans` 包，且内置 `javax.xml.parsers`（SAX/DOM）实现与 OpenJDK 存在特性差异；ROME 核心虽通过自有 `com.rometools.rome.feed.impl` 规避了大部分 `java.beans` 硬依赖，但仍高度依赖反射加载与 `rome.properties` 类路径配置。
  3. **Android 打包与混淆成本**：在 Android 上加载自定义 `rome.properties` 容易踩类加载器陷阱（[Issue #335](https://github.com/rometools/rome/issues/335)），且在开启 R8 优化（`app/build.gradle.kts` 已开启 release `optimization`）时，必须手动维护 `com.rometools.rome.feed.synd.impl.**`、`com.rometools.rome.io.impl.**` 等保活规则及 `-dontwarn javax.xml.stream.**` 等告警抑制。
  4. **无 JSON Feed 支持**，且需引入 `rome` + `rome-utils` + `rome-modules` + `jdom2` + `slf4j-api`。

#### 3) 自研轻量解析层（推荐）：关键协议与脏数据处理要点
基于 Android 原生 `android.util.Xml.newPullParser()`（KXML2 流式实现，零额外依赖，[XmlPullParser Reference](https://developer.android.com/reference/org/xmlpull/v1/XmlPullParser)）处理 RSS 2.0 / Atom 1.0，配合 `org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0`（与 Kotlin `2.2.10` 对齐，[kotlinx.serialization Releases](https://github.com/Kotlin/kotlinx.serialization/releases)）处理 JSON Feed 1.1，可将核心解析代码控制在可读、可单测、完全契合领域模型的数百行范围内。设计时必须显式覆盖以下真实世界脏数据与规范细节：

1. **字符编码探测（非 UTF-8 源）**：
   - 优先级建议：BOM 检测（UTF-8 / UTF-16BE / UTF-16LE）→ HTTP `Content-Type` header 中的 `charset` → XML 声明 `<?xml version="1.0" encoding="..."?>` 预读（如 `GBK`、`GB18030`、`ISO-8859-1`、`Shift_JIS`、`Windows-1252`）→ 兜底 `UTF-8`。
   - `XmlPullParser.setInput(InputStream, null)` 会尝试自动识别 XML 编码，但面对服务器响应头与 XML prolog 不一致或声明了非标别名时，在字节流前部 `peek` 并显式构造 `InputStreamReader(stream, resolvedCharset)` 更可控。
2. **XML 命名空间与常见扩展映射**：
   - 启用 `parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)`，同时对未声明 `xmlns` 的畸形源做好前缀/本地名兜底：
     - **RSS 2.0**（[RSS 2.0 Spec](https://www.rssboard.org/rss-specification)）：`<channel>` / `<item>` 下的 `title`、`link`、`description`、`pubDate`、`guid`（注意 `isPermaLink`）、`author`、`category`、`enclosure`。
     - **Atom 1.0**（[RFC 4287](https://datatracker.ietf.org/doc/html/rfc4287)）：`<feed>` / `<entry>` 下的 `id`、`title`、`updated`、`published`、`summary`、`content`（区分 `type="text" | "html" | "xhtml"`）、`link`（优先 `rel="alternate"` 或省略 `rel`）、`author/name`。
     - **Content 模块**（`http://purl.org/rss/1.0/modules/content/`）：`content:encoded`（优先于 `description` 作为全文正文）。
     - **Dublin Core**（`http://purl.org/dc/elements/1.1/`）：`dc:creator`（RSS 2.0 常见作者字段）、`dc:date`（ISO 8601 日期兜底）。
     - **Media RSS**（[Media RSS Spec](https://www.rssboard.org/media-rss)，`http://search.yahoo.com/mrss/`）：`media:content`（`url`、`medium`、`type`、`width`、`height`）、`media:thumbnail`、`media:group`。
     - **iTunes Podcast**（`http://www.itunes.com/dtds/podcast-1.0.dtd`）：`itunes:image`（`href`）、`itunes:author`、`itunes:summary`、`itunes:duration`。
3. **CDATA 与畸形 HTML 实体**：
   - `XmlPullParser.nextText()` 能透明拼接普通文本与 `<![CDATA[...]]>`；若需应对流中未转义的 HTML 命名实体（如 `&nbsp;`、`&mdash;`、`&copy;`）导致严格 XML 解析中断，可在预处理器或流过滤层将未知 HTML 实体转为数字字符引用或按需回退宽松解析。
4. **相对 URL 与 Atom `xml:base`**：
   - RFC 4287 第 2 节规定 Atom 任意元素均可携带 `xml:base` 属性并按 RFC 3986 向下继承解析相对引用（[RFC 4287](https://datatracker.ietf.org/doc/html/rfc4287)）。
   - 解析器需维护一个 `baseUri` 栈：初始值取 HTTP 最终重定向 URL（`response.request.url`），进入带 `xml:base` 的标签时压栈 `parentBase.resolve(xmlBase)`，退出时弹栈；所有 `link`、`enclosure`、图片 URL 均基于当前栈顶解析为绝对 URL。
5. **非标日期解析（配合 `java.time` 脱糖）**：
   - RSS 2.0 规范要求 RFC 822（[RSS 2.0 Spec](https://www.rssboard.org/rss-specification)），Atom 1.0 与 JSON Feed 1.1 要求 RFC 3339（[RFC 4287](https://datatracker.ietf.org/doc/html/rfc4287)、[JSON Feed 1.1](https://www.jsonfeed.org/version/1.1/)）。
   - 真实源常见脏数据：2 位年份、非标准时区缩写（`EST`/`PST`/`CST`/`GMT+8`）、缺失星期或秒数、空格分隔的 `yyyy-MM-dd HH:mm:ss`、中文日期或缺少时区偏移。启用 core library desugaring 后，可在 API 24+ 统一使用 `java.time.format.DateTimeFormatter` 构建有序降级解析器链（`RFC_1123_DATE_TIME` → `ISO_OFFSET_DATE_TIME` → 自定义宽容模式）。
6. **JSON Feed 1.1 规范要点**（[JSON Feed 1.1 Spec](https://www.jsonfeed.org/version/1.1/)）：
   - 配置 `Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }`。
   - 需同时兼容 1.1 的数组字段 `authors`（顶层与 item 级，含 `name`/`url`/`avatar`）与 1.0 遗留单数对象 `author`；支持 `content_html`、`content_text`、`summary`、`date_published`、`date_modified`、`image`/`banner_image`、`attachments`。

---

## 2. 网站主页自动发现与 HTML 解析

### 2.1 协议规范与发现规则

1. **订阅源 `<link>` 自动发现**：
   - WHATWG HTML Living Standard 第 4.6.8.1 节定义：`<link rel="alternate">` 且 `type` 为 `application/rss+xml` 或 `application/atom+xml` 表示订阅源，文档树序首个匹配项为默认订阅源（[HTML Standard: alternate](https://html.spec.whatwg.org/multipage/links.html#link-type-alternate)）。
   - JSON Feed 1.1 规范新增专用 MIME 类型 `application/feed+json`，建议自动发现优先识别 `application/feed+json` 并兼容历史 `application/json`（[JSON Feed 1.1 Spec](https://www.jsonfeed.org/version/1.1/)）。
   - 注意真实网页中 `rel` 可能包含多个空格分隔令牌（如 `rel="alternate feed"`），应按令牌匹配而非全等匹配；`type` 可能附带参数（如 `application/rss+xml; charset=utf-8`），需先剥离 `;` 后参数并忽略大小写。
2. **Favicon 发现**：
   - WHATWG HTML Living Standard 第 4.6.8.9 节定义 `<link rel="icon">` 及其 `sizes` 属性（[HTML Standard: icon](https://html.spec.whatwg.org/multipage/links.html#link-type-icon)）。
   - 实践中需按优先级采集 `rel~="icon"`（覆盖 `icon` 与 `shortcut icon`）、`rel="apple-touch-icon"`，结合 `sizes` 挑选合适尺寸，若均缺失则回退站点根路径 `/favicon.ico`。
3. **相对路径解析**：
   - 必须以 **HTTP 重定向后的最终页面 URL** 为默认 `baseUri`，并尊重 HTML `<head>` 内可能存在的 `<base href="...">` 标签。

### 2.2 HTML 解析库对比

| 方案 / Artifact | 最新版本 | 定位与核心能力 | 相对路径与编码处理 | `minSdk = 24` 与 Kotlin `2.2.10` 兼容性 | 结论 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`org.jsoup:jsoup`** ([jsoup.org](https://jsoup.org/)) | **`1.24.1`** ([Releases](https://github.com/jhy/jsoup/releases)) | 成熟 Java HTML5 DOM + CSS 选择器 + `StreamParser`（混合流式/DOM 解析，可在解析完 `<head>` 后立即停止，避免解析巨大 `<body>`）([jsoup.org](https://jsoup.org/)) | 原生支持 `element.attr("abs:href")` / `absUrl("href")`（自动结合 `baseUri` 与 `<base href>`）；`Jsoup.parse(InputStream, charsetName, baseUri)` 自动识别 BOM 与 `<meta charset>` ([jsoup.org](https://jsoup.org/)) | 零运行时依赖，纯 Java 字节码**不受 Kotlin 元数据版本限制**；但官方明确要求 Android 项目开启 **core library desugaring（NIO 规范）** 以兼容 Java 8+ / `java.nio` API（[jsoup.org](https://jsoup.org/)） | **首选推荐** |
| **`com.fleeksoft.ksoup:ksoup`** ([GitHub](https://github.com/fleeksoft/ksoup)) | **`0.2.6`**（2026-02-19，对齐 `jsoup 1.22.1`）([Releases](https://github.com/fleeksoft/ksoup/releases)) | Jsoup 的 KMP Kotlin 移植版，API 与 Jsoup 基本一致；I/O 拆分为 `ksoup-kotlinx` / `ksoup-okio`，网络为 `ksoup-network`（基于 Ktor 3） | 复用 Jsoup 逻辑，支持 `absUrl` | `0.2.6` 基于 Kotlin `2.3.10` 编译（落在 Kotlin `2.2.10` 的 N+1 兼容边界内），`minSdk` 历史上受内部 IO 模块影响升至 23（满足 `minSdk 24`）；但在纯 Android 工程中引入 KMP 移植版属于额外间接层且版本落后于上游 Jsoup | 仅 KMP 项目值得考虑，纯 Android 不如直接用 Jsoup |
| **`com.mohamedrejeb.ksoup:ksoup-html`** ([GitHub](https://github.com/MohamedRejeb/Ksoup)) | **`0.7.0`** ([Releases](https://github.com/MohamedRejeb/Ksoup/releases)) | 极轻量 KMP SAX 回调式 HTML 解析器与实体编解码库（`ksoup-entities`） | **无 DOM、无 CSS 选择器、无内置 `<base>` 感知的相对 URL 解析与流编码探测**，均需手写状态机 | `0.7.0` 要求 **Kotlin `2.5.x`**，与 `kotlin = "2.2.10"` 不兼容 | 不推荐用于自动发现 |

### 2.3 Jsoup 落地细节与 `desugar_jdk_libs_nio` 配置

- **仅解析 `<head>` 降低内存与 CPU 开销**：对于首页 HTML 动辄数 MB 的现代站点，可优先使用 Jsoup 的 `StreamParser` 配合 `OkHttp` 返回的字节流，在遇到 `</head>` 后立即停止读取与解析（[jsoup StreamParser 文档](https://jsoup.org/)）。同时禁用 Jsoup 自带网络模块（不调用 `Jsoup.connect()`），统一经由全局 `OkHttpClient` 抓取并传入 `response.request.url.toString()` 作为 `baseUri`。
- **开启 Core Library Desugaring（NIO）**：依据 Android 官方文档，`com.android.tools:desugar_jdk_libs_nio` 最新版本为 **`2.1.5`**，完整包含 `java.nio`、`java.time`、`java.util.stream` 与 `java.util.function`（[Android Java 8+ API Desugaring 文档](https://developer.android.com/studio/write/java8-support)、[google/desugar_jdk_libs](https://github.com/google/desugar_jdk_libs)）。在 `app/build.gradle.kts` 中开启后，同时满足 Jsoup 的 NIO 需求与 Feed 日期解析对 `java.time` 在 API 24–25 的兼容性需求。

---

## 3. OPML 1.0/2.0 解析与生成

### 3.1 现有 Kotlin/Java OPML 库核查

| 库 / Artifact | 维护状态与版本 | Android 适配评估 |
| :--- | :--- | :--- |
| **`com.rometools:rome-opml`** ([rometools/rome](https://github.com/rometools/rome)) | 随主仓库发布（`2.1.2` / `2.2.0`） | 强依赖 ROME 核心与 `jdom2`，若 Feed 解析已不采用 ROME，仅为 OPML 引入整套 JDOM2/反射体系得不偿失。 |
| **`be.ceau:opml-parser`** ([mdewilde/opml-parser](https://github.com/mdewilde/opml-parser)) | Maven 最新 `3.1.0`（面向标准 Java 8+） | 轻量 Java OPML 读写库，主要面向标准 JVM，低频维护；在 Android 上相比直接调用内置 `XmlPullParser`/`XmlSerializer` 并无实质收益，反而增加第三方维护依赖。 |
| **原生 Kotlin/Android OPML 库** | 生态无公认主流维护库 | 社区阅读器普遍直接基于 `XmlPullParser` / `XmlSerializer` 自研（通常约 150–250 行代码）。 |

### 3.2 OPML 2.0 规范核心要求与内置 API 实现细节

根据官方 **OPML 2.0 规范**（[OPML 2.0 Specification](http://opml.org/spec2.opml)），订阅列表文档结构为 `<opml version="2.0"><head>...</head><body><outline .../></body></opml>`。使用 Android 内置 `android.util.Xml.newPullParser()` 与 `android.util.Xml.newSerializer()`（API 1+ 零依赖，[android.util.Xml](https://developer.android.com/reference/android/util/Xml)、[XmlSerializer](https://developer.android.com/reference/org/xmlpull/v1/XmlSerializer)）实现时，必须处理以下规范与野生文件细节：

1. **核心属性与兼容容错**：
   - **`text`**：OPML 2.0 规定所有 `<outline>` 必须包含 `text` 属性（[OPML 2.0 Spec](http://opml.org/spec2.opml)）；但野生 OPML 1.0 文件可能缺失 `text` 而仅有 `title`。导入时应采用 `title.ifBlank { text }` 或 `text.ifBlank { title }` 互为回退；导出时同时写入 `text` 与 `title` 以最大化跨阅读器兼容。
   - **`type="rss"`**：OPML 2.0 约定订阅项 `type` 通常设为 `"rss"`（即使实际是 Atom 或 JSON Feed）；但野生文件常见 `type="atom"`、`type="link"` 或完全省略 `type`。**导入判定是否为订阅源应以是否存在非空 `xmlUrl` 为准，而非强校验 `type == "rss"`**。
   - **`xmlUrl` 与 `htmlUrl`**：规范为驼峰命名，但野生文件常见大小写差异（如 `xmlurl`、`htmlurl`），解析属性时建议遍历 `attributeCount` 按 `equals(..., ignoreCase = true)` 查找。
2. **多层嵌套 `<outline>`（分组/文件夹）**：
   - 规范允许 `<outline>` 任意层级嵌套。导入时用递归或路径栈维护分组层级：无 `xmlUrl` 且含子 `<outline>` 的节点视为分组；若某 `<outline>` 既含 `xmlUrl` 又有子节点，需保留该订阅并继续遍历其子节点，避免静默丢数据。
   - 若 Loomfeed 数据模型仅支持单层文件夹，导入多层嵌套时应定义确定性扁平化策略（如保留最深层分组名或以 `"/"` 拼接路径）。
3. **字符编码与 XML 转义**：
   - **导入**：复用 Feed 模块的编码嗅探逻辑（BOM / XML prolog / 兜底 UTF-8），不要硬编码假设所有外部 OPML 均为 UTF-8（部分旧客户端导出为 UTF-16 或 GBK）。
   - **导出**：统一使用 `serializer.setOutput(outputStream, "UTF-8")` 与 `serializer.startDocument("UTF-8", true)`，可启用缩进特性 `serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true)`；`XmlSerializer.attribute()` 会自动转义 `&`、`<`、`>`、`"` 等 XML 特殊字符。
4. **`KXmlSerializer` 非法控制字符崩溃陷阱（必防）**：
   - XML 1.0 规范仅允许 `#x9`（`\t`）、`#xA`（`\n`）、`#xD`（`\r`）以及 `[#x20-#xD7FF]`、`[#xE000-#xFFFD]`、`[#x10000-#x10FFFF]`（[W3C XML 1.0 Char](https://www.w3.org/TR/xml/#charsets)）。
   - Android 底层 `com.android.org.kxml2.io.KXmlSerializer` 在遇到非法低位控制字符（如从脏 Feed 标题入库的 `U+0000` 或其他 `< 0x20` 不可见字符）时会直接抛出 `IllegalArgumentException: Illegal character`。导出 OPML 前，**必须对所有写入属性的字符串执行 XML 1.0 合法字符清洗过滤**。

---

## 4. HTTP 客户端选型与 Coil 3 共享策略

### 4.1 `OkHttp` vs `Ktor Client` 核心维度对比

| 对比维度 | `OkHttp`（`4.12.1` 稳定末代线 / `5.5.1` 活跃主线） | `Ktor Client`（最新 `3.6.3`：`OkHttp` 引擎 vs `Android` 引擎） |
| :--- | :--- | :--- |
| **最新版本与平台基线** | `4.12.1`（4.x 稳定线）；`5.5.1`（2026-10-23 发布，含 ECH 支持、DNS API 升级、`cacheUrlOverride`、拆分 `okhttp-android`/`okhttp-jvm` 等），均要求 Android API 21+（[OkHttp Releases](https://github.com/square/okhttp/releases)） | `3.6.3`（2026-12-17 发布，[Ktor Releases](https://github.com/ktorio/ktor/releases)）。`Android` 引擎底层基于 `HttpURLConnection`（支持低版本 Android）；生产级 HTTP/2 与连接池在 Android 上仍需使用 `ktor-client-okhttp`（[Ktor Client Engines](https://ktor.io/docs/client-engines.html)） |
| **条件请求与 HTTP 缓存**（`ETag` / `Last-Modified` / `304`） | 既支持通过 `Cache` + `CacheInterceptor` 自动生成 `If-None-Match`/`If-Modified-Since` 并合并 `304` 响应（[OkHttp Source](https://github.com/square/okhttp)），也支持**不挂磁盘缓存、由应用层数据库持久化 `etag`/`lastModified` 手动发请求头并直接收到 `304 Not Modified`**（最契合 RSS 轮询场景） | 内置 `HttpCache` 插件支持内存缓存及 `FileStorage` 持久化缓存（[Ktor Caching](https://ktor.io/docs/client-caching.html)），亦可手动附带条件请求头处理 `304`；但额外引入一套独立于 OkHttp 的缓存抽象层 |
| **重定向追踪**（`301`/`302`/`307`/`308`） | **极佳**：`response.request.url` 返回最终 URL；沿 **`response.priorResponse` 链表**可逐跳检查中间状态码，精准识别永久重定向（`301`/`308`）以更新数据库中的 `feedUrl`，同时对临时重定向（`302`/`307`）保持原 URL 不变（[OkHttp](https://github.com/square/okhttp)） | `response.call.request.url` 可获取最终 URL；但默认自动跳转后的最终 `HttpResponse` 不提供类似 `priorResponse` 的链式属性，需通过全局订阅 `HttpRedirect.HttpResponseRedirect` 事件（[Ktor HttpRedirect API](https://api.ktor.io/)）并按请求关联，或设 `followRedirects = false` 手动逐跳循环 |
| **Gzip / Brotli 解压** | **原生透明 Gzip**（`BridgeInterceptor` 在调用方未手动设置 `Accept-Encoding` 时自动添加并解压）；官方提供 **`com.squareup.okhttp3:okhttp-brotli`**（`BrotliInterceptor`），一行添加即可同时支持 `br` 与 `gzip`（[OkHttp](https://github.com/square/okhttp)） | `ktor-client-encoding` 的 `ContentEncoding` 插件默认内置 **`gzip` 与 `deflate`**，客户端**未开箱内置 Brotli**，需通过 `customEncoder()` 自行集成解码器或在底层 OkHttp 引擎中叠加 `BrotliInterceptor`（[Ktor ContentEncoding](https://ktor.io/docs/client-content-encoding.html)） |
| **连接池与协程取消** | 单例 `OkHttpClient` 维护统一 `ConnectionPool` 与 `Dispatcher`，通过 `newBuilder()` 派生变体共享同一连接池（[OkHttp](https://square.github.io/okhttp/)）；官方 **`okhttp-coroutines`** 提供 `Call.executeAsync()` 挂起扩展，协程取消时自动 `call.cancel()`（4.x 亦可约 15 行 `suspendCancellableCoroutine` 封装） | 原生 `suspend` API，协程结构化取消体验极佳；但使用 `ktor-client-okhttp` 时，连接池底层仍由 `OkHttpClient`（可通过 `engine { preconfigured = okHttpClient }` 注入）管理（[Ktor Client Engines](https://ktor.io/docs/client-engines.html)） |
| **与 Coil 3 共享底层客户端** | **无缝零冗余**：直接接入 `io.coil-kt.coil3:coil-network-okhttp`，通过 `OkHttpNetworkFetcherFactory(callFactory = { coilOkHttpClient })` 复用同一 `ConnectionPool` 与 `Dispatcher`（[Coil Network Docs](https://coil-kt.github.io/coil/network/)） | 需接入 `io.coil-kt.coil3:coil-network-ktor3`（`KtorNetworkFetcherFactory(httpClient = { ktorClient })`），在 Android 上形成「Coil → Ktor → OkHttp」双层包装，增加依赖体积与排障链路 |

### 4.2 为什么纯 Android 项目首选 `OkHttp` 而非 `Ktor Client`

1. **避免双层封装开销**：Loomfeed 是纯 Android 应用（非 KMP），在 Android 上 Ktor 的 `Android` 引擎基于 `HttpURLConnection`，要获得 HTTP/2 多路复用、成熟连接池与完整拦截器能力仍必须使用 `ktor-client-okhttp`。直接使用 `OkHttp` 省去了 Ktor Client 这一层跨平台抽象及其传递依赖。
2. **订阅源同步核心需求天然契合 OkHttp**：
   - **永久重定向回写**：RSS/Atom 客户端规范实践要求在遇到 `301 Moved Permanently` 或 `308 Permanent Redirect` 时持久化新订阅 URL，而 `302`/`307` 不应覆盖原地址；OkHttp 的 `response.priorResponse` 链表在单次请求上下文内即可完成完整跳转链审计，无跨请求事件关联复杂度。
   - **条件请求与数据库状态一致**：Feed 同步周期可能跨越数天且随时受磁盘缓存淘汰影响，**不应把条件请求状态仅托付给 HTTP 磁盘缓存**；推荐将 `etag` 与 `lastModified` 持久化在订阅源数据库表中，每次轮询手动附加 `If-None-Match` / `If-Modified-Since`，收到 `304 Not Modified` 直接短路跳过 XML/JSON 解析与入库，节省流量、电量与 CPU。
   - **Brotli 省流**：大量现代博客（Cloudflare、CDN 托管站点）默认支持 Brotli，引入官方 `okhttp-brotli`（`BrotliInterceptor`）即可直接享受更高压缩比，且不破坏 Gzip 透明解压。

### 4.3 与 Coil 3 共享 `OkHttpClient` 的最佳实践

依据 Coil 3 官方网络文档（[Coil 3 Network](https://coil-kt.github.io/coil/network/)）：

1. **模块化依赖**：Coil 3 默认不包含网络层，Android 端接入 `io.coil-kt.coil3:coil-network-okhttp`。
2. **禁止与 Coil 重复挂接 OkHttp `Cache`**：Coil 2.x/3.x 使用自有基于 Okio 的 `DiskCache` 管理图片磁盘缓存，官方文档明确建议**不要在提供给 Coil 的 `OkHttpClient` 上配置 OkHttp `Cache`**；若需要遵循服务端 `Cache-Control` 策略，应选用官方 `coil-network-cache-control` 中的 `CacheControlCacheStrategy`。
3. **基于 `newBuilder()` 的单池多配置模式**：
   - 应用全局创建唯一基础 `baseOkHttpClient`（配置合理的超时、`ConnectionPool`、统一 `User-Agent` 拦截器，**不配置 OkHttp `Cache`**）。
   - **Feed / HTML 抓取客户端**：`baseOkHttpClient.newBuilder().addInterceptor(BrotliInterceptor).build()`——共享同一 `ConnectionPool` 与 `Dispatcher`，专注 Feed 与自动发现请求。
   - **Coil 3 图片加载器**：通过 `OkHttpNetworkFetcherFactory(callFactory = { baseOkHttpClient })` 注入基础客户端（不带 OkHttp `Cache`，避免图片流经过多余的 Brotli/应用级文本拦截器）。
4. **OkHttp `4.12.1` vs `5.5.1` 选型建议（结合 Kotlin `2.2.10` 与 Coil 3）**：
   - Coil `3.7.0` 默认传递依赖仍对齐 **`OkHttp 4.12.1`**，且其自身将最低 Kotlin 语言版本提升至 `2.3`（使用 Kotlin `2.5.0` 构建，[Coil 3.7.0 Release](https://github.com/coil-kt/coil/releases)）。
   - 若 Loomfeed 保持 `kotlin = "2.2.10"`，需在 Gradle 接入阶段实测确认：① `OkHttp 5.5.1`（含 `okhttp-coroutines`、`okhttp-brotli`）与 Kotlin `2.2.10` 的元数据兼容性；② 选用与 Kotlin `2.2.10` 兼容的 Coil `3.x` 版本并与所选 OkHttp 版本共同验证。若发现 `OkHttp 5.5.1` 元数据版本超前，可先采用 `OkHttp 4.12.1` + 约 15 行 `suspendCancellableCoroutine` 封装，待升级项目 Kotlin 后再平滑迁移至 `OkHttp 5.x`。

---

## 5. 无法从一手公开文档直接核实的细节（接入前待实测项）

1. **精确包体开销（APK / DEX 增量）**：上述库在 AGP `9.5.3` + Loomfeed `app/build.gradle.kts` 已启用的 release R8 `optimization` 下的精确 DEX 方法数与 APK 增量，无法从官方文档直接获知，需在集成后通过 APK Analyzer / `assembleRelease` 实测。
2. **部分最新 Artifact 在 Kotlin `2.2.10` 下的 `.module` 精确元数据版本**：
   - `OkHttp 5.5.1` 与 `Ktor 3.6.3` 的公开 Release Notes 未明文列出内嵌的精确 Kotlin metadata 版本（如是否显式通过 `languageVersion`/`apiVersion` 向下锁定），接入前需在当前工程执行一次 Gradle 编译验证。
   - Coil `3.7.0` 已明确要求最低 Kotlin 语言版本 `2.3`（不兼容 `2.2.10`），若暂不升级 Kotlin，需进一步查核 Coil `3.6.x` / `3.5.x` / `3.3.x` 中最后一个支持 Kotlin `2.2` 语言版本的具体版本号。
3. **`prof18/RSS-Parser 6.2.0` 的 Android 传递依赖细节**：公开 Release Notes 提到 `6.2.0` 同时更新了 `okhttp3`、`ktor`、`kotlinx-serialization-core` 与 `xmlutil`，其 Android 变体是否仅依赖 `okhttp` + `XmlPullParser` 还是也会拉入 `xmlutil` 传递依赖，需直接检查 Maven Central POM/Gradle metadata（仅在重新考虑引入该库时需核实）。
4. **`coil-network-okhttp` 与 `OkHttp 5.5.1` 组合实测**：Coil `3.7.0` 默认仍基于 `OkHttp 4.12.1` 发布，历史上 `coil-kt/coil` 仓库出现过 OkHttp 5.x 适配问题讨论，若同时升级至 OkHttp `5.5.1` 需在真机/模拟器上验证图片加载与取消流程。

---

## 6. 一手权威参考来源

- **协议与标准规范**
  - RSS 2.0 Specification (RSS Advisory Board): https://www.rssboard.org/rss-specification
  - Media RSS Specification (RSS Advisory Board): https://www.rssboard.org/media-rss
  - Atom Syndication Format (IETF RFC 4287): https://datatracker.ietf.org/doc/html/rfc4287
  - JSON Feed Version 1.1 Specification: https://www.jsonfeed.org/version/1.1/
  - OPML 2.0 Specification: http://opml.org/spec2.opml
  - WHATWG HTML Living Standard — Link types (`alternate`, `icon`): https://html.spec.whatwg.org/multipage/links.html#link-types
  - W3C XML 1.0 Specification — Characters: https://www.w3.org/TR/xml/#charsets
- **Android 平台与 Kotlin 官方文档**
  - Android `android.util.Xml`: https://developer.android.com/reference/android/util/Xml
  - Android `org.xmlpull.v1.XmlPullParser`: https://developer.android.com/reference/org/xmlpull/v1/XmlPullParser
  - Android `org.xmlpull.v1.XmlSerializer`: https://developer.android.com/reference/org/xmlpull/v1/XmlSerializer
  - Android Parse XML Data Guide: https://developer.android.com/develop/connectivity/network-ops/xml
  - Android Java 8+ API Desugaring Support: https://developer.android.com/studio/write/java8-support
  - `google/desugar_jdk_libs` Repository: https://github.com/google/desugar_jdk_libs
  - Kotlin Metadata JVM Compatibility: https://kotlinlang.org/docs/kotlin-metadata-jvm.html
  - `Kotlin/kotlinx.serialization` Releases: https://github.com/Kotlin/kotlinx.serialization/releases
- **Feed / HTML / OPML 开源库**
  - `prof18/RSS-Parser` Repository & Releases: https://github.com/prof18/RSS-Parser & https://github.com/prof18/RSS-Parser/releases
  - `rometools/rome` Repository, Releases & Android Issues: https://github.com/rometools/rome , https://github.com/rometools/rome/releases , https://github.com/rometools/rome/issues/335 , https://github.com/rometools/rome/issues/537
  - `w3stling/rssreader` Repository & Releases: https://github.com/w3stling/rssreader & https://github.com/w3stling/rssreader/releases
  - `ivanisidrowu/KtRssReader` Repository & Releases: https://github.com/ivanisidrowu/KtRssReader & https://github.com/ivanisidrowu/KtRssReader/releases
  - `einmalfel/Earl` Repository: https://github.com/einmalfel/Earl
  - `jsoup` Official Site & Releases: https://jsoup.org/ & https://github.com/jhy/jsoup/releases
  - `fleeksoft/ksoup` Repository & Releases: https://github.com/fleeksoft/ksoup & https://github.com/fleeksoft/ksoup/releases
  - `MohamedRejeb/Ksoup` Repository & Releases: https://github.com/MohamedRejeb/Ksoup & https://github.com/MohamedRejeb/Ksoup/releases
  - `mdewilde/opml-parser` Repository: https://github.com/mdewilde/opml-parser
- **网络库与图片加载**
  - `square/okhttp` Docs & Releases: https://square.github.io/okhttp/ & https://github.com/square/okhttp/releases
  - Ktor Client Docs (`Engines`, `Caching`, `Redirect`, `ContentEncoding`): https://ktor.io/docs/client-engines.html , https://ktor.io/docs/client-caching.html , https://ktor.io/docs/client-redirect.html , https://ktor.io/docs/client-content-encoding.html
  - `ktorio/ktor` Releases: https://github.com/ktorio/ktor/releases
  - Coil 3 Network Docs & Releases: https://coil-kt.github.io/coil/network/ & https://github.com/coil-kt/coil/releases
