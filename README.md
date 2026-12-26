# 负一屏增强（ShelfEnhance）

> Unlock native Android `AppWidget` support in OPPO / OnePlus / Realme ColorOS & OxygenOS minus-one screen (速览 / 负一屏 / Shelf) using modern **libxposed API 102** with cross-version symbol resolution.

通过现代 **libxposed API 102**，为 OPPO / OnePlus / Realme（ColorOS / OxygenOS）桌面负一屏（速览 / Shelf）解锁原生安卓小部件（`AppWidget`）支持。

- **包名**：`com.shelfenhance.coloros`
- **当前版本**：`v1.1.0`（`versionCode 101`）
- **界面语言**：简体中文 / English（`values-en`）
- **包体优化**：Release 构建启用 R8 代码优化/混淆 + 资源裁剪 + `arm64-v8a` 单架构 + DEFLATE `.dex` 压缩（包含按需懒加载的 DexKit 2.3.1 跨版本回退引擎）

## 效果预览 / Screenshots

> 待补传实机截图。将对应图片放入 [`docs/screenshots/`](docs/screenshots/README.md) 后即可自动展示：

| 负一屏原生小部件 | 卡片商店预览与图标修复 | M3E 设置主页 | 应用过滤页 |
| :---: | :---: | :---: | :---: |
| ![负一屏原生小部件](docs/screenshots/shelf-widgets.png) | ![卡片商店预览](docs/screenshots/card-store-preview.png) | ![M3E 设置主页](docs/screenshots/settings-m3e.png) | ![应用过滤页](docs/screenshots/app-filter.png) |

## 适用环境

- **系统**：OPPO / OnePlus / Realme ColorOS 17（已在 OnePlus 13 / Android 17 / API 37.0、`com.coloros.assistantscreen` v17.16.40、`com.oplus.pantanal.ums` v17.30.5 上逆向适配；通过三级符号解析层与 DexKit 2.3.1 懒加载兜底为后续 ColorOS OTA / OxygenOS 提供跨版本兼容基础；Android 12+ / API 31+ 可安装）
- **框架**：LSPosed 2.x 等支持现代 **libxposed API 101–102** 的框架（兼容 **Xposed API 调用保护**，不依赖旧版 `de.robv.android.xposed` API）
- **作用域**：
  - `com.oplus.pantanal.ums`（智能服务框架）
  - `com.coloros.assistantscreen`（速览 / 负一屏）

## 主要特性

### 原生小部件解锁与增强
- **复用系统原生小部件宿主引擎**：ColorOS 内置 `OperationWidget`（`category = 5`）原生小部件渲染引擎，本模块仅在内存中补充配置，不修改云端原始白名单列表。
- **跨版本符号解析与缓存**：按目标 APK 大小/时间戳/schema 缓存解析结果至 `no_backup/`；当前版本直接命中结构化快速路径（零 DexKit `.so` 加载），混淆名变更时懒加载 DexKit 2.3.1 自动定位；Kotlin `internal` 方法按前缀与返回类型动态匹配，不再硬编码 `domesticRelease` 后缀。
- **多尺寸变体支持**：为可缩放小部件自动映射并生成 `2×2`、`4×2`、`4×4` 三种固定网格尺寸变体（避开平台 `N_PLUS_FOUR` 高度异常尺寸码）。
- **卡片中心应用图标修复**：Hook `com.bumptech.glide.RequestManager.load(String)`，解决 `android.resource://` 路径下 `<adaptive-icon>` XML 图标无法被 Glide 字符串加载器解码而显示灰色占位图的问题；优先复用 ColorOS 原生 UX 图标引擎，并配备 `LruCache(512)` 缓存与多级回退策略。
- **卡片商店预览增强**：优先渲染 `previewLayout`（非交互覆盖层），其次居中展示 `previewImage`，无预览图时渲染深浅色适配的兜底卡片（图标 + 名称 + 尺寸徽章）。
- **长按菜单增强（中英双语自适应）**：
  - **调整高度**：支持 80–640 dp 滑块（步进 10 dp）、常用预设（120 / 180 / 260 / 360 / 460 dp）与「恢复默认」，按 `appWidgetId` 持久化并在删卡时自动清理；
  - **重新配置**：对于声明了 `configure` Activity 的小部件可直接重新配置，并拦截取消重配时的原厂删卡回滚逻辑。

### 配套设置应用（Material 3 Expressive / Jetpack Compose）
- **M3E 视觉语言**：基于 `androidx.compose` + `material3`（`compose-bom:2025.09.01`），采用无描边 Surface Container 色阶、分段式圆角卡片组、弹簧动效与完整 Edge-to-Edge 适配（深浅色主题自动切换）。
- **Hero 状态看板与 Bento 双数据卡**：展示 LSPosed 激活状态、API 版本与缺少的作用域，支持 **一键申请缺少的作用域**；等宽数字与过滤页、UMS 实际注入逻辑共用 `WidgetFilterPolicy` 保证统计口径完全一致。
- **Material You 动态取色**：支持 Android 12+ 跟随系统壁纸自动取色及关闭时的默认主题色板回退，并提供实时色板预览。
- **独立「应用过滤」管理页**：支持按应用名/包名搜索、全部 / 用户应用 / 系统应用 / 已屏蔽分类筛选及批量全部开启/关闭。
- **完整中英文国际化**：App 全量文案抽离至 `values/strings.xml` 与 `values-en/strings.xml`，版本号通过 `PackageManager` 动态读取。
- **实时配置同步**：基于 `RemotePreferences` 与防抖合并器（`ResyncCoalescer`，350ms）避免连续切换开关触发重复全量重同步。

## 安装与使用

1. 前往 [GitHub Releases](../../releases) 下载最新 APK 并安装（如从旧包名或不同签名迁移，请先卸载旧版并在 LSPosed 重新勾选模块）。
2. 在 **LSPosed** 中启用模块「**负一屏增强 / ShelfEnhance**」，确认已勾选作用域：
   - `com.oplus.pantanal.ums`
   - `com.coloros.assistantscreen`
   （也可直接打开配套 App，在顶部状态卡点击「一键申请缺少的作用域」。）
3. 强制停止上述两个应用，或直接重启手机。
4. 打开负一屏 → 右上角「**+**」→「**全部卡片**」，即可按应用分组查看并添加原生安卓小部件。
5. 修改设置或应用过滤后，模块会通过 `RemotePreferences` 自动防抖通知 UMS 重新同步；若未即时生效，可点击 App 内的「**立即刷新负一屏小部件列表**」按钮并重新打开卡片商店。

## 架构概览

- **`HookEntry`**（`META-INF/xposed/java_init.list`）：继承 `XposedModule`，在 `onPackageReady` 将 `ClassLoader` 与 `ApplicationInfo` 路由至目标 Hook，在非目标进程主动 `detach()`。
- **纯 Kotlin 核心层（`core/`，附带 JUnit 单测）**：
  - `WidgetSpecMapper`：合成 `type` / `groupId` 哈希映射、网格尺寸计算、指纹序列化与 `android.resource://` 解析；
  - `WidgetFilterPolicy`：UMS 注入、主页统计与过滤页共用的统一过滤策略；
  - `ResyncCoalescer`：350ms trailing-edge 防抖合并器；
  - `WidgetHeightMath`：高度裁剪与动态 DPI 换算；
  - `SymbolCacheCodec`：按目标 APK 指纹绑定的符号缓存编解码器。
- **跨版本符号解析层（`xposed/symbols/`）**：
  - `TargetSymbolCache`：`no_backup/` 原子读写与 APK 指纹自动失效；
  - `DexKitHelper`：按需懒加载 `org.luckypray:dexkit:2.3.1`；
  - `UmsSymbolResolver` / `AssistantSymbolResolver`：三级符号解析（缓存 → 结构化快速路径 → DexKit 回退）。
- **UMS 侧（`UmsOperationWidgetHook`）**：保留官方列表并在内存中合成 `OperationWidgetConfigPO`（`category = 5`、`displayArea = 1`）。
- **负一屏侧（`AssistantScreenHook` 编排 `xposed/assistant/` 子包）**：
  - `ReflectionCache`：共享反射句柄缓存、动态前缀查找与语言/主题工具；
  - `WidgetHeightHook`：自定义高度持久化、测量覆盖、删卡清理与调整弹窗；
  - `CardStorePreviewHook`：卡片商店三级预览渲染；
  - `LongPressMenuHook`：长按菜单注入与重配取消防回滚；
  - `GlideIconHook`：`android.resource://` 自适应图标加载修复。

## 本地构建与自动发版

环境要求：JDK 17、Android SDK `platforms;android-37.0` 与 `build-tools;37.0.0`。

```bash
# 运行单元测试并构建 Debug APK
./gradlew testDebugUnitTest assembleDebug

# 构建 Release APK（已启用 R8 与资源瘦身）
./gradlew assembleRelease
```

如需签名 Release APK，可在根目录创建 `keystore.properties`（已在 `.gitignore` 中忽略）或在仓库 **Settings → Secrets and variables → Actions** 配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。

推送 `v*` 标签（如 `git tag v1.2.0 && git push --tags`）后，GitHub Actions 会自动运行单测、构建 Debug/Release APK，并创建/更新对应 **GitHub Release**。

## 作者

- **酷安@茶凉酒寒cc**
- **Antigravity**（AI 协作开发）

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。

## 免责声明

- 本项目与 OPPO、OnePlus、Realme 或 ColorOS / OxygenOS 无任何隶属关系，仅用于学习与个人研究交流。
- 模块虽已内置 DexKit 懒加载回退与结构化符号解析，但系统大版本重大重构后仍可能需要适配。
