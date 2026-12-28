# Loomfeed Android MVP 实施规格与开发切分基线

> **文档角色**：本规格为 [Loomfeed Android MVP 规划地图（Material 3 Expressive RSS 阅读器）](https://github.com/Arvinsyt/Loomfeed/issues/1) 的最终收口产物，整合全部 16 张前置调研/决策/原型工单与 [收口 Loomfeed Android MVP 实施规格与开发切分清单](https://github.com/Arvinsyt/Loomfeed/issues/18) 的跨工单裁定，作为后续工程实施的单一权威索引。
>
> **关联权威文档**：
> - 领域术语表：[GLOSSARY.md](../GLOSSARY.md)（所有实体、状态与流程术语均以该表为准）
> - 架构决策记录（ADR）：
>   - [ADR-0001：退订保留已收藏文章为 Detached Article](adr/0001-detached-starred-articles.md)
>   - [ADR-0002：自研轻量 Feed 解析层](adr/0002-custom-feed-parser.md)
>   - [ADR-0003：原生 Compose 块级渲染 + 复杂表格按需沙箱 WebView](adr/0003-hybrid-compose-article-renderer.md)
>   - [ADR-0004：Room 3 + Bundled SQLite + Paging 3](adr/0004-room3-with-bundled-sqlite.md)
>   - [ADR-0005：轻量手动 DI（AppContainer）](adr/0005-manual-di-app-container.md)
>   - [ADR-0006：应用层 CJK 预分词 + FTS5 unicode61](adr/0006-cjk-fts5-pretokenization.md)
> - 一次性视觉交互原型（归档于独立分支，不合入 `main`）：
>   - 主信息流与核心导航（方案 A · 织物浮岛卡片）：`prototype/feed-navigation` 分支 `docs/prototypes/feed-navigation-prototype.html`
>   - 文章阅读页与沉浸交互（方案 A · 纸感书刊）：`prototype/article-reader` 分支 `docs/prototypes/article-reader-prototype.html`

---

## 1. 产品范围与硬边界

- **目标形态**：面向 Android 手机竖屏、日常自用可用、纯本地单设备离线优先的个人 RSS / Atom / JSON Feed 阅读器（简体中文界面，全部文案走 `strings.xml`）。
- **MVP 核心能力**：主页 URL `Feed Discovery`、单层 `Folder` 组织、已读/未读与收藏状态、离线正文与按需图片缓存、本地简体中文 FTS5 全文搜索、手动下拉与后台静默 `Sync`、`OPML Transfer`、Material 3 Expressive 浅色/深色/AMOLED/Dynamic Color 主题与实时阅读排版调节、原文 Custom Tabs 兜底。
- **明确 Out of Scope（MVP 不做）**：
  - 第三方云同步服务（FreshRSS、Miniflux、Feedbin、Google Reader API、自建后端与账号体系）。
  - AI 摘要/翻译、播客音频播放、视频原生播放器。
  - 内置网页正文爬虫抓取（Readability）；仅摘要源统一展示源自带内容并提供打开原文兜底。
  - 系统新文章推送通知（后台定时拉取保持完全静默）。
  - 平板/折叠屏双栏自适应布局、桌面小组件（App Widget）。
  - 自定义过滤/静音规则、划线高亮与笔记、阅读统计面板、除 OPML 外的全量备份迁移、RSSHub 专项适配、多语言本地化。

---

## 2. 跨工单一致性最终裁定

本节记录收口阶段（[收口 Loomfeed Android MVP 实施规格与开发切分清单](https://github.com/Arvinsyt/Loomfeed/issues/18)）对跨工单细节冲突与边界缺口的最终裁定，开发实施以本节为准：

1. **「5 分钟防重跳过」仅作用于后台周期 `Sync`**：
   - 距 `lastGlobalSyncAt` 不足 5 分钟的静默跳过仅适用于 WorkManager 后台周期 `Sync`（避免紧接前台同步后重复触发）。
   - 用户主动下拉的手动 `Sync` **始终真实执行**（若某 `Feed` 已在 `SyncCoordinator.inFlightFeedIds` 飞行中则直接挂接复用；批量手动 `Sync` 仍遵守 `ETag`/`If-Modified-Since` `304` 与连续失败 ≥ 3 次源退避；单源手动重试无视退避直连）。
   - 下拉指示器 `400ms` 最短展示防闪烁规则专用于 `304` 极速返回或挂接即将结束的飞行中任务；设备纯离线拦截时立即收起并弹离线 `Snackbar`。
2. **阅读页 4 选 1 主题快捷切换 ↔ 设置页外观项双向映射**：
   - DataStore 保持双字段 `themeMode(SYSTEM / LIGHT / DARK)` + `useAmoledBlack: Boolean`（确保「跟随系统 + AMOLED 纯黑」随系统日夜自动生效）。
   - 阅读页排版底栏 4 选 1 快捷胶囊（`跟随系统 / 浅色 / 深色 / 纯黑 AMOLED`）映射规则：
     - **高亮状态**：`SYSTEM` →「跟随系统」；`LIGHT` →「浅色」；`DARK && !useAmoledBlack` →「深色」；`DARK && useAmoledBlack` →「纯黑 AMOLED」。
     - **点击写入**：点「跟随系统」或「浅色」仅更新 `themeMode`、保留用户原有 `useAmoledBlack`；点「深色」写 `DARK + useAmoledBlack = false`；点「纯黑 AMOLED」写 `DARK + useAmoledBlack = true`。
3. **设置页第 2 组最终命名**：定名为 **「阅读与浏览器」**，收敛 4 项（正文字号、正文行距、正文字体族、打开链接方式）。
4. **`Detached Article` 取消收藏防误删保护**：
   - 对 `Detached Article` 取消收藏（列表左滑、长按菜单或阅读页浮栏点星）统一弹出轻确认 `AlertDialog`（「取消收藏将永久移除这篇来自已退订源的文章，且无法通过同步找回」），防止永久误删；若在阅读页内确认删除，自动平滑步进至当前快照队列的下一篇（无下一篇时返回上一页）。普通活跃源取消收藏保持无弹窗即时切换。
5. **`Detached Article` 重新订阅自动重连时机**：
   - 通过 `Feed Discovery` 或 `OPML Transfer` 重新订阅与已有 `Detached Article` 相同 `Canonical Feed URL` 的 `Feed` 时，在**插入新 `Feed` 的同一 Room 事务内立即重连**所有匹配 `originCanonicalUrl` 的 `Detached Article`（回填 `feedId`、清空来源快照，并在 `Display Title` 变更时同步更新 `article_fts`），确保后续首轮 `Sync` 直接命中标准源内三级判重且零重复。
6. **跨页转场与零内容搜索入口**：
   - MVP **不引入**跨页 `SharedTransitionLayout`（统一采用 Navigation 3 分层 Expressive 转场与 `predictivePopTransitionSpec`）。
   - 当本地既无活跃 `Feed` 又无 `Detached Article` 时，隐藏「信息流」顶栏搜索图标，与零订阅引导态保持一致。

---

## 3. 工具链基线与核心依赖矩阵

| 类别 | 选型与锁定版本 | 关键约束与说明 |
| :--- | :--- | :--- |
| **工程构建** | AGP `9.5.3`（Built-in Kotlin）、Gradle `9.6.0`、Kotlin `2.2.10` | 开启 `org.gradle.configuration-cache=true`；仅当 Slice 0 实测 Room 3 metadata 硬阻断时再升 Kotlin `2.3.x` |
| **Android SDK** | `minSdk = 24`、`compileSdk = 37.1`（`minorApiLevel = 1`）、`targetSdk = 37` | `compileOptions` Java 11 + `isCoreLibraryDesugaringEnabled = true` + `com.android.tools:desugar_jdk_libs_nio:2.1.5` |
| **UI 与设计系统** | `compose-bom = 2026.12.00`（`material3:1.5.0` Expressive）、Material Symbols Rounded XML | 不引入 `material-icons-extended`；图标统一 Weight `400` / Grade `0` / `24dp` XML（导航与 `Starred` 成对 `FILL=0/1`） |
| **本地持久化与分页** | `androidx.room3:3.0.3`（KSP `2.3.x`）+ `androidx.sqlite:sqlite-bundled:2.7.1` + `androidx.paging:3.5.3` | 导出 `schemas/` JSON 用于迁移测试；长列表走 `room3-paging`，订阅目录与单篇阅读走普通 `Flow`（ADR-0004） |
| **偏好存储** | `androidx.datastore:datastore-preferences:1.3.0` | 通过强类型 `UserPreferencesRepository` 暴露 `Flow<UserPreferences>` |
| **导航框架** | `androidx.navigation3:navigation3-{runtime,ui}:1.2.2` + `lifecycle-viewmodel-navigation3:2.11.1` | 配合 `@Serializable` `NavKey`，自持 `NavBackStack` 与原生 `predictivePopTransitionSpec` |
| **依赖注入** | 轻量手动 DI（`AppContainer` + `CreationExtras` Factory + 自定义 `WorkerFactory`） | 全工程坚持标准构造函数注入，零额外 DI 插件（ADR-0005） |
| **后台调度** | `androidx.work:work-runtime-ktx:2.12.0` | `Application` 实现 `Configuration.Provider`，`ExistingPeriodicWorkPolicy.KEEP` / `UPDATE` |
| **网络与解析** | `OkHttp 4.12.1` + `okhttp-brotli:4.12.1`、`kotlinx-serialization-json:1.9.0`、`org.jsoup:jsoup:1.24.1`、内置 `XmlPullParser` / `XmlSerializer` | 自研 RSS / Atom / JSON Feed 解析与 Jsoup 宽容 XML 二级抢救（ADR-0002）；OkHttp 与 Coil 3 共享连接池 |
| **图片加载** | `Coil 3.6.3`（`coil-compose`、`coil-network-okhttp`、`coil-gif`） | 传入 Coil 的 `OkHttpClient` **不挂载** OkHttp `Cache`，由双 `DiskCache` 管理落盘 |
| **原文与复杂表格** | `androidx.browser:browser:1.10.0`、`androidx.webkit:webkit:1.17.1` | 全屏 Custom Tabs（`AndroidManifest.xml` 声明 `<queries>`）；复杂表格走禁 JS 只读沙箱 WebView（ADR-0003） |

---

## 4. 工程架构与单模块 `:app` 包边界

MVP 采用**单 Gradle 模块 `:app` + 严格包边界**，精简 MVVM + 全状态驱动 UDF：

```text
com.arvinsyt.loomfeed
├── core/
│   ├── model/         # 纯领域实体与值对象（Feed/Folder/Article/DetachedArticle/FeedStatus/ReadingProgress/SyncError/UserPreferences）
│   ├── feed/          # 纯算法引擎（RSS/Atom/JSON 解析、Feed Discovery、OPML Transfer、HTML 净化与 Block AST；注入 XmlPullParser 工厂）
│   ├── network/       # OkHttp + okhttp-brotli 客户端、超时/体积/并发护栏、网络连通性探测
│   ├── database/      # Room 3 @Database/@Entity/@Dao/@Fts5、BundledSQLiteDriver 与迁移
│   ├── datastore/     # DataStore Preferences 数据源封装
│   ├── data/          # Repositories、SyncCoordinator 及跨库事务 UseCase（不写纯透传 UseCase）
│   ├── work/          # SyncWorker、自定义 WorkerFactory 与周期调度
│   ├── designsystem/  # M3 Expressive 主题、色板、排版、MotionScheme、空态与形状组件
│   └── ui/            # 跨特性业务组件（文章卡片、排版与主题 Sheet、全屏看图器、Custom Tabs 封装）
├── feature/
│   ├── feed/          # 信息流主页、单 Feed / 单 Folder 文章列表
│   ├── starred/       # 收藏列表（含 Detached Article）
│   ├── subscriptions/ # 订阅目录、添加订阅 Sheet、编辑订阅与 Folder 管理
│   ├── reader/        # 阅读页、脚注 Sheet、复杂表格沙箱 WebView
│   ├── search/        # 上下文实时搜索
│   └── settings/      # 4 组设置页与 OPML 入口
├── navigation/        # Navigation 3 NavKey、顶层 3 Tab NavBackStack 与 NavDisplay 装配
└── di/                # AppContainer、ViewModelProvider.Factory 与 LoomfeedApplication
```

**工程铁律**：
1. `feature/*` 之间禁止直接互引，跨页跳转经 `navigation/` 的 `NavKey`，共享组件下沉至 `core/ui` / `core/designsystem`。
2. `core/model` 与 `core/feed` 禁止依赖 `core/database`、`core/ui`、`feature/*` 及 Android UI/框架类（`core/feed` 注入 `XmlPullParser` 工厂，生产用 `android.util.Xml.newPullParser()`，JVM 单测用 `kxml2`）。
3. `feature/*` 仅通过 `core/data` 读写数据，禁止直接引用 DAO、`core/network` 或 `core/datastore`。
4. 可预期业务失败走结构化 `sealed interface` 返回值（中文文案映射留在 UI 层），所有 `suspend` 捕获块严禁吞掉 `CancellationException`。
5. 持久错误与瞬态 `Snackbar`（带唯一 `id` + `onMessageShown(id)` 显式消费）全部纳入不可变 `UiState`，不使用 `SharedFlow(replay = 0)`；全工程注入 `DispatcherProvider` 与 `Clock`。

---

## 5. 数据模型、离线缓存、搜索与同步规格

### 5.1 Room 3 五表模型与领域不变量

1. **`folders`**：`id`、`name`、`normalizedName`（`UNIQUE`，存 `trim().lowercase()`）、`createdAt`。删除 `Folder` 仅解除归属，旗下 `Feed` 移回 `Unfiled`（`ON DELETE SET NULL`）。
2. **`feeds`**：`id`、`canonicalUrl`（`UNIQUE`）、`siteUrl`、`remoteTitle`、`customTitle`、`folderId`、`faviconUrl`、`etag`、`lastModified`、`feedStatus`（`HEALTHY`/`FAILING`）、`consecutiveFailures`、`lastErrorCode`、`lastErrorSummary`、`lastErrorDetail`、`backoffUntil`、`lastSyncedAt`、`lastSuccessSyncAt`、`createdAt`。展示与 OPML 导出取 `Display Title`（`customTitle` 优先，其次 `remoteTitle`）。
3. **`articles`**：`id`、`feedId`（可空外键）、`originFeedTitle`、`originCanonicalUrl`、`originSiteUrl`、`remoteId`、`canonicalLink`、`contentFingerprint`、`title`、`author`、`summary`、`bodyHtml`（入库净化后的干净 HTML）、`bodyPlainText`、`coverImageUrl`、`publishedAt`、`fetchedAt`、`effectiveDate`（`min(publishedAt, fetchedAt)`，缺失取 `fetchedAt`）、`isRead`、`readAt`、`isStarred`、`starredAt`、`readingProgressBlockIndex`、`readingProgressBlockOffset`。
   - **关键索引**：`(effectiveDate DESC)`、`(isRead, effectiveDate DESC)`、`(isStarred, starredAt DESC)`、`(feedId, remoteId)`、`(feedId, canonicalLink)`、`(feedId, contentFingerprint)`、`(isRead, isStarred, readAt)`。
   - **单源判重与合并**：批次内按首次出现去重；跨次按 `remoteId` → `canonicalLink` → `contentFingerprint` 判重，若 `remoteId` 变更但 `canonicalLink` 命中则回退更新 `remoteId`；内容变更静默覆盖正文/元数据且严格保留 `Read Status` 与 `Starred`（`Body` 更新时清零 `Reading Progress`）。
   - **退订与重订**：退订事务删除未收藏文章与 `article_fts` 行，将 `Starred` 文章转为 `Detached Article`；重订同 `Canonical Feed URL` 时在插入新 `Feed` 同事务内立即重连；对 `Detached Article` 取消收藏经确认后删除。
   - **`Mark All as Read`**：按全部 / 单 `Folder` / 单 `Feed` 作用域，对 `fetchedAt <= cutoff` 的 `Unread` 文章标 `Read` 并写入 `readAt`，不影响 `Starred`。
4. **`purged_articles`（轻量墓碑）**：`id`、`feedId`（`ON DELETE CASCADE`）、`remoteId`、`canonicalLink`、`contentFingerprint`、`purgedAt`。
   - 自动清理仅作用于「`Read` 且未 `Starred`」文章（`Starred` 与 `Unread` 永不自动清理），按 `Read At` 计时（默认 `30 天`，可选 `7/30/90 天/永不`）叠加单源最多 `500` 篇已读未收藏硬上限。
   - 清理写入墓碑防止下次 `Sync` 复活；非 `304` 且条目非空的成功 `Sync` 后自动清除该源下「本次未出现且 `purgedAt` 满 7 天」的过期墓碑。
   - 清理按 **24 小时节流**搭便车于后台 `Sync`（关闭后台同步时于启动空闲或手动全量 `Sync` 兜底）；设置页调短周期确认后立即异步执行一次。
5. **`article_fts`（FTS5 `unicode61` 虚表）**：`rowid = articles.id`，4 列预分词索引（`titleTokens`、`feedTitleTokens`、`authorTokens`、`bodyTokens`，ADR-0006）。
   - 查询防抖 `250ms`，空格多词 `AND` 交集，连续 2+ 汉字组紧邻短语、拉丁/数字前缀匹配，严格转义 FTS5 特殊符号。
   - 按 `bm25(article_fts, 10.0, 5.0, 3.0, 1.0)` 排序，同分按 `Effective Date` 倒序；高亮与上下文片段（前 20 字 + 命中词 + 后 60 字）在 Kotlin 层基于原文计算。
   - 所有文章写删清理、`Detached Article` 重连及 `Feed` `Display Title` 变化均在同 Room 事务同步维护 `article_fts`。

### 5.2 DataStore 偏好键与设置页 4 组全表

`UserPreferences`（DataStore Preferences）覆盖以下键：
- **外观**：`themeMode`（`SYSTEM` 默认 / `LIGHT` / `DARK`）、`useAmoledBlack`（`false`）、`useDynamicColor`（API 31+ 默认 `true`）。
- **阅读与浏览器**：`readerFontSizeSp`（`14/15/16 默认/18/20`）、`readerLineHeight`（`1.5f/1.7f 默认/1.9f`）、`readerFontFamily`（`SANS` 默认 / `SERIF`）、`openLinksInCustomTabs`（`true` 默认）。
- **同步、缓存与清理**：`backgroundSyncInterval`（`OFF/30m/1h 默认/4h/12h/24h`）、`syncWifiOnly`（`false`）、`loadImagesWifiOnly`（`false`）、`readRetentionPolicy`（`DAYS_7/DAYS_30 默认/DAYS_90/NEVER`）、`lastGlobalSyncAt`、`lastCleanupAt`。

**设置页（从「订阅」页顶栏齿轮进入，`SegmentedListItem` 4 组）**：
1. **外观与主题**：深浅模式、纯黑 AMOLED 开关、Dynamic Color 开关（仅 API 31+ 显示）。
2. **阅读与浏览器**：正文字号（5 档）、正文行距（3 档）、正文字体族（无衬线 / 衬线）、打开链接方式（应用内标签页 / 外部默认浏览器）。
3. **同步与数据**：① 后台自动同步频率（副标题显上次同步相对时间）；② 仅 Wi-Fi 下后台同步（关闭后台同步时禁用）；③ 仅 Wi-Fi 加载图片；④ 历史已读文章清理周期（副标题注明收藏与未读永久保留）；⑤ 清理图片缓存（展示 `image_cache` 占用，轻确认清空且**保留 `favicon_cache`**）；⑥ 导入 OPML / 导出 OPML（零活跃 `Feed` 时导出禁用）。
4. **关于**：版本号与开源许可。

### 5.3 网络抓取、解析容错、`Feed Discovery`、后台 `Sync` 与 `OPML Transfer`

- **HTTP 礼仪与护栏**：`User-Agent: Loomfeed/<versionName> (Android; +https://github.com/Arvinsyt/Loomfeed)`；支持 `ETag` / `Last-Modified`（仅抓取且解析成功时持久化缓存头）；超时 `connect 10s / read 15s / call 25s`；单 Feed 体积上限 `5 MB`、网页 `<head>` 扫描上限 `1 MB` 遇 `</head>` 即停；批量并发全局最多 `6`、同 `host` 最多 `2`。
- **URL 规范化与重定向**：`scheme`/`host` 小写、去默认端口与 `#fragment`、保留 `query` 顺序、不强改末尾 `/`；`301`/`308` 自动更新 `Canonical Feed URL`（与既有源碰撞时拒绝合并、标 `Failing` 并提供跳目标源/退订重复源快捷操作）；`302`/`307` 仅临时跟随。
- **`Feed Status` 与退避**：单次失败即标 `Failing` 并递增 `consecutiveFailures`（纯离线拦截绝不污染 `Feed Status`）；批量/后台 `Sync` 在连续失败 ≥ 3 次后阶梯退避（`1h → 4h → 12h → 24h`），`410` 直接 `24h`，`429`/`503` 优先遵守 `Retry-After`；手动单源重试无视退避直连。
- **解析容错与字段提取**：编码嗅探（BOM → HTTP charset → XML prolog）→ 非法控制字符与孤立 `&` 预处理 → `XmlPullParser`（异常时回退 `Jsoup` 宽容 XML）；维护 `xml:base` 栈补全相对 URL；`Summary` 截断 `240` 字；封面缩略图结构化媒体优先再回退正文首图（过滤 `< 100px`、追踪像素、`data:`、`.svg`）；Favicon 仅订阅发现时探网页位图图标（48–192px）→ Feed 图标 → `/favicon.ico`。
- **`Feed Discovery`**：裸域名补 `https://`（失败回退 `http://`）→ 直连嗅探 → HTML `<head>` `<link rel="alternate">` → 有限常见路径兜底；前 5 个非评论候选源并发 `GET`（单路 `8s`）预检收敛 `301`/`308` 与已订阅校验；评论源沉底不预选，默认预选首个主源。
- **离线图片缓存**：按需缓存（不做后台预下载），主缓存 `cacheDir/image_cache`（`256 MB` 且 ≤ 可用空间 `5%`），Favicon 独立缓存 `cacheDir/favicon_cache`（`16 MB`）；开启「仅 Wi-Fi 加载图片」处于计量网络时 Favicon 豁免、列表缩略图未命中直接收起、正文图未命中展示卡片并支持点击单张穿透加载。
- **WorkManager 与前后台互斥**：零订阅不注册周期任务，新增订阅幂等注册（`KEEP`），修改频率走 `UPDATE`（选关闭则取消）；默认 `CONNECTED`（开仅 Wi-Fi 切 `UNMETERED`）+ 硬开 `requiresBatteryNotLow` / `requiresStorageNotLow`；一轮结束恒返回 `Result.success()`。进程内由 `SyncCoordinator` 维护 `inFlightFeedIds` 互斥；App 冷启动/切前台不自动触发 `Sync`。
- **`OPML Transfer`**：SAF `OpenDocument` 放宽 `*/*`，限制 `5 MB`，本地编码嗅探流式导入（多层 `<outline>` 按 ` / ` 拼接展平，跳过空分组/文件内重复/本地已有 `Canonical Feed URL`，`title`/`text` 作为初始 `Remote Title`）；展示进度对话框与结果摘要弹窗，在线时对新增 `X` 个源发起非阻塞异步首轮 `Sync`（顶栏下方轻量进度条），离线时保持初始 `Healthy` 静默顺延。导出严格 UTF-8 缩进 OPML 2.0（`Display Title` + `Canonical Feed URL` + `htmlUrl`，`Unfiled` 置顶层），默认文件名 `loomfeed-subscriptions-YYYYMMDD.opml`。

---

## 6. Material 3 Expressive 视觉、交互、阅读器与无障碍基线

### 6.1 主题色板、排版与组件红线

- **视觉气质**：温润织物 / 纸感编辑风；静态种子色参考实测基线：
  - **浅色纸白**：`surface #FBF9F5` / `surfaceContainerLow #F4F0E9` / `surfaceContainer #EDE8DF` / `primary #3A5A78` / `tertiary #9A6B3E`
  - **温润深色**：`surface #141413` / `surfaceContainerLow #1C1C1A` / `surfaceContainer #22211F` / `primary #A3C9EB` / `tertiary #E5B689`
  - **AMOLED 纯黑**：`surface / surfaceContainerLowest #000000`、`surfaceContainerLow #111110`、`surfaceContainer #181816`、`surfaceContainerHigh #22221F`
  - **语义色统一映射**：`Unread` → `primary`，`Starred` → `tertiary`，`Failing` → `error` / `errorContainer`；API 31+ 默认开 Dynamic Color。
- **字体与字阶**：全系统字体零包体增量，中文正文 `0.sp` 字距、默认 `1.7x` 行高，数字元信息开启 `tnum`；已读/未读双维区分（`Unread`: `surfaceContainerLow` + `6.dp` `primary` 圆点 + `titleMediumEmphasized` `onSurface`；`Read`: `surfaceContainerLowest` + 无圆点 + `titleMedium` `onSurfaceVariant` + 缩略图降明度）。
- **克制红线**：`MaterialShapes` 有机多边形仅限空态主视觉容器与极少量状态点缀；文章列表滚动加载零逐项入场动画。

### 6.2 顶层导航与方案 A「织物浮岛卡片」

- **3 目的地贴底 `NavigationBar`**（无侧滑抽屉）：「信息流」（挂全局未读数 `primary` 徽章）→「收藏」（按 `Starred At` 倒序，承载 `Detached Article`）→「订阅」（`SegmentedListItem` 叠层、`Folder` 头部融入顶部段、`Unfiled` 置底、右下角添加订阅 FAB）。
- **顶栏与筛选**：顶层页采用 `MediumFlexibleTopAppBar`；「信息流」与 `Folder`/单 `Feed` 列表顶栏下方吸顶 Connected `ToggleButton`（「未读 N」/「全部 M」），固定按 `Effective Date` 倒序，默认落地「信息流 → 未读」。
- **卡片与手势**：`16.dp` 浮岛卡片（间距 `8.dp`、左右边距 `12.dp`）、顶置 `18.dp` Favicon（缺失回退首字 tonal 徽章）+ `Display Title` + 相对时间 + 右侧 `tertiary` 星标、左侧 2 行标题 + 2 行 `Summary` + 右侧 `82×82.dp` 1:1 圆角方图（无图收起）。
  - **左/右滑**：`72.dp` 越阈确认 + `112.dp` 橡胶阻尼上限 + 单次 `GestureThresholdActivate` 触觉；`WindowInsets.systemGestures`（兜底 `24.dp`）边缘绝对优先不设 `systemGestureExclusionRects`；`|dx| > 1.5 × |dy|` 方向锥且垂直滚动/fling 期间锁死横滑；仅文章卡片挂载。
  - **未读留存差异**：点进阅读页（自动标 `Read`）返回「未读」时本次会话留位变已读样；直接右滑标 `Read` 立即折叠移出并弹「已标为已读 · 撤销」`Snackbar`。长按弹上下文 `ModalBottomSheet`。
  - **空态与错误反馈**：无独立首次引导页，零订阅统一展示「添加订阅 / 导入 OPML」双入口引导态；不设常驻离线横幅；批量 `Sync` 全成功静默收起，部分失败弹「同步完成，有 N 个订阅源失败 · 查看」`Snackbar`（不含冷却跳过源）。

### 6.3 方案 A「纸感书刊」阅读器、全屏看图器与原文兜底

- **阅读页布局**：初始透明、滚离切换阶层色的极简 `TopAppBar`（返回 / 来源名 / 分享）+ 纯纸左对齐头部（胶囊来源条 + `headlineSmallEmphasized` 主标题 + 作者与 `Effective Date` + `36×2.5.dp` `primary` 织物短线）+ `20.dp` 边距 `LazyColumn` 正文（入库 Jsoup 白名单剥离内联样式、阅读时 `Dispatchers.Default` 异步转 Block AST + LRU 10 篇缓存、连续段落合并分组置入 `SelectionContainer`、代码块横滑一键复制、简单表格原生渲染、含合并单元格或 `> 4 列` 或 `> 20 行` 复杂表格弹带原生顶栏关闭的禁 JS 只读沙箱 WebView、页内脚注 `ModalBottomSheet` 预览、不做封面横幅防首图重复）+ 文末全宽 tonal「阅读原文（域名）」+ 双列对称 `16.dp`「上一篇 / 下一篇」导航卡。
- **沉浸浮栏与排版底栏**：底部居中 tonal 4 键 `HorizontalFloatingToolbar`（切换已读 / 切换收藏 / `Aa` 排版 / 打开原文），下滑超 `46.dp` 隐藏，轻上滑 `24.dp` / 轻点正文空白 / 到顶或文末唤出；点 `Aa` 唤起 `28.dp` 极淡遮罩紧凑 `ModalBottomSheet` 一屏直达字号 / 行距 / 字体族 / 4 选 1 主题快捷切换，零闪烁保持 `LazyColumn` 锚点。
- **`Reading Progress`**：以 `(blockIndex, blockOffsetFraction)` 持久化静默恢复，滚过头部后 `500ms` 防抖落盘，回顶 / 读到文末 / `Sync` 更新 `Body` 时清零；手动切回 `Unread` 保留进度；顶部不加进度条。
- **正文图片与看图器**：常规大图（≥ `120dp`）看图优先（被网页 `<a>` 包裹时底栏提供「打开关联链接」按钮、长按提供三项轻菜单）；纯黑 Edge-to-Edge 画廊（`HorizontalPager` + `1x–5x` 双指/双击缩放 + 放大态边缘移交翻页 + 图注 + `coil-gif` 动图 + 极长竖图顶对齐 + 直读 `DiskCache` 原始字节流保存至 `Pictures/Loomfeed` 或 `FileProvider` 分享）。

### 6.4 动效映射、`Reduce Motion` 与无障碍底线

- **Nav 3 转场**：顶层 3 Tab 纯淡入淡出；二级页/设置/阅读页轻度横滑 + 淡入配原生 `predictivePopTransitionSpec`（`1.0 → 0.92` 跟手微缩 + 视差）；搜索页轻纵移淡入；看图器缩放淡入。
- **`MotionScheme.expressive()` 6 槽位全映射**：`fastSpatialSpec`（控件形变/滑卡图标微弹/浮栏点击）、`defaultSpatialSpec`（阅读页浮栏顶栏收放/BottomSheet/未读折叠/Folder 展开/下拉回弹）、`slowSpatialSpec`（Nav 3 推入弹出/看图器归位）、`fastEffectsSpec`（已读切换/顶栏滚离变色/按钮底色）、`defaultEffectsSpec`（Tab 切换/星标显隐/浮层与淡遮罩）、`slowEffectsSpec`（阅读页整屏主题切换背景过渡）。
- **`Reduce Motion`**：100% 遵循系统「移除动画」（不增设 App 独立开关）：转场即时切换、持续加载指示器降级静态图标 + 文字、卡片横滑保留 1:1 跟手位移但取消弹跳与折叠动画、浮栏/Sheet 即时显隐、正文与看图器 GIF 冻结首帧。
- **TalkBack 与极端字号**：标题标注 `heading()`、装饰元素忽略、脚注自动移焦/还焦、复杂表格沙箱顶部原生关闭栏、TalkBack 开启时阅读页浮栏与看图器浮层禁用自动隐藏；列表卡片 `mergeDescendants = true` + 全部滑读/滑藏/长按操作注册为 Custom Accessibility Actions + `48dp` 触控热区 + `Snackbar` 遵循无障碍推荐时长；**绝不硬锁 `fontScale`**，正文禁用固定高度、`fontScale >= 1.5f` 时卡片放宽标题至 3 行并收敛摘要为 1 行、强制长 URL 软断行。

---

## 7. MVP 垂直开发切片与验收标准（Slice 0–5）

后续开发按以下 6 个可独立编译、可测、可真机/模拟器验收的垂直切片推进：

| 切片 | 范围与核心交付 | 阶段完成定义（DoD） |
| :--- | :--- | :--- |
| **Slice 0 · 工程骨架与工具链实测** | 升级第 3 节全部依赖与 `compileSdk 37.1` / `desugar_jdk_libs_nio:2.1.5`；建立第 4 节单模块 `:app` 包结构、`AppContainer`、`DispatcherProvider`/`Clock`、M3 Expressive 主题（4 色板 + 排版 + `MotionScheme.expressive()`）与 3 Tab 空壳 Nav 3 导航 | **三项前置核验全绿**：① `Kotlin 2.2.10` + Room 3 (`3.0.3`) + KSP `2.3.x` + Configuration Cache 增量构建通过（遇 metadata 硬阻断时再升 Kotlin `2.3.x`）；② API 24 模拟器 `sqlite-bundled:2.7.1` FTS5 建表/查询冒烟通过并记录原生 `.so` 体积增量；③ Debug 与 Release（含 `optimization` 块）可正常编译启动 |
| **Slice 1 · 抓取解析与本地存储引擎** | `core/feed`（RSS/Atom/JSON 解析 + Jsoup 抢救 + `Feed Discovery` + HTML 白名单净化 + `Summary`/封面/Favicon 提取）、`core/network`（条件请求/重定向/碰撞/5 MB 与 6/2 并发护栏）、`core/database`（五表 + `article_fts` CJK 预分词 + 墓碑表 + `schemas/`）、`core/data`（`SyncCoordinator`、三级判重、退订保藏与事务内立即重连、`Fetched At` 截点 `Mark All as Read`） | `core/feed` 与 `core/data` 纯 JVM 单测全绿（覆盖脏 XML、编码嗅探、`xml:base`、重定向碰撞、退避阶梯、离线不污染 `Feed Status`）；内存态 Room 3 + `BundledSQLiteDriver` 事务与中文 1/2/3+ 字 FTS5 集成测试通过 |
| **Slice 2 · 订阅目录与主信息流闭环** | 「订阅」页（`SegmentedListItem` 叠层、`Folder` 增改删、`Feed Discovery` `ModalBottomSheet`、编辑订阅、`Failing` 告警/碰撞快捷闭环/重试）+ 「信息流」「收藏」及单 `Folder`/单 `Feed` 列表（Paging 3 + 方案 A 织物浮岛卡片 + 下拉 `Sync` + `72.dp` 滑读/滑藏 + 轻确认 `Mark All as Read` + `Detached Article` 取消收藏确认 + 零订阅与全页面空态/离线反馈） | 可完成「添加真实源 → 拉取阅读列表 → 滑读/滑藏/撤销 → 分组与退订留存 `Detached Article` → 断网离线浏览与拦截提示」端到端闭环；核心列表 ViewModel 单测通过 |
| **Slice 3 · 纸感书刊阅读器、看图器与原文兜底** | 异步 HTML → Block AST 渲染、方案 A 纸感书刊正文（连续段合并选字、代码块复制、简单表格 + 复杂表格禁 JS 沙箱 WebView、脚注 `ModalBottomSheet`、文末「阅读原文」+ 双列上下篇卡）、4 键 `HorizontalFloatingToolbar` 沉浸收放、实时无遮挡排版与 4 选 1 主题底栏、`Reading Progress` 静默恢复与清零、Custom Tabs 集成、纯黑沉浸看图器（缩放/画廊/GIF/长图/保存与分享） | 常见图文/长代码/复杂表格/仅摘要/含动图文章实机阅读流畅无闪烁，排版与主题实时联动且不跳顶，`Reading Progress` 跨重进与切未读/清零均符合规格，离线图片回退与重试正常 |
| **Slice 4 · 中文搜索、`OPML Transfer`、设置页与后台 `Sync`** | 上下文实时 FTS5 搜索（`250ms` 防抖、BM25 加权、原文高亮片段）、`OPML Transfer`（SAF 导入 5 MB 护栏/进度/摘要/在线异步首轮 `Sync`/离线顺延 + OPML 2.0 导出）、4 组设置页（含清理周期、仅 Wi-Fi 控图/同步、保留 Favicon 清理 `image_cache`）、WorkManager 周期静默 `Sync` 与 24h 节流搭便车清理 | 1/2/3+ 字中文与中英混排搜索命中与高亮准确；多层嵌套 OPML 导入展平、跳重与导出合规；WorkManager 约束、前后台互斥（含后台 5 分钟防重）与清理墓碑防复活经测试验证 |
| **Slice 5 · 动效微交互、无障碍与发布验收** | Nav 3 分层转场与 Predictive Back、`MotionScheme.expressive()` 6 槽位微调、`Reduce Motion` 逐项静态降级、TalkBack 语义/焦点/Custom Accessibility Actions、极端 `fontScale` 弹性校验、多配置 `@Preview` 与核心主链路 Compose UI Test、Release R8 混淆规则收尾 | 开关系统「移除动画」、TalkBack 与最大系统字号 × `20sp` 实机验收零阻断/零截断；Release 包无反射/序列化/SQLite 崩溃，全部单测与关键 UI 测试通过 |
