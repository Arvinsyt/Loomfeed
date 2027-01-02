# Loomfeed

一款面向 Android 的**纯本地、离线优先**个人 RSS / Atom / JSON Feed 阅读器，采用 **Material 3 Expressive** 视觉语言与原生 Jetpack Compose 构建。无账号体系、无云端依赖，所有订阅目录、文章正文与搜索索引均安全保存在本地设备。

[![Android CI](https://github.com/Arvinsyt/Loomfeed/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Arvinsyt/Loomfeed/actions/workflows/android-ci.yml)
[![Release](https://img.shields.io/github/v/release/Arvinsyt/Loomfeed)](https://github.com/Arvinsyt/Loomfeed/releases)
![API](https://img.shields.io/badge/Android-7.0%2B%20(API%2024%2B)-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF)

---

## 核心特性

### 订阅发现与目录组织
- **多格式解析与容错**：自研轻量 Feed 解析引擎，原生支持 **RSS / Atom / JSON Feed**，内置编码嗅探、非法控制字符与孤立实体预处理，以及基于 Jsoup 的宽容 XML 二级抢救。
- **自动源发现（Feed Discovery）**：输入网站域名或订阅地址即可自动探测候选源（直连嗅探 → HTML `<link rel="alternate">` → 常见路径兜底），区分主源与评论源，并自动收敛永久重定向（`301`/`308`）与本地去重。
- **简洁清晰的目录结构**：支持单层分组（Folder）与未分组（Unfiled）管理、自定义订阅源标题，以及订阅源健康状态（Healthy / Failing）诊断、失败退避冷却与单源手动直连重试。

### 离线优先与数据安全
- **本地离线阅读与按需图片缓存**：使用 Room 3 + Bundled SQLite 持久化正文与阅读状态；正文/缩略图缓存（`image_cache`）与站点图标缓存（`favicon_cache`）独立隔离，支持「仅 Wi-Fi 加载图片」并在计量网络下单张点击穿透加载。
- **脱钩收藏文章（Detached Article）**：退订订阅源时自动保留已收藏的文章及来源快照（取消收藏时提供防误删二次确认）；日后重新订阅相同规范地址时自动重连归属。
- **智能已读清理与防复活墓碑**：支持按 7 / 30 / 90 天或永不自动清理「已读且未收藏」历史文章，未读与收藏永久保留；通过轻量墓碑表防止已清理文章在后续同步中复活。

### 纸感书刊原生阅读体验
- **原生 Compose 块级渲染**：入库前经 Jsoup 白名单净化剥离脏样式，阅读时异步解析为块级 AST；支持跨段落划词复制、代码块横滑与一键复制、页内脚注底部预览。
- **混合表格渲染**：常规简单表格原生排版渲染；含合并单元格、`> 4 列` 或 `> 20 行` 的复杂表格按需唤起**禁用 JavaScript 的只读沙箱 WebView** 查看。
- **沉浸排版与进度续读**：底部 4 键悬浮工具栏随滚动自动收放，内置实时无遮挡排版/主题底栏（5 档字号、3 档行距、无衬线/衬线字体、4 选 1 主题快捷切换）；静默记录并恢复块级阅读进度（Reading Progress），支持通过 Custom Tabs 或外部浏览器打开原文。
- **纯黑沉浸看图器**：支持 `1x–5x` 双指/双击缩放、多图画廊切换、GIF 动图播放与超长竖图顶对齐，直接读取本地磁盘缓存保存至相册（`Pictures/Loomfeed`）或系统分享。

### 本地中文全文搜索
- 基于 Bundled SQLite **FTS5 (`unicode61`) + 应用层 CJK 预分词**，兼顾中文单字/双字/多词短语及中英混排搜索。
- 按标题、订阅源、作者、正文加权 BM25 排序，支持按全局、收藏、单分组或单订阅源作用域筛选，并在结果列表高亮命中上下文片段。

### 后台同步与 OPML 迁移
- **克制的网络与后台同步**：遵循 `ETag` / `Last-Modified` 条件请求与并发/体积护栏；支持下拉手动同步与 WorkManager 后台周期静默同步（30 分钟至 24 小时可调，支持仅 Wi-Fi 约束，无打扰通知）。
- **OPML 导入导出（OPML Transfer）**：通过系统文件选择器（SAF）流式导入 OPML（多层嵌套自动展平、5 MB 上限、自动去重与新增源异步首轮同步），并支持导出标准 UTF-8 缩进的 OPML 2.0 文件。

### Material 3 Expressive 与无障碍
- 提供**浅色纸白、温润深色、纯黑 AMOLED** 主题，并在 Android 12+ 支持 **Dynamic Color** 动态取色。
- 采用 Navigation 3 分层转场、Predictive Back 预测性返回与 `MotionScheme.expressive()` 弹簧动效；完整遵循系统「移除动画（Reduce Motion）」、TalkBack 语义/自定义无障碍操作与大字号弹性排版。

---

## 下载与安装

- **系统要求**：Android 7.0（API 24）及以上。
- **获取安装包**：前往 [GitHub Releases](https://github.com/Arvinsyt/Loomfeed/releases) 下载已签名的 `loomfeed-<version>.apk` 及对应的 `.sha256` 校验文件进行安装。

---

## 技术栈

| 类别 | 选型与版本 |
| :--- | :--- |
| **语言与构建** | Kotlin `2.2.10`、AGP `9.5.3`（Built-in Kotlin）、Gradle `9.6.0`、JDK `21` |
| **Android SDK** | `minSdk = 24`、`compileSdk = 37.1`、`targetSdk = 37`、`desugar_jdk_libs_nio 2.1.5` |
| **UI 与设计系统** | Jetpack Compose BOM `2026.12.00`（Material 3 Expressive）、`graphics-shapes 1.1.0` |
| **导航与状态** | Navigation 3 `1.2.2`、`lifecycle-viewmodel-navigation3 2.11.1`、单向数据流（UDF） |
| **本地存储与搜索** | Room 3 `3.0.3`（KSP `2.3.16`）、Bundled SQLite `2.7.1`（FTS5）、Paging 3 `3.5.3`、DataStore `1.3.0` |
| **网络与解析** | OkHttp `4.12.1` + `okhttp-brotli`、`kotlinx-serialization-json 1.9.0`、Jsoup `1.24.1`、`XmlPullParser` |
| **图片与网页** | Coil 3 `3.6.3`（Compose / OkHttp / GIF）、AndroidX Browser `1.10.0`（Custom Tabs）、WebKit `1.17.1` |
| **后台调度与 DI** | WorkManager `2.12.0`、轻量手动依赖注入（`AppContainer`） |

---

## 工程结构

项目采用**单 Gradle 模块 `:app` + 严格包边界**（由 `ArchitectureBoundariesTest`、Kotlin `-Werror` 与 Android Lint 保障）：

```text
app/src/main/java/com/arvinsyt/loomfeed/
├── core/
│   ├── model/         # 纯领域实体与值对象（Feed、Folder、Article、UserPreferences 等）
│   ├── feed/          # 纯 JVM Feed 解析、Feed Discovery、OPML Transfer、HTML 净化与 Block AST
│   ├── network/       # OkHttp + Brotli 客户端、超时/体积/并发护栏与网络探测
│   ├── database/      # Room 3 五表模型（含 FTS5 与墓碑表）、BundledSQLiteDriver 与 Schema 导出
│   ├── datastore/     # DataStore Preferences 偏好存储封装
│   ├── data/          # Repositories、SyncCoordinator 与跨表事务逻辑
│   ├── work/          # SyncWorker、自定义 WorkerFactory 与后台周期调度
│   ├── designsystem/  # M3 Expressive 主题色板、排版体系、MotionScheme 与形状组件
│   └── ui/            # 跨特性业务组件（浮岛文章卡片、排版底栏、看图器、Custom Tabs 等）
├── feature/
│   ├── feed/          # 信息流主页、单分组与单订阅源列表
│   ├── starred/       # 收藏列表（含 Detached Article）
│   ├── subscriptions/ # 订阅目录、添加/编辑订阅、分组管理与异常诊断
│   ├── reader/        # 纸感书刊阅读页、脚注预览与复杂表格沙箱
│   ├── search/        # 上下文实时 FTS5 搜索
│   └── settings/      # 外观、阅读与浏览器、同步与数据、关于 4 组设置页
├── navigation/        # Navigation 3 NavKey、顶层 3 Tab NavBackStack 与转场装配
└── di/                # AppContainer、ViewModelProvider.Factory 与 LoomfeedApplication
```

---

## 从源码构建与验证

### 环境准备
- **JDK 21**（推荐 Eclipse Temurin 21）
- **Android SDK**，并安装 `platforms;android-37.1`

### 常用 Gradle 命令

```bash
# 运行全部 JVM 单元测试、Android Lint 并校验测试代码编译
./gradlew :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin

# 构建 Debug APK
./gradlew :app:assembleDebug

# 构建 Release APK（未配置签名时将生成未签名包）
./gradlew :app:assembleRelease

# 在已连接的真机或模拟器上运行 Instrumented Tests
./gradlew :app:connectedDebugAndroidTest
```

> Windows 环境下使用 `.\gradlew.bat` 替代 `./gradlew`，也可以通过 [`scripts/verify-android.ps1`](scripts/verify-android.ps1) 执行设备测试与冷启动校验。

### 本地 Release 签名配置

1. 复制 [`keystore.properties.example`](keystore.properties.example) 为仓库根目录下的 `keystore.properties`（已被 `.gitignore` 忽略），并填写密钥库路径、别名与密码；
2. 或通过环境变量传入 `LOOMFEED_KEYSTORE_PATH`、`LOOMFEED_KEYSTORE_PASSWORD`、`LOOMFEED_KEY_ALIAS`、`LOOMFEED_KEY_PASSWORD`；
3. 运行 `./gradlew :app:assembleRelease`，产物输出至 `app/build/outputs/apk/release/app-release.apk`。

---

## 设计与架构文档

- 产品实施规格与边界定义：[`docs/mvp-spec.md`](docs/mvp-spec.md)
- 领域术语表：[`GLOSSARY.md`](GLOSSARY.md)
- 架构决策记录（ADR）：
  - [ADR-0001：退订保留已收藏文章为 Detached Article](docs/adr/0001-detached-starred-articles.md)
  - [ADR-0002：自研轻量 Feed 解析层](docs/adr/0002-custom-feed-parser.md)
  - [ADR-0003：原生 Compose 块级渲染 + 复杂表格按需沙箱 WebView](docs/adr/0003-hybrid-compose-article-renderer.md)
  - [ADR-0004：Room 3 + Bundled SQLite + Paging 3](docs/adr/0004-room3-with-bundled-sqlite.md)
  - [ADR-0005：轻量手动 DI（AppContainer）](docs/adr/0005-manual-di-app-container.md)
  - [ADR-0006：应用层 CJK 预分词 + FTS5 unicode61](docs/adr/0006-cjk-fts5-pretokenization.md)

---

## 开源致谢

Loomfeed 基于以下优秀开源项目构建：AndroidX（Jetpack Compose、Material 3、Room 3、Bundled SQLite、Paging 3、Navigation 3、DataStore、WorkManager、Browser、WebKit）、Kotlin / Coroutines / Serialization、Coil 3、OkHttp / Okio 与 Jsoup。
