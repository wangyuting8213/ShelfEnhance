# 负一屏增强（ShelfEnhance）

> Unlock native Android `AppWidget` support in OPPO / OnePlus / Realme ColorOS minus-one screen (速览 / 负一屏) using the modern **libxposed API 102**.

通过现代 **libxposed API 102**，为 OPPO / OnePlus / Realme（ColorOS）桌面负一屏（速览）解锁原生安卓小部件（`AppWidget`）支持。

- **包名**：`com.shelfenhance.coloros`
- **当前版本**：`v1.1.0`（`versionCode 101`）
- **发布包体积**：约 **1.08 MiB**（R8 混淆裁剪 + 资源瘦身 + `arm64-v8a` 单架构 + DEFLATE `.dex` 压缩）

## 适用环境

- **系统**：OPPO / OnePlus / Realme ColorOS 17（已在 OnePlus 13 / Android 17 / API 37.0、`com.coloros.assistantscreen` v17.16.40、`com.oplus.pantanal.ums` v17.30.5 上逆向适配；Android 12+ / API 31+ 可安装）
- **框架**：LSPosed 2.x 等支持现代 **libxposed API 101–102** 的框架（兼容 **Xposed API 调用保护**，不依赖旧版 `de.robv.android.xposed` API）
- **作用域**：
  - `com.oplus.pantanal.ums`（智能服务框架）
  - `com.coloros.assistantscreen`（速览 / 负一屏）

## 主要特性

### 原生小部件解锁与增强
- **复用系统原生小部件宿主引擎**：ColorOS 内置 `OperationWidget`（`category = 5`）原生小部件渲染引擎，本模块仅在内存中补充配置，不修改云端原始白名单列表。
- **多尺寸变体支持**：为可缩放小部件自动映射并生成 `2×2`、`4×2`、`4×4` 三种固定网格尺寸变体（避开平台 `N_PLUS_FOUR` 高度异常尺寸码）。
- **卡片中心应用图标修复**：Hook `com.bumptech.glide.RequestManager.load(String)`，解决 `android.resource://` 路径下 `<adaptive-icon>` XML 图标无法被 Glide 字符串加载器解码而显示灰色占位图的问题；优先复用 ColorOS 原生 UX 图标引擎（`ra.d` / `com.coloros.common.utils.h4`），并配备 `LruCache(512)` 缓存与多级回退策略。
- **卡片商店预览增强**：
  - 优先渲染 `previewLayout`（非交互覆盖层，不影响点击与长按添加）；
  - 其次居中展示 `previewImage`；
  - 无预览图时渲染深浅色适配的兜底卡片（图标 + 名称 + 尺寸徽章）。
- **长按菜单增强**：
  - **调整高度**：支持 80–640 dp 滑块（步进 10 dp）、常用预设（120 / 180 / 260 / 360 / 460 dp）与「恢复默认」，按 `appWidgetId` 持久化并在删卡时自动清理；
  - **重新配置**：对于声明了 `configure` Activity 的小部件可直接重新配置，并拦截取消重配时的原厂删卡回滚逻辑。

### 配套设置应用（Material 3 Expressive / Jetpack Compose）
- **M3E 视觉语言**：基于 `androidx.compose` + `material3`（`compose-bom:2025.09.01`），采用无描边 Surface Container 色阶、自定义分段式圆角卡片组、弹簧动效与完整 Edge-to-Edge 适配（深浅色主题自动切换）。
- **Hero 状态看板与 Bento 双数据卡**：展示 LSPosed 激活状态、API 版本与缺少的作用域，支持 **一键申请缺少的作用域**；等宽数字展示「已启用应用 / 总应用」与「小组件总数」，集成高辨识度「立即刷新负一屏小部件列表」主按钮。
- **Material You 动态取色**：支持 Android 12+ 跟随系统壁纸自动取色及关闭时的默认主题色板回退，并提供实时色板预览。
- **独立「应用过滤」管理页**：支持按应用名/包名搜索、全部 / 用户应用 / 系统应用 / 已屏蔽分类筛选及批量全部开启/关闭。
- **实时配置同步**：基于 `RemotePreferences` 与广播机制实现设置变更自动通知 UMS 重同步；提供折叠式「使用说明与作用域」卡片（支持包名一键复制）与底部关于面板。
- **功能开关**：总开关、多尺寸变体、包含系统应用小部件、包含隐藏小部件（`HIDE_FROM_PICKER`）、名称显示尺寸后缀。

### APK 体积优化
- Release 构建启用 R8 代码优化/混淆（`isMinifyEnabled = true`）与资源裁剪（`isShrinkResources = true`）；
- 仅打包 `arm64-v8a` 架构原生库（保持未压缩页对齐以兼容 16KB 页设备）；
- 语言资源裁剪为 `zh` / `zh-rCN` / `zh-rTW` / `en`；
- 开启 `.dex` DEFLATE 压缩（`useLegacyPackaging = true`），移除 `dependenciesInfo`、`vcsInfo` 与冗余元数据（完整保留 `META-INF/xposed/*`）；
- 发布包体积由未裁剪前的约 **20.07 MiB** 缩减至约 **1.08 MiB**（缩减约 **94.6%**）。

## 安装与使用

1. 前往 [GitHub Releases](../../releases) 下载最新的 `ShelfEnhance-v1.1.0.apk` 并安装（如从旧包名迁移，请先卸载旧版并在 LSPosed 重新勾选新模块）。
2. 在 **LSPosed** 中启用模块「**负一屏增强**」，确认已勾选作用域：
   - `com.oplus.pantanal.ums`
   - `com.coloros.assistantscreen`
   （也可直接打开配套 App，在顶部状态卡点击「一键申请缺少的作用域」。）
3. 强制停止上述两个应用，或直接重启手机。
4. 打开负一屏 → 右上角「**+**」→「**全部卡片**」，即可按应用分组查看并添加原生安卓小部件。
5. 修改设置或应用过滤后，模块会通过 `RemotePreferences` 自动通知 UMS 重新同步；若未即时生效，可点击 App 内的「**立即刷新负一屏小部件列表**」按钮并重新打开卡片商店。

## 实现原理简述

- **`HookEntry`**（`META-INF/xposed/java_init.list`）：继承 `io.github.libxposed.api.XposedModule`，在 `onPackageReady` 按包名路由至目标 Hook，在非目标进程主动调用 `detach()`。
- **UMS 侧（`UmsOperationWidgetHook`）**：
  - Hook `OperationWidgetConfigRepository` 的同步与分发方法，在保留官方列表的同时合成本机已安装 `AppWidget` 的 `OperationWidgetConfigPO`（`category = 5`、`displayArea = 1` 仅限负一屏展示）；
  - 当 `appInfo.icon` 与 `info.icon` 均为 `0` 时兜底输出 `"@0"`，交由速览侧图标 Hook 回退读取应用图标；
  - 按需解锁 `FeatureOption.d()` 与 `AppWidgetManagerCompat.g()`（可选包含 `HIDE_FROM_PICKER` 小部件）；
  - 监听 `RemotePreferences` 变更与 `ACTION_RELOAD_WIDGETS` 广播触发异步重同步。
- **负一屏侧（`AssistantScreenHook` / `WidgetHeightStore`）**：
  - Hook `CardStoreCardView` 处理回收复用清理与原生小部件预览渲染；
  - Hook `com.bumptech.glide.RequestManager.load(String)`（过滤非桥接/合成方法），对 `android.resource://` URI 按 `appInfo.icon` / `.xml` 分类转交 ColorOS 原生图标模型、`load(Uri)` 或 `Drawable` 回退，修复 AdaptiveIcon 空白占位问题；
  - Hook `CardInfo.getHeight()`、`OperationWidgetHostView.onMeasure()` 与 `OperationWidgetHost.deleteAppWidgetId()` 实现自定义高度持久化与清理；
  - Hook 长按弹窗构造逻辑注入「调整高度」与「重新配置」，并 Hook `OperationWidgetConfigureActivity.onActivityResult()` 防止重配取消时误删卡片。
- **核心纯逻辑（`WidgetSpecMapper`）**：负责合成 `type` / `groupId` 哈希映射、网格尺寸计算、名称格式化与 `android.resource://` URI 解析，附带 JUnit 单元测试。

## 本地构建

环境要求：JDK 17、Android SDK `platforms;android-37.0` 与 `build-tools;37.0.0`。

```bash
# 运行单元测试并构建 Debug APK（无需签名配置）
./gradlew testDebugUnitTest assembleDebug

# 构建 Release APK（已启用 R8 与资源瘦身）
./gradlew assembleRelease
```

如需对 Release APK 签名，可在项目根目录创建 `keystore.properties`（已在 `.gitignore` 中忽略）：

```properties
storeFile=keystore/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

或通过环境变量传入（适用于 GitHub Actions）：`KEYSTORE_FILE`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（在仓库 Secrets 中配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 即可自动签名）。

> **提示**：项目源码通过 `META-INF/xposed/` 声明模块信息与作用域（`minApiVersion=101`、`targetApiVersion=102`、`exceptionMode=protective`），不包含任何旧版 `assets/xposed_init` 或 Manifest `xposed*` `<meta-data>`。

## 作者

- **酷安@茶凉酒寒cc**
- **Antigravity**（AI 协作开发）

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。

## 免责声明

- 本项目与 OPPO、OnePlus、Realme 或 ColorOS 无任何隶属关系，仅用于学习与个人研究交流。
- 模块依赖 ColorOS 内部类名/方法签名反射，未来系统大版本更新后可能需要适配。
