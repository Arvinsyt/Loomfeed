# Android 2026 工具链下的持久化、导航、依赖注入与基础能力调研

> **调研日期**：2026-12-28  
> **关联 Issue**：`Arvinsyt/Loomfeed#6`  
> **信息来源原则**：本文所有版本、API 与兼容性事实均以一手权威来源（Android Developers 官方文档与 Jetpack Release Notes、AOSP 源码配置、SQLite 官方规范、GitHub 官方 Releases/Issues 及各框架官方文档）为依据；无法从一手来源逐一核实的精确版本组合均在文中明确标注不确定点与验证方式。

---

## 0. 目标工程基线与工具链约束

根据仓库现有配置（`gradle/libs.versions.toml`、`app/build.gradle.kts`、`gradle/wrapper/gradle-wrapper.properties`、`gradle.properties`），Loomfeed 当前工程基线如下：

| 配置项 | 当前工程值 | 一手规范与影响说明 |
| :--- | :--- | :--- |
| **AGP** | `9.5.3` | AGP 9.0 起默认启用 **Built-in Kotlin** 与新 Public DSL（移除 `BaseExtension` 及旧 Variant API），模块无需再应用 `org.jetbrains.kotlin.android`；AGP 9.5 要求 Gradle `9.6.0` 并支持 API 37（[AGP 9.0 Release Notes](https://developer.android.com/build/releases/agp-9-0-0-release-notes)、[AGP Release Notes](https://developer.android.com/build/releases/gradle-plugin)、[Migrate to Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)）。 |
| **Gradle** | `9.6.0` | `gradle.properties` 已开启 `org.gradle.configuration-cache=true`、`org.gradle.caching=true`、`org.gradle.parallel=true`，新增 Gradle 插件必须兼容 Configuration Cache。 |
| **Kotlin** | `2.2.10` | 与 AGP 9.0 默认内置 KGP `2.2.10` 一致（[AGP 9.0 Release Notes](https://developer.android.com/build/releases/agp-9-0-0-release-notes)）。**关键影响**：多个 2026 下半年发布的 Kotlin 编译器插件与库（如 Koin Compiler Plugin、Metro 1.x、Coil 3.7.0、kotlinx.serialization 1.10+）已将最低 Kotlin 版本提升至 `2.2.20+` 或 `2.3+`。 |
| **Compose BOM** | `2026.02.01` | 对齐 Compose `1.10.4` 核心线；`app/build.gradle.kts` 已启用 `kotlin-compose` 插件与 `material3`。 |
| **AndroidX 基础库** | `core-ktx:1.20.0`、`lifecycle-runtime-ktx:2.11.1`、`activity-compose:1.13.0` | `lifecycle` 已在 `2.11.1`，可直接与 `lifecycle-viewmodel-navigation3:2.11.1` 对齐。 |
| **SDK / JDK** | `minSdk = 24`、`compileSdk = 37`、`targetSdk = 37`、Java 11 | `minSdk = 24` 意味着若直接依赖系统框架 SQLite，最低会遇到 Android 7.0 的 SQLite `3.9.2`。 |

### 2026 年底候选组件版本与基线兼容速查表

| 领域 | 候选方案 | 核实最新稳定版本（发布时间） | 与 AGP 9 + Built-in Kotlin + Kotlin `2.2.10` 兼容状态 |
| :--- | :--- | :--- | :--- |
| **持久化** | **AndroidX Room 3 (`androidx.room3`)** | `3.0.3`（2026-09-09；`3.1.0-rc01` 于 2026-12-18） | 官方纯 KSP + Kotlin-first；需配 KSP `2.3.1+`（支持 AGP 9 与 Kotlin `2.2.10+`）；精确 `9.5.3` + `2.2.10` 组合需本地构建核验。 |
| **持久化** | AndroidX Room 2 (`androidx.room`) | `2.8.5`（2026-09-09，维护分支） | 支持 KSP 与 `SQLiteDriver`，但无 `@Fts5` 注解。 |
| **持久化** | **SQLDelight** | `2.4.1`（2026-10-06） | `2.2/2.3` 存在 AGP 9 破坏（`#5940`/`#5989`/`#6078`），PR `#6139`/`#6140` 已推进至 `2.4.0+`；精确 `9.5.3` + Configuration Cache 需实测。 |
| **SQLite 驱动** | **AndroidX SQLite (`sqlite-bundled`)** | `2.7.1`（2026-09-09；`2.8.0-rc01` 于 2026-12-18） | 内置源码编译 SQLite，显式开启 `FTS5` 与 `LOAD_EXTENSION`，统一 API 24+ 行为。 |
| **分页** | **AndroidX Paging 3** | `3.5.3`（2026-10） | 与 `room3-paging` 及 Compose `LazyPagingItems` 原生配合。 |
| **偏好存储** | **AndroidX DataStore** | `1.3.0`（2026-10-21） | 无额外 Gradle 插件，`datastore-preferences` 零兼容负担。 |
| **导航** | **AndroidX Navigation 3** | `1.2.2`（2026-11-18） | 全面稳定；配 `lifecycle-viewmodel-navigation3:2.11.1` 与 `kotlinx-serialization-json:1.9.x`（适配 Kotlin 2.2）。 |
| **导航** | AndroidX Navigation 2 (`navigation-compose`) | `2.10.2`（2026-09-23） | 稳定但为上一代单页黑盒栈模型。 |
| **依赖注入** | **轻量手动 DI (`AppContainer`)** | AndroidX Lifecycle 内置 | **100% 兼容**，零插件、零 KSP、零增量构建成本。 |
| **依赖注入** | **Hilt (Dagger + AndroidX Hilt)** | Dagger `2.61`（2026-12）+ AndroidX Hilt `1.4.0`（2026-07-01） | `2.59+` 支持且要求 AGP 9；`2.60+` KSP 正式稳定（要求 KSP `2.3.9+`）；精确 `9.5.3` + `2.2.10` 组合需实测。 |
| **依赖注入** | **Koin** | `4.2.2`（2026）；`4.1.1`（旧 Kotlin 基线） | **不兼容警告**：`4.2.x` 及 `koin-compiler-plugin` 要求 **Kotlin `2.3.20+`**；Kotlin `2.2.10` 仅能退回 `4.1.x` 纯运行时 DSL。 |
| **依赖注入** | **Metro** | `1.6.1`（2026-12；`1.0.0` 于 2026-04） | **不兼容警告**：Kotlin `2.2.10` 仅兼容 pre-1.0 的 **`0.4.0–0.6.5`**；Metro `1.0+` 要求 **Kotlin `2.2.20+`**。 |
| **后台调度** | **AndroidX WorkManager** | `2.12.0`（2026-09-23） | 纯库依赖，完全兼容。 |
| **图片缓存** | **Coil 3** | `3.7.0`（最新稳定，需 Kotlin `2.3+`）；`3.6.3`（兼容 Kotlin `2.2.10` + AGP `9.4+`） | 模块化制品 `coil-compose` + `coil-network-okhttp`；维持 Kotlin `2.2.10` 时应锁定 `3.6.3`。 |

---

## 1. 本地持久化与简体中文关键词搜索

### 1.1 AndroidX Room（Room 3 vs Room 2.8）

2026 年 AndroidX Room 存在两条产品线（[Room 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/room3)、[Room 2.x Release Notes](https://developer.android.com/jetpack/androidx/releases/room)）：

1. **Room 3 (`androidx.room3`) — 当前官方主线**：
   - **版本状态**：`3.0.0` 于 2026-07-01 稳定发布，最新稳定补丁版为 **`3.0.3`**（2026-09-09），`3.1.0-rc01` 已于 2026-12-18 发布（[Room 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/room3)）。
   - **架构演进与新坐标**：为避免与 WorkManager 等内部仍引用 Room 2.x 的库产生传递依赖冲突，Room 3 启用独立 Maven 坐标与包名（`androidx.room3:room3-runtime`、`androidx.room3:room3-compiler`、`androidx.room3:room3-paging`）及新 Gradle 插件 `id("androidx.room3")`（`androidx.room3:room3-gradle-plugin`），并通过 `room3 { schemaDirectory("$projectDir/schemas") }` 管理可缓存的 Schema 导出与自动迁移（[Room 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/room3)）。
   - **Kotlin-First 与 KSP-Only**：彻底移除 Java 代码生成、KAPT 及旧 Android 专属 `SupportSQLite` API，强制基于协程/`Flow`（不再允许同步阻塞 DAO 查询）与跨平台 `androidx.sqlite.SQLiteDriver`（如 `BundledSQLiteDriver` 或 `AndroidSQLiteDriver`）（[Room 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/room3)）。
   - **原生 `@Fts5` 支持**：Room 3 自 `3.0.0-alpha02` 起正式支持 `@Fts5` 注解，提供 `TOKENIZER_TRIGRAM`、`TOKENIZER_ASCII` 等常量以及 `detail` 枚举（`FULL` / `COLUMN` / `NONE`）（[Room 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/room3)）。
   - **Paging 3 集成**：使用 `androidx.room3:room3-paging:3.0.3` 搭配 `androidx.paging:paging-runtime:3.5.3` 与 `androidx.paging:paging-compose:3.5.3`（[Paging Release Notes](https://developer.android.com/jetpack/androidx/releases/paging)）。与 Room 2 自动识别 `PagingSource` 不同，Room 3 要求在 `@Database` 或 `@Dao` 上显式注册 DAO 返回类型转换器：`@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)`（[Room 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/room3)）。

2. **Room 2.8 (`androidx.room`) — 维护分支**：
   - 最新稳定版为 **`2.8.5`**（2026-09-09，最低支持 API 23），支持 KSP、`SQLiteDriver`、`room-sqlite-wrapper` 与 `room-paging`，但仅提供 `@Fts3`/`@Fts4` 注解，**不包含 `@Fts5`**（[Room Release Notes](https://developer.android.com/jetpack/androidx/releases/room)）。新项目直接采用 Room 3 即可跳过后续迁移成本。

### 1.2 KSP2 + Kotlin `2.2.10` + AGP 9 Built-in Kotlin 兼容性

- **KSP 独立版本化**：自 **KSP `2.3.0`** 起，KSP 不再采用 `[KotlinVersion]-[KSPVersion]` 强绑定格式，而是改用独立版本号（`2.3.x`，如 `2.3.1`、`2.3.10`、`2.3.15`、`2.3.16`），最低基线要求 KGP `2.2.10+` 与 Gradle `8.13+`（[Google KSP Releases](https://github.com/google/ksp/releases)）。
- **AGP 9 Built-in Kotlin 支持**：KSP 自 **`2.3.1`** 起正式引入对 AGP 9.0+ 与 Built-in Kotlin 的支持，后续 `2.3.x` 补丁（如 `2.3.10+`）持续修复了 Built-in Kotlin 模式下的 R 类解析与隐式任务依赖问题（[Google KSP Releases](https://github.com/google/ksp/releases)）。
- **需实测核验的不确定点**：KSP 与 Room 3 官方 Release Notes 未明确列出针对 **AGP `9.5.3` + Gradle `9.6.0` + Kotlin `2.2.10` + Configuration Cache** 精确四元组的测试矩阵；同时需确认 `androidx.room3:3.0.3` 的 Kotlin metadata 版本是否可在 Kotlin `2.2.10` 编译器下无报错消费（若 Room 3.0.3 编译产物要求 Kotlin `2.3.x`，则需评估升级工程 Kotlin 版本或回退 Room 2.8.5）。

### 1.3 SQLDelight 与 Room 3 对比

- **最新版本**：SQLDelight 最新稳定版为 **`2.4.1`**（2026-10-06；`2.4.0` 于 2026-09-17，`2.3.2` 于 2026-03-16，`2.3.0`/`2.3.1` 因发布问题跳过）（[SQLDelight Releases](https://github.com/sqldelight/sqldelight/releases)、[CHANGELOG.md](https://github.com/sqldelight/sqldelight/blob/main/CHANGELOG.md)）。
- **AGP 9 兼容性**：在 SQLDelight `2.2.x`–`2.3.x` 版本中，接入 AGP 9 会触发多起破坏性构建失败（GitHub Issues `#5940`、`#5989`、`#6078`）：因插件引用已被 AGP 9 移除的旧 `BaseExtension`/旧 Variant API 及假设 `KotlinSourceSet` 名为 `main`，导致 Sync 报 `Extension of type 'BaseExtension' does not exist` 或 `KotlinSourceSet with name 'main' not found`。旧版本需在 `gradle.properties` 添加 `android.newDsl=false` 与 `android.disallowKotlinSourceSets=false` 临时绕过（AGP 官方声明 `android.newDsl=false` 将在 AGP 10 移除）。SQLDelight 团队已通过 PR `#6139`/`#6140` 推进 AGP 9 适配并随 `2.4.0+` 演进（[SQLDelight Releases](https://github.com/sqldelight/sqldelight/releases)），但针对 AGP `9.5.3` + Gradle `9.6.0` + Configuration Cache 仍需本地实测验证。

| 维度 | AndroidX Room 3 (`3.0.3`) | SQLDelight (`2.4.1`) |
| :--- | :--- | :--- |
| **建模方式** | Kotlin `@Entity` / `@Dao` / `@Fts5` + KSP 生成代码 | 手写 `.sq` SQL DDL 与查询，Gradle 插件生成 Kotlin 代码 |
| **编译管线** | 依赖 KSP `2.3.x` | 不依赖 KSP（独立 Gradle SQL 编译器插件） |
| **FTS5 与 Bundled SQLite** | 原生 `@Fts5` + 官方 `androidx.sqlite:sqlite-bundled:2.7.1` 无缝配套 | `.sq` 可写任意 SQLite 语法，但 Android 侧要启用 FTS5 仍需自行桥接 bundled SQLite 驱动 |
| **Paging 3 集成** | 官方 `room3-paging` + `@DaoReturnTypeConverters` | `app.cash.sqldelight:androidx-paging3-extensions` |
| **AGP 9 适配节奏** | Google 第一方同步演进 | 存在滞后（2.2/2.3 报错，2.4+ 持续修复） |

### 1.4 Android API 24+ 内置 SQLite 版本、FTS Tokenizer 与 `sqlite-bundled`

#### A. Android 框架 SQLite (`android.database.sqlite`) 版本分布

依据 Android 框架 `android.database.sqlite` 包文档（[android.database.sqlite Reference](https://developer.android.com/reference/android/database/sqlite/package-summary)）：

| Android 版本 | API Level | 框架内置 SQLite 版本 | 关键 FTS 约束 |
| :--- | :--- | :--- | :--- |
| Android 7.0 / 7.1 | API 24–25 | `3.9.2` | 虽达 3.9+，但 AOSP 默认未开 FTS5；无 `trigram`（需 3.34+） |
| Android 8.0 / 8.1 | API 26 / 27 | `3.18.2` / `3.19.4` | 同上 |
| Android 9 / 10 | API 28–29 | `3.22.0` | 同上 |
| Android 11 | API 30 | `3.28.0` | 补齐 `unicode61` 部分 `remove_diacritics` 参数；仍无 `trigram` |
| Android 12–13 | API 31–33 | `3.32.2` | **仍低于 `3.34.0`**，框架无 `trigram` |
| Android 14 | API 34 | `3.39.2`（部分分支跟踪 3.42） | 版本达 `3.34+`，但框架是否编入 FTS5 仍受系统编译选项限制 |
| Android 15 | API 35 | `3.44.3` | 同上 |

#### B. 框架 SQLite 两大硬限制与 Tokenizer 行为

1. **AOSP 框架 SQLite 默认未启用 FTS5**：在 AOSP `external/sqlite/dist/Android.bp` 的默认编译参数中，仅启用了 `-DSQLITE_ENABLE_FTS3` 与 `-DSQLITE_ENABLE_FTS4`，**并未普遍启用 `-DSQLITE_ENABLE_FTS5`**（[AOSP external/sqlite Android.bp](https://android.googlesource.com/platform/external/sqlite/+/refs/heads/main/dist/Android.bp)、[Google IssueTracker #146824830](https://issuetracker.google.com/issues/146824830)）。直接对系统框架 SQLite 执行 `USING fts5(...)` 在大量设备上会抛出 `SQLiteException: no such module: fts5`。
2. **SQLite 内置 Tokenizer 实测行为**（[SQLite FTS3/FTS4 Docs](https://www.sqlite.org/fts3.html)、[SQLite FTS5 Docs](https://www.sqlite.org/fts5.html)、[Room FtsOptions](https://developer.android.com/reference/androidx/room/FtsOptions)）：
   - **`simple`（FTS3/4 默认）与 `porter`（英文词干）**：仅按 ASCII 空白与标点切分，完全不理解中文分词；连续汉字会被当作单个超长 token，无法匹配句子中的关键词。
   - **`unicode61`（FTS5 默认，FTS4 自 API 21 可用）**：按 Unicode 6.1 字符类别（字母/数字 vs 标点/空白）切词并支持大小写折叠与变音符号去除，**但不会对无空格 CJK 文本做词边界切分**，整段连续中文仍作为一个 token，搜索中间 2–4 字子串无法命中（[SQLite FTS5 Docs](https://www.sqlite.org/fts5.html)）。
   - **`icu`（需编译期 `SQLITE_ENABLE_ICU`）**：虽然理论上可调用 ICU 词边界切分 CJK，但 Android 设备/ROM 间 ICU 支持不一致，易出现 `no such tokenizer` 或系统升级导致 ICU 版本变化进而破坏已有 FTS 索引（[SQLite FTS3/FTS4 Docs](https://www.sqlite.org/fts3.html)）。
   - **`trigram`（仅 FTS5，SQLite `3.34.0+` 原生内置）**：将文本拆成所有连续 3 个 Unicode 字符的重叠窗口（如 `"数据库安全"` → `"数据库"`、`"据库安"`、`"库安全"`），**天然支持无空格中文子串检索**，且默认可加速 3 字符以上的 `LIKE`/`GLOB` 查询；**核心限制：FTS5 文档明确指出，少于 3 个字符的查询串在 `trigram` 的 `MATCH` 语法下不会匹配任何行**（[SQLite FTS5 Docs](https://www.sqlite.org/fts5.html)）。

#### C. `androidx.sqlite:sqlite-bundled` 破局能力

- 最新稳定版 **`androidx.sqlite:sqlite-bundled:2.7.1`**（2026-09-09，`2.8.0-rc01` 于 2026-12-18）（[AndroidX SQLite Release Notes](https://developer.android.com/jetpack/androidx/releases/sqlite)）。
- AOSP 源码 `sqlite/sqlite-bundled/build.gradle` 明确以如下编译参数从源码编入 SQLite（[AOSP sqlite-bundled build.gradle](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/sqlite/sqlite-bundled/build.gradle)）：
  - `-DSQLITE_ENABLE_FTS3=1`、`-DSQLITE_ENABLE_FTS4=1`、`-DSQLITE_ENABLE_FTS5=1`
  - `-DSQLITE_ENABLE_JSON1=1`、`-DSQLITE_ENABLE_LOAD_EXTENSION=1`（`2.6.0+` 提供 `BundledSQLiteDriver.addExtension(...)`）
- 由此可在 **`minSdk = 24` 全设备获得完全一致的现代 SQLite + FTS5 + `trigram` 能力**（注：Jetpack Release Notes 未在正文逐一公布每个 `sqlite-bundled` 补丁对应的精确 C 源码小版本号，但 `trigram` 与 FTS5 已随源码打包编译支持；代价是增加各 ABI 的原生 `.so` 体积，约几百 KB–1 MB 级别，需在发布前以 APK Analyzer 实测）。

### 1.5 简体中文关键词搜索可行方案评估（面向 Loomfeed）

中文 RSS 搜索的核心特征是：**2 字词占比极高**（如「安卓」「开源」「芯片」「模型」「设计」），且常与英文缩写混排（如「AI Agent」「Kotlin 协程」）。各方案对比如下：

| 方案 | 1 字中文 | 2 字中文 | 3+ 字中文 / 英文 | 排序与性能 | 工程复杂度与代价 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **方案 A：Room 3 + `sqlite-bundled` + `@Fts5(TOKENIZER_TRIGRAM)` + 短词（1–2 字）降级 `LIKE`** | 走 `LIKE`（可用） | **无法走 `MATCH`，必须降级 `LIKE`** | 走 FTS5 倒排索引 + BM25 | 3+ 字极快；1–2 字走表扫描，万级文章标题/摘要通常可控，长正文较慢 | 低（几乎零自定义分词代码，但需在 DAO 层按长度分流查询） |
| **方案 B（最均衡推荐）：Room 3 + `sqlite-bundled` + FTS5 (`unicode61`) + 独立检索列（应用层 CJK Unigram/Bigram 预分词）** | **走倒排索引** | **走倒排索引（短语匹配保序）** | **走倒排索引 + BM25** | 全词长毫秒级命中；英文原词保留，中英混排表现一致 | 中低（写入/查询各 ~30–50 行纯 Kotlin 归一化函数：对 CJK 字符按单字插空格 + 查询拼短语 `"安 卓"`，易单测、零原生分词依赖） |
| **方案 C：仅用框架 FTS4 (`unicode61`) + 应用层 CJK 预分词** | 走倒排索引 | 走倒排索引 | 走倒排索引（无 FTS5 BM25） | 较快，无原生 `bm25()` 需简化排序 | 低，且省去 `sqlite-bundled` 原生库体积 |
| **方案 D：纯 SQL `LIKE '%kw%'`** | 精确匹配 | 精确匹配 | 精确匹配 | 全表扫描、无相关性排序，正文万篇级明显卡顿 | 最低（仅适合极早期原型验证） |
| **方案 E：自定义 C/Rust FTS5 分词器（如 `simple`/`jieba` via `addExtension`）** | 优 | 优 | 优（语义切词） | 极佳 | 高（需维护多 ABI NDK 构建与词典包体积，超出单人 MVP 收益比） |

> **针对 Loomfeed 的推荐**：首选 **Room 3 (`3.0.3`) + `BundledSQLiteDriver` (`sqlite-bundled:2.7.1`)**；检索实现上，推荐 **方案 B（FTS5 `unicode61` + 轻量 CJK 单字空格预分词 + 查询短语构造）** 或 **方案 A（`@Fts5(TOKENIZER_TRIGRAM)` + 1–2 字 `LIKE` 降级）**。前者彻底消除中文 2 字高频词退化为全表扫描的痛点，且不依赖第三方 NDK 分词器。

---

## 2. 偏好设置存储（Jetpack DataStore）

- **最新稳定版本**：`androidx.datastore` 最新稳定版为 **`1.3.0`**（2026-10-21 发布；前序 `1.2.0` 于 2025-11-19 发布）（[AndroidX DataStore Release Notes](https://developer.android.com/jetpack/androidx/releases/datastore)）。
- **两种模式对比**：

| 维度 | Preferences DataStore (`androidx.datastore:datastore-preferences:1.3.0`) | Proto / Typed DataStore (`androidx.datastore:datastore:1.3.0`) |
| :--- | :--- | :--- |
| **数据模型** | 强类型 Key 的扁平键值对（`intPreferencesKey`、`booleanPreferencesKey` 等） | 任意自定义强类型对象，通过 `Serializer<T>` 序列化 |
| **并发与线程安全** | 基于 Kotlin Coroutines + `Flow`，原子事务 `edit {}`，无主线程 I/O 阻塞 | 同左，额外提供完整对象级编译期 Schema 保障 |
| **额外工具链依赖** | **无**（纯库依赖） | 若用 Protobuf 需引入 protobuf Gradle 插件；亦可改用 `kotlinx.serialization`（JSON/CBOR）免去 protobuf 插件 |
| **适用场景** | 应用偏好设置：主题/动态配色开关、字号/行距、后台同步间隔、仅 Wi-Fi 同步、默认排序与筛选条件 | 具有嵌套结构、复杂版本演进需求的小体积配置状态（不适合替代数据库存储大集合） |

> **针对 Loomfeed 的推荐**：采用 **`androidx.datastore:datastore-preferences:1.3.0`**，通过单独的 `UserPreferencesRepository` 将键值对封装为强类型 `Flow<UserPreferences>` 暴露给 UI 与 WorkManager，既享零插件开销又保持领域层类型安全。

---

## 3. Compose 导航框架（Navigation 3 vs Navigation 2）

### 3.1 AndroidX Navigation 3 (`androidx.navigation3`) 的 2026 稳定状态

- **发布与稳定里程碑**：`1.0.0` 于 2025-11-19 正式稳定，`1.1.0` 于 2026-04-08 发布，`1.2.0` 于 2026-09-23 发布，当前最新稳定版为 **`1.2.2`**（2026-11-18 发布，修复快速返回时 `SaveableStateProvider` 异常及前进动画中的预测性返回问题；另 `1.3.0-alpha07` 开发中）（[AndroidX Navigation 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/navigation3)）。
- **与当前工程的精确契合**：
  - `1.2.1` 起将 `compileSdk` 对齐 36 以兼容 Compose `1.10`（工程当前 `composeBom = "2026.02.01"` 即 Compose `1.10.4`，`compileSdk = 37` 完全向下兼容）（[Navigation 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/navigation3)）。
  - ViewModel 作用域配套制品 `androidx.lifecycle:lifecycle-viewmodel-navigation3:2.11.1` 与工程既有 `lifecycle-runtime-ktx:2.11.1` 版本一致，且 `2.11` 增强了 `ViewModelStoreNavEntryDecorator` 对 `CreationExtras` / `Factory` 传播及多返回栈 `ViewModelStoreProvider` 的支持（[AndroidX Lifecycle Release Notes](https://developer.android.com/jetpack/androidx/releases/lifecycle)）。

### 3.2 核心 API 设计与 Material 3 Expressive / 共享元素协作

依据 [Navigation 3 官方指南](https://developer.android.com/guide/navigation/navigation-3)：

1. **开发者拥有返回栈**：使用可观察状态列表（`rememberNavBackStack(...)` + `@Serializable` 的 `NavKey`）直接控制前进/回退/切换 Tab，消除 Navigation 2 `NavController` 内部黑盒状态同步难题。
2. **模块拆分与装饰器**：核心为 `androidx.navigation3:navigation3-runtime:1.2.2` 与 `androidx.navigation3:navigation3-ui:1.2.2`。`NavDisplay` 通过 `entryProvider` 将 Key 映射为 `NavEntry`，通过 `entryDecorators` 显式挂载 `rememberSaveableStateHolderNavEntryDecorator()` 与 `rememberViewModelStoreNavEntryDecorator()`；`1.2.0` 起内置 `ResultEventBus` 用于页面间回传结果，并提供 `DeepLinkMatcher` 与 `NavigationBackHandler`（[Navigation 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/navigation3)）。
3. **Scene / `SceneStrategy` 与自适应多栏**：区别于 Navigation 2 每次仅渲染栈顶单页，Navigation 3 允许同一时刻在屏幕上渲染多个 `NavEntry`。配合 `androidx.compose.material3.adaptive:adaptive-navigation3` 提供的 `rememberListDetailSceneStrategy()`（配合 `listPane()` / `detailPane()` metadata），手机端单栏切换与未来大屏「文章列表 + 正文阅读」双栏可由同一套返回栈无缝驱动（[Navigation 3 Adaptive Guide](https://developer.android.com/guide/navigation/navigation-3)）。
4. **Material 3 Expressive 转场与共享元素**：
   - `NavDisplay` 原生暴露 `transitionSpec`、`popTransitionSpec` 与 `predictivePopTransitionSpec`（使用标准 Compose `ContentTransform`），并支持单 Entry 级 metadata 覆盖（`NavDisplay.TransitionKey` / `PopTransitionKey`），可直接绑定 Material 3 Expressive 的物理弹簧体系 `MotionScheme.expressive()` / `MotionScheme.standard()`（[Navigation 3 Guide](https://developer.android.com/guide/navigation/navigation-3)、[Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)）。*注意*：结合 `Arvinsyt/Loomfeed#3` 核实，当前 `composeBom = "2026.02.01"` 映射的 `material3:1.4.0` 不含 Expressive API，升级至 `composeBom = "2026.12.00"`（`material3:1.5.0`）+ `compileSdk 37.1` 后可完整对接。
   - 自 `1.1.0` 起，`NavDisplay` 原生支持接收外层 `SharedTransitionLayout` 提供的 `sharedTransitionScope` 参数，可在列表卡片→正文详情平滑执行共享元素过渡（[Navigation 3 Guide](https://developer.android.com/guide/navigation/navigation-3)）。

### 3.3 Navigation 3 (`1.2.2`) vs Navigation Compose 2 (`2.10.2`)

| 维度 | AndroidX Navigation 3 (`1.2.2`) | AndroidX Navigation Compose 2 (`2.10.2`) |
| :--- | :--- | :--- |
| **稳定状态** | 稳定（2025-11 首发 1.0，2026-11 更新至 1.2.2） | 稳定（2026-09 更新至 2.10.2）（[Navigation 2 Release Notes](https://developer.android.com/jetpack/androidx/releases/navigation)） |
| **返回栈所有权** | 开发者直接持有 `NavBackStack` / 状态列表 | 框架 `NavHostController` 内部封闭管理 |
| **类型安全路由** | `@Serializable` `NavKey`（可与 `kotlinx.serialization` 配合） | `@Serializable` Type-Safe Routes（`kotlinx.serialization`） |
| **多窗格 / 自适应布局** | 原生 `SceneStrategy` + `adaptive-navigation3` 列表-详情 | 需在 `NavHost` 外另行拼装，易与返回栈状态割裂 |
| **转场 / 共享元素** | `NavDisplay` 原生 `predictivePopTransitionSpec` + `sharedTransitionScope` | 需手动穿透 `AnimatedVisibilityScope` 与 `SharedTransitionScope` |
| **Kotlin `2.2.10` 序列化提示** | 若用 `kotlinx.serialization`，需配 `org.jetbrains.kotlin.plugin.serialization` (`2.2.10`) 与 **`kotlinx-serialization-json:1.9.0`**（`1.10.x+` 面向 Kotlin `2.3+`）（[kotlinx.serialization Releases](https://github.com/Kotlin/kotlinx.serialization/releases)） | 同左 |

> **针对 Loomfeed 的推荐**：全新 2026 Compose 项目且天然具备「订阅列表—文章详情」阅读形态，**直接选用 Navigation 3 (`1.2.2`) + `lifecycle-viewmodel-navigation3:2.11.1`**。

---

## 4. 依赖注入选型对比

### 4.1 Hilt（Dagger `2.61` + AndroidX Hilt `1.4.0`）

- **最新稳定版本**：Dagger/Hilt **`2.61`**（2026-12；`2.60`/`2.60.1` 于 2026-06/07）；AndroidX Hilt 扩展 **`1.4.0`**（2026-07-01）（[Google Dagger Releases](https://github.com/google/dagger/releases)、[AndroidX Hilt Release Notes](https://developer.android.com/jetpack/androidx/releases/hilt)）。
- **AGP 9 + Built-in Kotlin + KSP2 支持状态**：
  - **AGP 9**：自 Dagger **`2.59`** 起 Hilt Gradle 插件正式支持并**强制要求 AGP 9**（Gradle 9.1+），不再需要旧版 `kotlin-android` 插件（`2.59.1` 修复了 AGP 9 下 `jetifierEnabled=true` 的编译问题）（[Google Dagger Releases](https://github.com/google/dagger/releases)）。
  - **KSP2**：自 Dagger **`2.60+`** 起 KSP 支持正式标记为**稳定**，官方明确要求 **KSP `2.3.9+`**（而 KSP `2.3.x` 支持 Kotlin `2.2.10+`），可完全脱离 `kapt` 与 `com.android.legacy-kapt`，并可选启用 `ksp.experimental.psi.resolution=true` 加速解析（[Dagger KSP Guide](https://dagger.dev/dev-guide/ksp.html)）。
  - **与 Navigation 3 / WorkManager 集成**：AndroidX Hilt `1.4.0` 将 Compose 的 `hiltViewModel()` 独立置于 `androidx.hilt:hilt-lifecycle-viewmodel-compose`（不再强绑 Navigation 2）并新增 `rememberHiltViewModelFactory()`，同时提供 `androidx.hilt:hilt-work` 支持 `@HiltWorker`（[AndroidX Hilt Release Notes](https://developer.android.com/jetpack/androidx/releases/hilt)）。
- **权衡与不确定点**：除 KSP 代码生成外还引入字节码变换 Gradle 插件（`com.google.dagger.hilt.android`），对小型单人项目会增加配置复杂度与构建耗时；虽然 2.56–2.61 已持续修复 KSP2 下 assisted injection / 默认参数 / internal provider 等边界问题，但在 **AGP `9.5.3` + Gradle `9.6.0` + Configuration Cache + Kotlin `2.2.10`** 精确组合下仍需实测验证。

### 4.2 Koin（`4.2.2` vs `4.1.x`）

- **最新稳定版本**：Koin **`4.2.2`**（2026，含 `CoreResolverV2`、Koin Compiler Plugin `1.2.1` 及 `koin-compose-navigation3`）（[Koin Releases](https://github.com/InsertKoinIO/koin/releases)、[Koin Docs](https://insert-koin.io/)）。
- **重大架构变化与 Kotlin `2.2.10` 版本门槛**：
  - Koin 4.2 引入原生 K2 **Koin Compiler Plugin**（`io.insert-koin.compiler.plugin`），正式替代旧的 KSP 处理器（`koin-ksp-compiler`），在编译期直接验证依赖图（[Koin Compiler Plugin](https://github.com/InsertKoinIO/koin-compiler-plugin)）。
  - **硬性门槛**：Koin `4.2.x` 与 Koin Compiler Plugin 官方基线要求 **Kotlin `2.3.20+`**（支持 Kotlin `2.3.20`–`2.5.0`）（[Koin Docs](https://insert-koin.io/)、[Koin Compiler Plugin](https://github.com/InsertKoinIO/koin-compiler-plugin)）。
  - 因此在工程锁定 **Kotlin `2.2.10`** 时，无法采用 Koin `4.2.x` 编译器插件与 `koin-compose-navigation3`；若强行使用 Koin，只能退回 **Koin `4.1.1`**（面向 Kotlin `2.1.x`）纯运行时 DSL，失去编译期依赖图校验优势。

### 4.3 Metro（Zac Sweers 的 Kotlin 编译器插件 DI）

- **最新稳定版本**：Metro 于 2026-04 发布 **`1.0.0` 稳定版**，2026-12 已演进至 **`1.6.1`**，提供 `metrox-android`、`metrox-viewmodel`、`metrox-viewmodel-compose` 扩展（[Metro Releases](https://github.com/ZacSweers/metro/releases)、[Metro CHANGELOG](https://github.com/ZacSweers/metro/blob/main/CHANGELOG.md)）。
- **设计优势**：纯 Kotlin K2 FIR/IR 编译器插件（`dev.zacsweers.metro`），结合 Dagger/Anvil/kotlin-inject 思路，无 KSP/KAPT 额外轮次，编译速度快且跨平台。
- **Kotlin `2.2.10` 硬性门槛**：依据 Metro 官方兼容矩阵，Metro 采用约 `N+.2` 的滑动 Kotlin 编译器窗口，**Kotlin `2.2.10` 仅兼容 pre-1.0 的 Metro `0.4.0 – 0.6.5`**；Metro `1.0.0–1.1.0` 及最新的 `1.6.x` 最低要求 **Kotlin `2.2.20+`**（最高覆盖至 `2.3.20+`）（[Metro Compatibility Docs](https://zacsweers.github.io/metro/latest/stability/)）。因此在不升级工程 Kotlin 版本的前提下，无法选用 Metro 1.x 稳定版。

### 4.4 轻量手动 DI（`AppContainer` + `ViewModelProvider.Factory` / `CreationExtras`）

- **官方模式**：`Application` 持有 `AppContainer` 集中实例化单例（Database、Repository、HttpClient、DataStore、ImageLoader），ViewModel 通过 `ViewModelProvider.Factory`（或 `viewModelFactory { initializer { ... } }`）从 `CreationExtras[APPLICATION_KEY]` 读取 `AppContainer`，WorkManager 通过 `Application` 实现 `Configuration.Provider` 提供自定义 `WorkerFactory`（[Android Manual DI Guide](https://developer.android.com/training/dependency-injection/manual)）。
- **单人 / MVP 场景优势**：
  - **零构建插件、零 KSP/编译器插件兼容风险、零增量构建开销**，完全免疫 Kotlin `2.2.10` 与 AGP `9.5.3` / Configuration Cache 的插件耦合；
  - 100% 编译期类型安全（原生 Kotlin 构造函数调用），单元测试直接传 Fake 对象无需测试运行器魔改；
  - 只要保持领域层/ViewModel 采用标准构造函数注入，未来当模块与作用域增多时，可近乎零成本迁移至 Hilt `2.61+` 或（升级 Kotlin 后）Metro `1.x`。

### 4.5 DI 方案横向对比

| 维度 | 手动 DI (`AppContainer`) | Hilt (`2.61` + `androidx.hilt:1.4.0`) | Koin (`4.2.2` / `4.1.1`) | Metro (`1.6.1`) |
| :--- | :--- | :--- | :--- | :--- |
| **当前基线 (`Kotlin 2.2.10` + `AGP 9.5.3`) 可用性** | **立即可用（无风险）** | 可用（需 KSP `2.3.9+`，精确 `9.5.3` 组合需实测） | `4.2.x` **不可用**（需 Kotlin `2.3.20+`）；仅 `4.1.x` DSL 可用 | `1.x` **不可用**（需 Kotlin `2.2.20+`）；仅 pre-1.0 `0.6.5` |
| **编译期依赖校验** | 有（原生 Kotlin 编译器） | 有（KSP 生成图校验） | `4.1.x` 无（运行期/单测）；`4.2` 插件有 | 有（K2 编译器插件） |
| **构建速度影响** | **零开销** | 中高（KSP + Hilt 字节码变换插件） | `4.1` 零开销 / `4.2` 极低 | 低（单次 K2 编入） |
| **单人 MVP 复杂度** | **极低**（约 1 个容器文件 + Factory） | 中（多注解、组件层级与测试配置） | 低 | 中低（需关注 Kotlin 升级窗口） |
| **WorkManager / Nav 3 配合** | 直接自定义 `WorkerFactory` & `viewModel(factory = ...)` | `hilt-work` + `hilt-lifecycle-viewmodel-compose` | `4.2` 有 `koin-compose-navigation3` | `metrox-viewmodel-compose` |

> **针对 Loomfeed 的推荐**：MVP 阶段优先采用 **轻量手动 DI（`AppContainer` + `CreationExtras` `ViewModelProvider.Factory` + 自定义 `WorkerFactory`）**；若后续需要自动化多作用域管理且留在 Kotlin `2.2.10` 则切入 **Hilt `2.61+`**；若后续将工程 Kotlin 升级至 `2.3.20+`，可重新评估 **Metro `1.6+`** 或 **Koin `4.2+` Compiler Plugin**。

---

## 5. 后台调度与离线图片缓存

### 5.1 WorkManager (`androidx.work:work-runtime-ktx`)

- **最新稳定版本**：**`2.12.0`**（2026-09-23 发布；前序 `2.11.0` 于 2025-10-22，`2.11.2` 于 2026-03-25）（[AndroidX WorkManager Release Notes](https://developer.android.com/jetpack/androidx/releases/work)）。
- **核心规范与 RSS 后台拉取要点**（[WorkManager Persistent Work Guide](https://developer.android.com/develop/background-work/background-tasks/persistent)）：
  1. **最小周期间隔**：`PeriodicWorkRequest.MIN_PERIODIC_INTERVAL_MILLIS` = **15 分钟**（`900_000 ms`），不可调度短于 15 分钟的周期任务；如设置弹性窗口，最小为 `MIN_PERIODIC_FLEX_MILLIS`（5 分钟）。应用设置页的同步频率选项（如 15 分钟 / 30 分钟 / 1 小时 / 6 小时 / 手动）必须以此为下限。
  2. **执行约束 (`Constraints.Builder`)**：即使到达周期时间，也必须全部满足约束才会执行。Loomfeed 典型组合：
     - `setRequiredNetworkType(NetworkType.CONNECTED)` 或用户开启「仅 Wi-Fi 同步」时设为 `NetworkType.UNMETERED`
     - `setRequiresBatteryNotLow(true)`
     - 可选：`setRequiresCharging(true)`、`setRequiresStorageNotLow(true)`、`setRequiresDeviceIdle(true)`（API 23+）
  3. **唯一任务策略 (`enqueueUniquePeriodicWork` + `ExistingPeriodicWorkPolicy`)**：
     - `ExistingPeriodicWorkPolicy.KEEP`：保留既有同名周期任务、忽略新入队（适合 App 启动时幂等确保后台同步已注册）。
     - `ExistingPeriodicWorkPolicy.UPDATE`：**官方推荐替代已废弃的 `REPLACE`**，在不打断既有执行世代与任务链的前提下原位更新间隔与约束（适合用户在设置页变更同步周期或 Wi-Fi 约束时调用）。
     - `ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE`：取消旧任务并重新入队。
  4. **按需初始化与依赖注入**：`Application` 实现 `Configuration.Provider` 并提供注入了 `AppContainer` 依赖的自定义 `WorkerFactory`（同时在 `AndroidManifest.xml` 移除默认 `WorkManagerInitializer` 或使用 `App Startup` 配置），避免 Worker 内部直接硬编码单例。

### 5.2 Coil 3 (`io.coil-kt.coil3`)

- **最新稳定版本与 Kotlin 2.2 兼容性**：最新稳定版为 **`3.7.0`**（2026-12），但据 [Coil Changelog](https://coil-kt.github.io/coil/changelog/)，`3.7.0` 已将最低 Kotlin 语言版本提升至 **`2.3`**（基于 Kotlin `2.5.0` 构建）；在保持 `kotlin = "2.2.10"` 时应锁定 **`3.6.3`**（修复了 AGP `9.4.0+` + R8 Kotlin module metadata 问题，兼容 Kotlin `2.2.10`）。
- **必需模块化依赖**：Coil 3 核心与 Compose 制品不再捆绑网络引擎，必须显式引入网络实现（[Coil Network Docs](https://coil-kt.github.io/coil/network/)）：
  - `io.coil-kt.coil3:coil-compose:3.6.3`（升级 Kotlin `2.3+` 后可升 `3.7.0`）
  - `io.coil-kt.coil3:coil-network-okhttp:3.6.3`
- **离线磁盘缓存与 `Cache-Control` 关键机制**：
  - **默认忽略服务端 `Cache-Control` 头**：Coil 3 默认不严格解析服务端 `Cache-Control` 响应头，只要 HTTP 返回 `2xx` 成功即写入 `DiskCache`（[Coil Network Docs](https://coil-kt.github.io/coil/network/)）。这对 RSS 离线阅读是**重大优势**——许多个人博客与 CDN 图床返回短 `max-age` 或 `no-cache`，Coil 3 默认策略可保证已加载过的文章配图在离线状态下稳定复用磁盘缓存。
  - 若某些场景需要严格遵循 HTTP 缓存指令，可按需引入 `io.coil-kt.coil3:coil-network-cache-control` 并在 `NetworkFetcher.Factory` 中显式配置 `cacheStrategy = { CacheControlCacheStrategy() }`（[Coil Network Docs](https://coil-kt.github.io/coil/network/)）。
- **`CachePolicy` 官方 API**：支持在 `ImageLoader.Builder` 全局配置或 `ImageRequest.Builder` 单请求覆盖：
  - `memoryCachePolicy(CachePolicy)`、`diskCachePolicy(CachePolicy)`、`networkCachePolicy(CachePolicy)`，可选值 `ENABLED`、`READ_ONLY`、`WRITE_ONLY`、`DISABLED`。
  - 例如离线模式或「仅流量预览已缓存图片」可直接设置 `.networkCachePolicy(CachePolicy.DISABLED)`，强制只读内存与 `DiskCache`（[Coil Image Loaders Docs](https://coil-kt.github.io/coil/image_loaders/)）。
- **自定义 `DiskCache` 与 `SingletonImageLoader` 配置**：
  - Coil 3 文件操作全面迁移至 **Okio `Path`**，`DiskCache.Builder().directory(...)` 需传入 `okio.Path`（如 `context.cacheDir.resolve("image_cache").toOkioPath()`；若希望离线文章图片不被系统低存储自动清理，可评估独立上限目录放在 `context.filesDir` 并由应用自行设置 `maxSizeBytes` 如 256–512 MB）（[Coil Image Loaders Docs](https://coil-kt.github.io/coil/image_loaders/)、[Upgrading to Coil 3](https://coil-kt.github.io/coil/upgrading_to_coil3/)）。
  - 单例配置通过 `Application` 实现 `SingletonImageLoader.Factory`、调用 `SingletonImageLoader.setSafe { ... }` 或 Compose 入口调用 `setSingletonImageLoaderFactory { ... }` 完成（[Coil Image Loaders Docs](https://coil-kt.github.io/coil/image_loaders/)）。
  - 官方明确建议：**由 Coil 的 `DiskCache` 统一负责图片落盘，不要再给底层 OkHttpClient 重复配置 HTTP `Cache`**，避免双重磁盘缓存占用与竞争。

---

## 6. 面向 Loomfeed 的综合建议与待核验清单

### 6.1 推荐默认技术栈组合（保持现有 Kotlin `2.2.10` + AGP `9.5.3` 基线）

| 层级 | 推荐选型 | 核心理由 |
| :--- | :--- | :--- |
| **本地数据库 + 全文搜索** | `androidx.room3` (`3.0.3`) + `androidx.sqlite:sqlite-bundled` (`2.7.1`) + `androidx.paging` (`3.5.3`) + KSP (`2.3.x`)；中文检索采用 **FTS5 `unicode61` + CJK 预分词索引列**（或 `@Fts5(TOKENIZER_TRIGRAM)` + 1–2 字 `LIKE` 降级） | 统一 API 24+ SQLite 引擎并原生启用 FTS5；规避系统 SQLite 缺失 FTS5/trigram 及中文 2 字词漏召回问题；KSP-only 契合 AGP 9 Built-in Kotlin。 |
| **偏好存储** | `androidx.datastore:datastore-preferences:1.3.0` | 异步 `Flow`、事务安全、零额外 Gradle 插件。 |
| **Compose 导航** | `androidx.navigation3:navigation3-{runtime,ui}:1.2.2` + `androidx.lifecycle:lifecycle-viewmodel-navigation3:2.11.1` + `kotlinx-serialization-json:1.9.x` | 2026 稳定主线；原生 `NavBackStack`、预测性返回与跨 Scene 共享元素。 |
| **依赖注入** | **轻量手动 DI**（`AppContainer` + `CreationExtras` `ViewModelProvider.Factory` + 自定义 `WorkerFactory`） | 零插件构建开销，彻底规避 Kotlin `2.2.10` 下 Koin 4.2/Metro 1.x 不兼容及额外编译成本；演进路径清晰（后续可平滑迁至 Hilt `2.61+` 或升级 Kotlin 后迁至 Metro `1.x`）。 |
| **后台同步** | `androidx.work:work-runtime-ktx:2.12.0` | 15 分钟下限周期同步、`Constraints` 与 `ExistingPeriodicWorkPolicy.UPDATE` 适配用户动态配置。 |
| **图片加载与离线缓存** | `io.coil-kt.coil3:coil-compose:3.6.3` + `coil-network-okhttp:3.6.3`（升级 Kotlin `2.3+` 后可升 `3.7.0`） | 默认忽略 `Cache-Control` 直接落盘，契合 RSS 离线阅读；自定义 Okio `DiskCache` 与 `CachePolicy` 可精细管控流量与离线体验。 |

> **若工程后续决定升级 Kotlin 版本（至 `2.3.20+`）**：将同步解锁 `kotlinx-serialization-json:1.10+`、`Coil 3.7.0`、`Metro 1.6+`（零 KSP 编译期 DI）及 `Koin 4.2+`（含 Koin Compiler Plugin 与 `koin-compose-navigation3`）。

### 6.2 首次落地前必须实测核验的不确定点清单

由于一手公开文档未枚举精确到 `AGP 9.5.3 + Gradle 9.6.0 + Kotlin 2.2.10 + Configuration Cache` 的全量矩阵，在建立骨架 PR 时应优先执行以下最小构建验证：

1. **KSP `2.3.x` + `androidx.room3:3.0.3` + Kotlin `2.2.10` 联调**：实测开启 `org.gradle.configuration-cache=true` 时 `assembleDebug` 与 KSP 增量编译是否报错，特别核实 `room3:3.0.3` 编译产物 Kotlin metadata 是否兼容 Kotlin `2.2.10`（若提示 metadata 版本过高，需在 ADR 中决策是升级 Kotlin 至 `2.3.x` 还是暂用 Room `2.8.5`）。
2. **`androidx.sqlite:sqlite-bundled:2.7.1` 真机/模拟器 API 24 烟雾测试**：在 API 24 模拟器上运行 `SELECT sqlite_version()`、`CREATE VIRTUAL TABLE ... USING fts5(...)` 与中文 1/2/3 字检索单测，并检查各 ABI `.so` 对 APK/AAB 体积的影响。
3. **Compose BOM 升级联调**：结合 `Arvinsyt/Loomfeed#3` 结论，将 `composeBom` 升级至 `2026.12.00`（`material3:1.5.0`）并设 `compileSdk 37.1` 时，同步验证 `navigation3:1.2.2` 与 `material3:1.5.0` 的依赖收敛。

---

## 7. 一手权威参考来源

- Android Gradle Plugin 9.0 Release Notes：https://developer.android.com/build/releases/agp-9-0-0-release-notes
- Android Gradle Plugin Release Notes (9.1–9.5)：https://developer.android.com/build/releases/gradle-plugin
- Migrate to Built-in Kotlin：https://developer.android.com/build/migrate-to-built-in-kotlin
- AndroidX Room 3 Release Notes：https://developer.android.com/jetpack/androidx/releases/room3
- AndroidX Room 2.x Release Notes：https://developer.android.com/jetpack/androidx/releases/room
- Room Defining Data & `FtsOptions` Reference：https://developer.android.com/training/data-storage/room/defining-data 、 https://developer.android.com/reference/androidx/room/FtsOptions
- Google IssueTracker (Room FTS5 Support `#146824830`)：https://issuetracker.google.com/issues/146824830
- AndroidX SQLite Release Notes：https://developer.android.com/jetpack/androidx/releases/sqlite
- AOSP `sqlite-bundled/build.gradle` Compile Flags：https://android.googlesource.com/platform/frameworks/support/+/androidx-main/sqlite/sqlite-bundled/build.gradle
- AOSP Framework SQLite `Android.bp`：https://android.googlesource.com/platform/external/sqlite/+/refs/heads/main/dist/Android.bp
- Android `android.database.sqlite` Package Summary：https://developer.android.com/reference/android/database/sqlite/package-summary
- SQLite FTS3/FTS4 Official Specification：https://www.sqlite.org/fts3.html
- SQLite FTS5 Official Specification：https://www.sqlite.org/fts5.html
- Google KSP Releases：https://github.com/google/ksp/releases
- AndroidX Paging Release Notes：https://developer.android.com/jetpack/androidx/releases/paging
- SQLDelight Releases & Changelog：https://github.com/sqldelight/sqldelight/releases 、 https://github.com/sqldelight/sqldelight/blob/main/CHANGELOG.md
- AndroidX DataStore Release Notes：https://developer.android.com/jetpack/androidx/releases/datastore
- AndroidX Navigation 3 Release Notes & Guide：https://developer.android.com/jetpack/androidx/releases/navigation3 、 https://developer.android.com/guide/navigation/navigation-3
- AndroidX Navigation 2 Release Notes：https://developer.android.com/jetpack/androidx/releases/navigation
- AndroidX Lifecycle Release Notes：https://developer.android.com/jetpack/androidx/releases/lifecycle
- Compose Material 3 Release Notes：https://developer.android.com/jetpack/androidx/releases/compose-material3
- Kotlinx Serialization Releases：https://github.com/Kotlin/kotlinx.serialization/releases
- Google Dagger / Hilt Releases & KSP Guide：https://github.com/google/dagger/releases 、 https://dagger.dev/dev-guide/ksp.html
- AndroidX Hilt Release Notes：https://developer.android.com/jetpack/androidx/releases/hilt
- Koin Releases, Docs & Compiler Plugin：https://github.com/InsertKoinIO/koin/releases 、 https://insert-koin.io/ 、 https://github.com/InsertKoinIO/koin-compiler-plugin
- Metro Releases, Changelog & Stability/Compatibility Matrix：https://github.com/ZacSweers/metro/releases 、 https://github.com/ZacSweers/metro/blob/main/CHANGELOG.md 、 https://zacsweers.github.io/metro/latest/stability/
- Android Manual Dependency Injection Guide：https://developer.android.com/training/dependency-injection/manual
- AndroidX WorkManager Release Notes & Persistent Work Guide：https://developer.android.com/jetpack/androidx/releases/work 、 https://developer.android.com/develop/background-work/background-tasks/persistent
- Coil 3 Releases, Changelog & Official Docs：https://github.com/coil-kt/coil/releases 、 https://coil-kt.github.io/coil/changelog/ 、 https://coil-kt.github.io/coil/upgrading_to_coil3/ 、 https://coil-kt.github.io/coil/image_loaders/ 、 https://coil-kt.github.io/coil/network/
