# Jetpack Compose Material 3 Expressive 可用 API 与版本矩阵调研

> **调研日期**：2026-12-28  
> **对应 Issue**：`Arvinsyt/Loomfeed#3`  
> **项目基线**：`gradle/libs.versions.toml`（`agp = "9.5.3"`、`kotlin = "2.2.10"`、`composeBom = "2026.02.01"`）、`app/build.gradle.kts`（`minSdk = 24`、`compileSdk = 37`、`targetSdk = 37`、`JavaVersion.VERSION_11`）  
> **来源原则**：全部关键结论均以一手权威来源（Android Developers 官方文档与 Release Notes、Material Design 3 官方规范、AndroidX 官方 API 参考）为依据；未能从公开一手文档逐项核实的细节均已明确标注「待实测/未在公开一手文档确认」。

---

## 1. 版本映射与依赖要求

### 1.1 项目现有 `compose-bom = "2026.02.01"` 的映射与阻塞项

根据 Android Developers 官方 [BOM to library version mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping) 与 [Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)：

| 维度 | 项目当前配置 | 映射版本 / 事实 | 结论 |
| :--- | :--- | :--- | :--- |
| Compose BOM | `androidx.compose:compose-bom:2026.02.01` | — | 对应 Compose Core `1.10.x`（具体补丁号待 Gradle 解析确认） |
| Material 3 | `androidx.compose.material3:material3` | **`1.4.0`** | **不包含任何 Material 3 Expressive API** |
| Window Size Class | `androidx.compose.material3:material3-window-size-class` | **`1.4.0`** | — |
| Material 3 Adaptive | `androidx.compose.material3.adaptive:adaptive*` | **`1.3.0`** | 可选依赖，当前项目未引入 |

**核心阻塞发现**：根据官方 [Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)，Google 在 **`1.4.0-beta01`** 阶段将所有带有 `@ExperimentalMaterial3ExpressiveApi`（及 `@ExperimentalMaterial3ComponentOverrideApi`）标注的公开 API 从 `1.4.0` 发布分支中**完全移除**，官方变更说明原文为：

> *"All public APIs tagged with `ExperimentalMaterial3ExpressiveApi` or `ExperimentalMaterial3ComponentOverrideApi` have been removed, please switch to 1.5.0-alpha to continue enjoying these features."*

因此，Loomfeed 维持当前的 `compose-bom = "2026.02.01"`（即 `material3:1.4.0`）**无法编译或调用**任何 Material 3 Expressive 主题、动效或组件 API，**必须升级依赖版本**。

### 1.2 官方最新版本矩阵（截至 2026 年 12 月底）

根据 [Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)、[BOM to library version mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping) 与 [Material Design 3 官方博客](https://m3.material.io/blog)：

| 通道 | `androidx.compose.material3:material3` | 对应 Compose BOM | 对应 Compose Core | 状态说明 |
| :--- | :--- | :--- | :--- | :--- |
| **当前项目基线** | `1.4.0` | `2026.02.01` | `1.10.x` | 无 M3 Expressive API；不再默认传递引入 `material-icons-core` |
| **最新稳定版（推荐）** | **`1.5.0`** | **`2026.12.00`**（最早自 `2026.11.01` 引入 `1.5.0`） | `1.13.x`（`2026.12.00` 对应 `1.13.1`，精确补丁待 Gradle 解析确认） | **Material 3 Expressive 首个生产稳定版**；新增 `androidx.compose.material3:material3-ripple`（支持 Inset Focus Rings）；同时 Material 2 (`androidx.compose.material`) 正式废弃 |
| **Beta / RC** | 无 | — | — | 官方当前仅维护 Stable `1.5.0` 与 Alpha `1.6.0-alpha03` 两条通道 |
| **最新 Alpha** | **`1.6.0-alpha03`**（2026-12-16 发布） | `2026.12.01`（Alpha BOM，精确映射待官方页二次确认） | `1.14.0-alpha*` | 仅含最新演进特性（如 `Typography()` 默认将未显式传入的 `*Emphasized` 映射到强调字阶而非复制基线样式），不建议主干直接采用 |

### 1.3 `1.5.0` 中 Material 3 Expressive API 的稳定度分层

据 [Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3) 与 [Material 3 Expressive 官方发布说明](https://m3.material.io/building-with-m3-expressive)，`1.5.0` 大幅削减了实验性 API 表面积，将核心与大量 Expressive API 晋升为稳定：

- **官方明确在 `1.5.0` 晋升稳定（无需或已移除实验标注）的范畴**：
  - 核心 Expressive 设计系统基础：Expressive 色彩方案、形状体系、物理弹簧动效体系（`MotionScheme`）、`Typography` 全局自定义字体（`defaultFontFamily`）。
  - 核心与 Expressive 组件：Toggle Buttons、Split Buttons、Button Groups、Floating Toolbars / FAB Menus、Wavy Progress Indicators、Flexible Top/Bottom App Bars（`TopAppBar`、`MediumFlexibleTopAppBar`、`LargeFlexibleTopAppBar`、`TwoRowsTopAppBar`、`FlexibleBottomAppBar`）、`SegmentedListItem`、Nested Menus、状态化 `Slider`/`RangeSlider`（`SliderState`）、`SearchBar`（含 `ExpandedDockedSearchBarWithGap`、`ExpandedFullScreenContainedSearchBar`）、`BasicAlertDialog`、Time/Date Pickers。
- **在 `1.5.0` 仍可能要求 `@ExperimentalMaterial3ExpressiveApi` 的 API（需升级后编译实测逐项核对）**：
  - `LoadingIndicator` / `ContainedLoadingIndicator`（在 `1.5.0-alpha*` 期间稳定化状态曾有反复，最终 `1.5.0` 正式包是否移除 `@ExperimentalMaterial3ExpressiveApi` **待升级后编译实测确认**）。
  - `MaterialShapes` 及部分独立自定义形状变形（Morphing）工具、`MaterialExpressiveTheme` / `expressiveLightColorScheme` 在部分重载上是否完全去除 `@ExperimentalMaterial3ExpressiveApi`（线上 KDoc 镜像同时存在 1.5 alpha 与 1.5 正式版快照，**待升级至 `1.5.0` 后以编译器检查结果为准**）。
  - 部分复合型搜索/应用栏（如 `AppBarWithSearch`）及高级 Carousel 视差修饰符。

### 1.4 升级 `1.5.0` / BOM `2026.12.00` 的工具链硬性前置条件

根据 [Compose UI Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-ui) 与 [AGP 9.0 Release Notes](https://developer.android.com/build/releases/agp-9-0-0-release-notes)：

1. **Kotlin 版本**：要求 **Kotlin `2.2+`**。Loomfeed 当前为 `kotlin = "2.2.10"`，**已满足**。
2. **`compileSdk` 要求（需修改 `app/build.gradle.kts`）**：升级至 Compose BOM `2026.11.01` / `2026.12.00`（Compose `1.13.x` + Material 3 `1.5.0`）要求 **`compileSdk = 37.1`**，因为底层 Compose AAR 的 `minCompileSdk` 指向次级 API 级别 `37.1`，使用 `37`（即 `37.0`）将触发构建校验报错。在 AGP 9 DSL 下写法为：
   ```kotlin
   android {
       compileSdk {
           version = release(37) {
               minorApiLevel = 1
           }
       }
   }
   ```
   同时需在本地与 CI 的 Android SDK Manager 中安装 `platforms;android-37.1`。
   > **待实测确认**：若仅显式覆盖 `androidx.compose.material3:material3:1.5.0` 而保持 `compose-bom:2026.02.01`，因其传递依赖 Compose `1.13` 核心模块大概率仍触发 `compileSdk 37.1` 约束，建议直接整体升级至 `compose-bom = "2026.12.00"` 并在 Gradle Sync 时实测验证。

---

## 2. 主题、排版与动效 API

所有核心主题、排版、动效与色彩 API 均位于包 **`androidx.compose.material3`**（参考 [androidx.compose.material3 Package Summary](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary) 与 [Material 3 in Compose Guide](https://developer.android.com/develop/ui/compose/designsystems/material3)）。

### 2.1 `MaterialExpressiveTheme`

用于替代或增强标准 `MaterialTheme`，为整个界面树注入 Expressive 默认主题配置：

```kotlin
@Composable
fun MaterialExpressiveTheme(
    colorScheme: ColorScheme? = null,
    motionScheme: MotionScheme? = null,
    shapes: Shapes? = null,
    typography: Typography? = null,
    content: @Composable () -> Unit
)
```

- **行为**：任一参数为 `null` 时，继承外层主题或回退到 Expressive 默认值（默认动效方案为 `MotionScheme.expressive()`，默认浅色方案采用 `expressiveLightColorScheme()`）。
- **标注说明**：是否仍需 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)` 视 `1.5.0` 正式包签名而定（见 1.3 节，**待实测确认**）。

### 2.2 `MotionScheme` 与物理弹簧规范（Spatial / Effects）

根据 [Material Design 3 Motion Overview](https://m3.material.io/styles/motion/overview) 与 [MotionScheme API Reference](https://developer.android.com/reference/kotlin/androidx/compose/material3/MotionScheme)，M3 Expressive 以**物理弹簧（Spring Physics）**取代传统固定时长与贝塞尔缓动曲线，并拆分为两类 × 三档速度，共 6 个 `FiniteAnimationSpec<T>` 槽位：

- **Spatial Specs（空间动效）**：用于位置、尺寸、形状、旋转等几何变换，允许适度过冲（overshoot/回弹），体现弹性与可中断性：
  - `fastSpatialSpec<T>()`（开关、按钮形变、小组件）
  - `defaultSpatialSpec<T>()`（抽屉、菜单、标签页、局部展开）
  - `slowSpatialSpec<T>()`（全屏转场、大幅 Hero 过渡）
- **Effects Specs（视觉效果动效）**：用于颜色、透明度（alpha）、阴影等非几何属性变化，**严格临界阻尼（`dampingRatio = 1.0`），绝不过冲**：
  - `fastEffectsSpec<T>()`
  - `defaultEffectsSpec<T>()`
  - `slowEffectsSpec<T>()`

通过 `MaterialTheme.motionScheme` 在自定义动效中读取，支持两套官方预设：`MotionScheme.expressive()` 与 `MotionScheme.standard()`：

| 动效槽位 | `MotionScheme.expressive()`（阻尼比 ζ / 刚度 k） | `MotionScheme.standard()`（阻尼比 ζ / 刚度 k） | 适用场景 |
| :--- | :--- | :--- | :--- |
| **Fast Spatial** | `0.6` / `800` | 高阻尼（约 `0.9`），刚度数值**待查源码确认** | 按钮按压形变、Switch、小型微交互 |
| **Default Spatial** | `0.8` / `380` | 高阻尼（约 `0.9`），刚度数值**待查源码确认** | BottomSheet、菜单展开、局部布局切换 |
| **Slow Spatial** | `0.8` / `200` | 高阻尼（约 `0.9`），刚度数值**待查源码确认** | 全屏页面切换、大尺寸容器过渡 |
| **Fast Effects** | `1.0` / `3800` | `1.0` / `3800`（同为临界阻尼，精确值待查源码确认） | 快速颜色/透明度切换 |
| **Default Effects** | `1.0` / `1600` | `1.0` / `1600`（同上） | 常规淡入淡出、选中态变色 |
| **Slow Effects** | `1.0` / `800` | `1.0` / `800`（同上） | 大面积背景色/遮罩过渡 |

> **核实说明**：Expressive 方案的 6 组精确弹簧参数来自 [M3 Motion Overview](https://m3.material.io/styles/motion/overview)；Standard 方案的 Spatial 刚度在公开二手摘要中存在 `1400/700/300` 与 `1200/600/300` 两种记录，故标记为「待升级后直接查看 AndroidX `MotionScheme.standard()` 源码确认」。

### 2.3 Expressive 排版（Emphasized Tokens 与 Variable Fonts）

根据 [Material Design 3 Typography Type Scale Tokens](https://m3.material.io/styles/typography/type-scale-tokens)、[Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3) 与 [Compose Fonts Guide](https://developer.android.com/develop/ui/compose/text/fonts)：

1. **15 个 Emphasized 排版 Token**：`androidx.compose.material3.Typography` 在原有 15 个基线样式（`display*` / `headline*` / `title*` / `body*` / `label*` × `Large/Medium/Small`）基础上，新增一一对应的 15 个强调样式：
   - `displayLargeEmphasized`、`displayMediumEmphasized`、`displaySmallEmphasized`
   - `headlineLargeEmphasized`、`headlineMediumEmphasized`、`headlineSmallEmphasized`
   - `titleLargeEmphasized`、`titleMediumEmphasized`、`titleSmallEmphasized`
   - `bodyLargeEmphasized`、`bodyMediumEmphasized`、`bodySmallEmphasized`
   - `labelLargeEmphasized`、`labelMediumEmphasized`、`labelSmallEmphasized`
2. **全局字体设置（`1.5.0` 新增）**：官方 Release Notes 确认，Material 3 为 `Typography` 新增了接受 **`defaultFontFamily`** 参数的构造重载，自动将品牌字体传播至所有未显式覆盖的字阶样式（不再需要逐一 `.copy(fontFamily = ...)`）。
3. **`1.6.0-alpha03` 演进提醒**：若未来升至 `1.6.x`，仅向 `Typography(...)` 传入基线样式时，`*Emphasized` 将默认使用 Material 强调字阶而非复制对应基线样式；如需统一定制需显式传参或通过 `defaultFontFamily` 配置。
4. **可变字体（Variable Fonts）**：在 `androidx.compose.ui.text.font` 中通过 `Font(resId = ..., variationSettings = FontVariation.Settings(FontVariation.weight(...), FontVariation.width(...), FontVariation.slant(...)))` 支持可变字体轴配置，配合 Emphasized 字阶可实现更鲜明的阅读层级（**仅限 API 26+，详见第 4 节**）。

### 2.4 新增与更新的 `ColorScheme` 角色

根据 [Material Design 3 Color Roles](https://m3.material.io/styles/color/the-color-system/color-roles) 与 [Material 3 in Compose Guide](https://developer.android.com/develop/ui/compose/designsystems/material3)：

- **分级 Surface Container 角色（替代旧版基于 alpha 的 tonal elevation 叠加）**：
  - `surfaceDim`、`surface`、`surfaceBright`
  - `surfaceContainerLowest`、`surfaceContainerLow`、`surfaceContainer`、`surfaceContainerHigh`、`surfaceContainerHighest`
- **Fixed 固定色角色（浅色/深色模式下保持同一色调，适用于强调徽章、固定对比卡片等）**：
  - `primaryFixed`、`primaryFixedDim`、`onPrimaryFixed`、`onPrimaryFixedVariant`
  - `secondaryFixed`、`secondaryFixedDim`、`onSecondaryFixed`、`onSecondaryFixedVariant`
  - `tertiaryFixed`、`tertiaryFixedDim`、`onTertiaryFixed`、`onTertiaryFixedVariant`
- **Expressive 预设工厂函数**：
  - `expressiveLightColorScheme(...)`（位于 `androidx.compose.material3`）：提供 Expressive 风格默认浅色调色板。
  - **注意**：`expressiveDarkColorScheme()` **未在公开一手文档确认存在**；深色模式应使用 `darkColorScheme(...)`、自定义深色 `ColorScheme` 或 Android 12+ 的 `dynamicDarkColorScheme(context)`。

---

## 3. Expressive 形态与核心组件清单

以下组件与形状 API 如无特别注明，均位于包 **`androidx.compose.material3`**（参考 [androidx.compose.material3 Package Summary](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary)、[Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)、[Material Design 3 Shape Principles](https://m3.material.io/styles/shape/overview-principles) 与 [Graphics Shapes Guide](https://developer.android.com/develop/ui/compose/graphics/shapes)）。

### 3.1 形状系统：`Shapes` 扩展、`MaterialShapes` 与 Shape Morphing

| API / 所属包 | 说明与关键成员 | 稳定度备注 |
| :--- | :--- | :--- |
| `Shapes` / `ShapeDefaults` (`androidx.compose.material3`) | 在原有 `extraSmall`～`extraLarge` 基础上新增三档大圆角：`largeIncreased`（`ShapeDefaults.LargeIncreased`，标准 token 约 `20.dp`）、`extraLargeIncreased`（`ShapeDefaults.ExtraLargeIncreased`，约 `32.dp`）、`extraExtraLarge`（`ShapeDefaults.ExtraExtraLarge`，约 `48.dp`） | 随 `1.5.0` 形状体系提供（精确 dp 与 opt-in 标注升级后实测核对） |
| `MaterialShapes` (`androidx.compose.material3`) | 密封类/预置集合，内置 35+ 种标准化 Expressive 几何与有机多边形（如 `Circle`、`Oval`、`Pill`、`Pentagon`、`Sunny`、`SoftBurst`、`Cookie4Sided`、`Cookie9Sided` 等），底层类型为 `androidx.graphics.shapes.RoundedPolygon` | 部分/整体可能仍带 `@ExperimentalMaterial3ExpressiveApi`（**待升级后编译实测确认**） |
| `RoundedPolygon.toShape()` (`androidx.compose.material3`) | 扩展函数，将 `MaterialShapes.*` 或自定义 `RoundedPolygon` 转换为 Compose `androidx.compose.ui.graphics.Shape`，直接用于 `Modifier.clip(...)` 与容器形状 | 同 `MaterialShapes` |
| `RoundedPolygon` / `Morph` (`androidx.graphics.shapes`) | 来自 `androidx.graphics:graphics-shapes`，支持通过 `Morph(startPolygon, endPolygon)` 结合进度值 `progress`（`0f..1f`）生成平滑形变路径（`morph.toPath(progress).asComposePath()`），驱动按钮/指示器/卡片形变 | `androidx.graphics:graphics-shapes:1.1.0` 已稳定（[Graphics Release Notes](https://developer.android.com/jetpack/androidx/releases/graphics)） |

### 3.2 Expressive 核心组件矩阵

| 组件类别 | 精确 API 名称（`androidx.compose.material3`） | 关键特性 / 配套 Defaults 与 State | `1.5.0` 稳定度说明 |
| :--- | :--- | :--- | :--- |
| **Floating Toolbar（浮动工具栏）** | `HorizontalFloatingToolbar`、`VerticalFloatingToolbar`、`FloatingToolbarDefaults` | 支持 `expanded` 展开/收起、滚动折叠行为、内嵌伴生 FAB 槽位（`FloatingToolbarDefaults.StandardFloatingActionButton` / `VibrantFloatingActionButton`）、双色系（`standardFloatingToolbarColors()` / `vibrantFloatingToolbarColors()`）、`ScreenOffset`；开启 TalkBack 触摸浏览时自动保持展开以确保可发现性 | 官方 1.5.0 发布说明列为晋升稳定范畴；具体重载是否保留 opt-in **待编译实测确认** |
| **Button Group / Connected Button Group（按钮组）** | `ButtonGroup`、`ButtonGroupScope`、`ButtonGroupDefaults` | 标准 `ButtonGroup` 在按压时动态扩张当前按钮并压缩相邻按钮，内置溢出菜单，作用域提供 `clickableItem` / `toggleableItem` / `customItem`。<br>**重要核实**：一手文档中**无独立名为 `ConnectedButtonGroup` 的 Composable**；Connected Button Group（替代旧版 SegmentedButton）使用 `Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween))` 搭配 `ToggleButton` 与 `ButtonGroupDefaults.connectedLeadingButtonShapes()` / `connectedMiddleButtonShapes()` / `connectedTrailingButtonShapes()` 组合实现 | 同上 |
| **Split Button（拆分按钮）** | `SplitButtonLayout`、`SplitButtonDefaults`（`LeadingButton`、`TrailingButton`） | 由触发主操作的 `leadingButton` 与展开二级选项/菜单的 `trailingButton` 组成（含 `LeadingIconSize`、`TrailingIconSize` 等默认参数；Tonal/Outlined/Elevated 变体具体函数名**待升级后查 IDE 签名确认**） | 官方 1.5.0 发布说明列为晋升稳定范畴（具体 opt-in 待编译实测确认） |
| **Loading Indicator（形变加载指示器）** | `LoadingIndicator`、`ContainedLoadingIndicator`、`LoadingIndicatorDefaults` | 面向短时等待（< 5 秒）与下拉刷新，在 `RoundedPolygon` 序列间连续形变。内置 `IndeterminateIndicatorPolygons`（7 种：`SoftBurst`、`Cookie9Sided`、`Pentagon`、`Pill`、`Sunny`、`Cookie4Sided`、`Oval`）与 `DeterminateIndicatorPolygons`（旋转 `Circle` → `SoftBurst`），支持确定/不确定两种模式 | 仍可能保留 `@ExperimentalMaterial3ExpressiveApi`（**待升级后编译实测确认**） |
| **Flexible Bottom App Bar（弹性底部应用栏）** | `FlexibleBottomAppBar`、`BottomAppBarDefaults`、`AppBarRow` | 相比传统 `BottomAppBar` 高度更紧凑（`BottomAppBarDefaults.FlexibleBottomAppBarHeight`），支持 `FlexibleFixedHorizontalArrangement`、`exitAlwaysScrollBehavior()`，可搭配 `AppBarRow` 自动收起溢出项至菜单 | 官方 Release Notes 明确确认已在 `1.5.0` **晋升稳定**（移除实验标注） |
| **Short Navigation Bar（短导航栏）** | `ShortNavigationBar`、`ShortNavigationBarItem`、`ShortNavigationBarDefaults`、`ShortNavigationBarItemDefaults`、`ShortNavigationBarArrangement`、`NavigationItemIconPosition` | 面向紧凑/中等屏幕的现代底部导航栏；通过 `ShortNavigationBarArrangement.EqualWeight`（紧凑屏等宽）与 `.Centered`（中屏居中聚拢）及 `NavigationItemIconPosition.Top`（竖屏图标在上）与 `.Start`（横屏/中屏图标在左）灵活适配 | `1.5.0` 可用；具体是否已完全移除 `@ExperimentalMaterial3ExpressiveApi` **待编译实测确认** |
| **Wide Navigation Rail（可展开宽侧栏）** | `WideNavigationRail`、`ModalWideNavigationRail`、`WideNavigationRailItem`、`WideNavigationRailState`、`rememberWideNavigationRailState()`、`WideNavigationRailValue`（`Collapsed` / `Expanded`） | 面向平板/折叠屏/大屏；支持持久化与模态遮罩（Modal）两种形态，在折叠（Top 图标）与展开（Start 图标 + 标签）间平滑切换；可与 `androidx.compose.material3:material3-adaptive-navigation-suite` 的 `NavigationSuiteScaffold` 协同 | 同上 |
| **Toggle Button（形变切换按钮）** | `ToggleButton`、`TonalToggleButton`、`ElevatedToggleButton`、`OutlinedToggleButton`、`ToggleButtonShapes`、`ToggleButtonDefaults`（及各变体 `*Defaults`） | 通过 `ToggleButtonShapes(shape, pressedShape, checkedShape)` 在未选中/按压/选中态之间自动执行圆角形变，覆盖四档视觉强调层级 | 官方 1.5.0 发布说明列为晋升稳定范畴（具体 opt-in 待编译实测确认） |
| **FAB Menu（浮动操作按钮菜单）** | `FloatingActionButtonMenu`、`FloatingActionButtonMenuItem`、`ToggleFloatingActionButton`、`MediumFloatingActionButton`、`Modifier.animateFloatingActionButton(...)` | 用于将 2～6 个关联操作收纳于可展开的 FAB 菜单中，内置交错展开动效与显隐修饰符 | 官方 1.5.0 发布说明列为晋升稳定范畴（具体 opt-in 待编译实测确认） |
| **其他值得关注的 `1.5.0` Expressive 组件** | `LinearWavyProgressIndicator`、`CircularWavyProgressIndicator`、`WavyProgressIndicatorDefaults`；`MediumFlexibleTopAppBar`、`LargeFlexibleTopAppBar`、`TwoRowsTopAppBar`；`SegmentedListItem`（`ListItemDefaults.SegmentedGap` / `segmentedShapes(index, count)`）；`VerticalDragHandle` | 波浪形进度条、带副标题与折叠滚动的弹性顶栏、分组圆角列表项（非常契合 RSS 订阅设置与信息流分组） | `MediumFlexibleTopAppBar` / `LargeFlexibleTopAppBar` / `TwoRowsTopAppBar` / Expressive ListItem 已在官方 Release Notes 明确确认 `1.5.0` **晋升稳定** |

---

## 4. 兼容性与工程约束（`minSdk = 24` / `compileSdk = 37` / Kotlin `2.2.10`）

### 4.1 Dynamic Color 在 Android 12 以下的回退

- **API 约束**：`dynamicLightColorScheme(context)` 与 `dynamicDarkColorScheme(context)` 底层依赖 Android 12（**API 31，`Build.VERSION_CODES.S`**）系统调色板接口（[Material 3 in Compose Guide](https://developer.android.com/develop/ui/compose/designsystems/material3)）。
- **降级策略（API 24–30）**：必须使用 `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` 保护，低版本回退至静态品牌 `ColorScheme`（或 `expressiveLightColorScheme()` / `darkColorScheme()`）。
- **Android 14+（API 34）对比度增强**：若需响应系统「颜色对比度」偏好，可在 `Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` 时通过 `UiModeManager.contrast` 切换标准/中对比度/高对比度配色方案（在 `@Preview` 中需检查 `LocalInspectionMode.current` 避免预览崩溃）。

### 4.2 Variable Fonts 在 API 24–25 的行为

- **平台限制**：根据 Android Developers 官方 [Fonts in Compose](https://developer.android.com/develop/ui/compose/text/fonts)，可变字体与 `FontVariation.Settings`（`variationSettings` 参数）**仅在 Android 8.0（API 26，`Build.VERSION_CODES.O`）及以上生效**。
- **API 24–25 实际行为**：在 API 24–25 设备上，Compose **不会崩溃**，会安全加载基础字体文件，但会**忽略 `variationSettings` 中的所有轴参数**（`wght`、`wdth`、`slnt` 等），导致字体以默认实例渲染。
- **工程建议**：Loomfeed 的 `minSdk = 24`，若采用可变字体构建 Expressive Emphasized 排版，建议按 `Build.VERSION.SDK_INT >= Build.VERSION_CODES.O` 分支：API 26+ 加载可变字体与 `FontVariation.Settings`，API 24–25 回退至对应字重的静态字体资源（如 Regular / Medium / SemiBold / Bold），或在 API 24 模拟器上实测默认轴渲染效果是否满足可读性要求。

### 4.3 系统「减弱/移除动效」适配

- **底层机制**：根据 [MotionDurationScale API Reference](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale)，Jetpack Compose 在 Android 上自动监听系统无障碍/开发者选项中的 `Settings.Global.ANIMATOR_DURATION_SCALE`，并将其以 **`androidx.compose.ui.MotionDurationScale`**（`CoroutineContext.Element`）注入组合的协程上下文中。
- **Compose 弹簧动效与 `MotionScheme` 行为**：标准 Compose 动画 API（`animate*AsState`、`Animatable`、`Transition`）及基于 `MotionScheme` 的 `spring()` 规范会自动读取 `MotionDurationScale.scaleFactor`。当用户开启系统「移除动画」（`scaleFactor == 0f`）时，有限动画会自动立即收敛至目标状态，防止状态卡死或出现多余回弹。
- **实测关注点**：`LoadingIndicator`、`WavyProgressIndicator` 等持续/无限循环动效在 `ANIMATOR_DURATION_SCALE = 0` 下的具体视觉表现（是否静止或降级为静态/简化动效）**未在公开一手文档逐项说明，建议在接入后于真机/模拟器开启「移除动画」实测确认**。

### 4.4 `compileSdk = 37` 与 Kotlin `2.2.10` 约束

| 项目当前配置 | 升级至 BOM `2026.12.00` (`material3:1.5.0`) 要求 | 是否需要变更 |
| :--- | :--- | :--- |
| `kotlin = "2.2.10"`（`org.jetbrains.kotlin.plugin.compose`） | Kotlin `2.2+`（[Compose UI Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-ui)） | **无需变更**（已满足） |
| `agp = "9.5.3"` | AGP 9.x（支持 `compileSdk { version = release(37) { minorApiLevel = 1 } }`，[AGP 9.0 Release Notes](https://developer.android.com/build/releases/agp-9-0-0-release-notes)） | **无需变更** |
| `compileSdk { version = release(37) }` | **`compileSdk 37.1`**（需增加 `minorApiLevel = 1` 并安装 `platforms;android-37.1`） | **需要变更** |
| `minSdk = 24` | Compose Material 3 支持 API 21+（`minSdk = 24` 完全兼容） | **无需变更**（按 4.1/4.2 节做好运行期降级） |

### 4.5 额外依赖需求评估

1. **`androidx.graphics:graphics-shapes`**：
   - `androidx.compose.material3:material3:1.5.0` 已传递依赖 `androidx.graphics:graphics-shapes`（`1.1.0+`）（[Graphics Release Notes](https://developer.android.com/jetpack/androidx/releases/graphics)、[Graphics Shapes Guide](https://developer.android.com/develop/ui/compose/graphics/shapes)）。
   - 若仅使用内建组件默认形状，无需额外引入；若业务代码直接 `import androidx.graphics.shapes.RoundedPolygon` 或 `Morph` 自定义形变，最佳实践是在 `gradle/libs.versions.toml` 中显式声明 `androidx.graphics:graphics-shapes:1.1.0`（并在升级后核实 `material3` POM 中是 `api` 还是 `implementation` 暴露）。
2. **图标方案：`material-icons-*` vs Material Symbols 矢量资源**：
   - **重要变化**：自 `compose-material3:1.4.0` 起，`material3` **不再自动传递依赖 `androidx.compose.material:material-icons-core`**（[Compose Material 3 Release Notes](https://developer.android.com/jetpack/androidx/releases/compose-material3)）。
   - **官方建议**：根据 [Icons in Compose](https://developer.android.com/develop/ui/compose/graphics/images/icons)，Google 已停止更新旧版 `material-icons-core` / `material-icons-extended`，且明确不推荐引入 `material-icons-extended`（不仅视觉停留在旧版 Material Icons，还会显著拖慢编译时间与增大包体）。
   - **Loomfeed 推荐方案**：从 [Google Fonts Icons](https://fonts.google.com/icons) 的 Android 选项卡按需下载 **Material Symbols**（如 Rounded 或 Outlined 统一风格）Vector Drawable XML 资源，放入 `res/drawable/` 并通过 `painterResource` / `ImageVector.vectorResource` 加载，零多余依赖且与 M3 Expressive 视觉体系完全一致。
3. **自适应导航套件（可选）**：
   - 若 Loomfeed 需要同一套代码在手机（`ShortNavigationBar`）与平板/折叠屏（`WideNavigationRail`）自动切换导航布局，可按需添加 `androidx.compose.material3:material3-adaptive-navigation-suite`（及 `androidx.compose.material3.adaptive:adaptive*`，均由 Compose BOM 统一管理版本）。
4. **独立 Ripple 制品（可选）**：
   - `1.5.0` 新增 `androidx.compose.material3:material3-ripple`（支持 Inset Focus Rings），按需在需要显式定制涟漪/焦点环时引入。

---

## 5. 给 Loomfeed 的落地行动建议

1. **升级 BOM 与 SDK 配置**：将 `gradle/libs.versions.toml` 中的 `composeBom` 从 `2026.02.01` 升级至 **`2026.12.00`**（对应 `material3:1.5.0`），同步将 `app/build.gradle.kts` 改为 `compileSdk { version = release(37) { minorApiLevel = 1 } }`，并验证本地与 CI 环境具备 `platforms;android-37.1`。
2. **编译期逐项核实 Opt-In 与源码细节**：升级同步完成后，通过编译检查一次性确认项目中拟选用的具体 API（如 `MaterialExpressiveTheme`、`LoadingIndicator`、`MaterialShapes`、`HorizontalFloatingToolbar` 等）在 `1.5.0` 正式包中是否仍需 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`，并直接跳转查看 `MotionScheme.standard()` 的确切弹簧常数。
3. **确立图标与字体基线**：从一开始即采用 **Material Symbols XML 矢量资源**而非 `material-icons-extended`；若引入可变字体强化阅读与 Emphasized 字阶，补齐 API 24–25 的静态字重回退并在 API 24 模拟器上做基线渲染验证。

---

## 6. 参考一手来源清单

1. Android Developers — BOM to library version mapping: https://developer.android.com/develop/ui/compose/bom/bom-mapping
2. Android Developers — Jetpack Compose Material 3 Release Notes: https://developer.android.com/jetpack/androidx/releases/compose-material3
3. Android Developers — Jetpack Compose UI Release Notes: https://developer.android.com/jetpack/androidx/releases/compose-ui
4. Android Developers — Jetpack Graphics (`graphics-shapes`) Release Notes: https://developer.android.com/jetpack/androidx/releases/graphics
5. Android Developers — Material Design 3 in Compose: https://developer.android.com/develop/ui/compose/designsystems/material3
6. Android Developers — `androidx.compose.material3` API Reference: https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary
7. Android Developers — `MotionScheme` API Reference: https://developer.android.com/reference/kotlin/androidx/compose/material3/MotionScheme
8. Android Developers — `MaterialShapes` API Reference: https://developer.android.com/reference/kotlin/androidx/compose/material3/MaterialShapes
9. Android Developers — `MotionDurationScale` API Reference: https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale
10. Android Developers — Fonts in Compose (Variable Fonts & API 26): https://developer.android.com/develop/ui/compose/text/fonts
11. Android Developers — Shapes in Compose (`graphics-shapes`): https://developer.android.com/develop/ui/compose/graphics/shapes
12. Android Developers — Icons in Compose (Material Symbols): https://developer.android.com/develop/ui/compose/graphics/images/icons
13. Android Developers — Android Gradle Plugin 9.0 Release Notes (`compileSdk` / `minorApiLevel`): https://developer.android.com/build/releases/agp-9-0-0-release-notes
14. Material Design 3 — Building with M3 Expressive: https://m3.material.io/building-with-m3-expressive
15. Material Design 3 — Blog: https://m3.material.io/blog
16. Material Design 3 — Motion Overview & Physics Specs: https://m3.material.io/styles/motion/overview
17. Material Design 3 — Shape Overview & Principles: https://m3.material.io/styles/shape/overview-principles
18. Material Design 3 — Typography Type Scale Tokens: https://m3.material.io/styles/typography/type-scale-tokens
19. Material Design 3 — Color Roles: https://m3.material.io/styles/color/the-color-system/color-roles
20. Google Fonts — Material Symbols Icons: https://fonts.google.com/icons
