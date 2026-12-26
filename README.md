# 负一屏增强（OplusAssistantWidgets）

> Unlock native Android `AppWidget` support in OPPO / OnePlus / Realme ColorOS minus-one screen (速览 / 负一屏) using the modern **libxposed API 102**.

通过现代 **libxposed API 102**，为 OPPO / OnePlus / Realme（ColorOS）桌面负一屏（速览）解锁原生安卓小部件（`AppWidget`）支持。

## 适用环境

- **系统**：OPPO / OnePlus / Realme ColorOS 17（已在 OnePlus 13 / Android 17 / API 37.0、`com.coloros.assistantscreen` v17.16.40、`com.oplus.pantanal.ums` v17.30.5 上逆向适配；Android 12+ / API 31+ 可安装）
- **框架**：LSPosed 2.x 等支持现代 **libxposed API 101–102** 的框架（兼容 **Xposed API 调用保护**，不依赖旧版 `de.robv.android.xposed` API）
- **作用域**：
  - `com.oplus.pantanal.ums`（智能服务框架）
  - `com.coloros.assistantscreen`（速览 / 负一屏）

## 主要特性

- **复用系统原生小部件宿主引擎**：ColorOS 内置 `OperationWidget`（`category == 5`）原生小部件渲染引擎，本模块仅在内存中补充配置，不修改云端原始白名单列表。
- **多尺寸变体支持**：为可缩放小部件自动映射并生成 `2×2`、`4×2`、`4×4` 三种固定网格尺寸变体（避开平台 `N_PLUS_FOUR` 高度异常尺寸码）。
- **卡片商店预览增强**：
  - 优先渲染 `previewLayout`（非交互覆盖层，不影响点击与长按添加）；
  - 其次居中展示 `previewImage`；
  - 无预览图时渲染深浅色适配的兜底卡片（图标 + 名称 + 尺寸徽章）。
- **长按菜单增强**：
  - **调整高度**：支持 80–640 dp 滑块（步进 10 dp）、常用预设（120 / 180 / 260 / 360 / 460 dp）与「恢复默认」，按 `appWidgetId` 持久化并在删卡时自动清理；
  - **重新配置**：对于声明了 `configure` Activity 的小部件可直接重新配置，并拦截取消重配时的原厂删卡回滚逻辑。
- **配套设置应用**：
  - 基于 **Material You 动态取色**（Android 12+ 跟随壁纸取色，支持一键切换默认蓝色主题）；
  - 基于 `io.github.libxposed:service` 检测框架激活状态与版本信息，支持 **一键申请缺少的作用域**；
  - 基于 `RemotePreferences` 实现设置项实时同步，同时提供手动强制刷新广播按钮；
  - 独立的 **应用过滤** 管理页面（支持搜索、全部/用户/系统/已屏蔽分类筛选、批量全部开启/关闭）；
  - 支持总开关、多尺寸变体、系统应用小部件、隐藏小部件（`HIDE_FROM_PICKER`）、尺寸后缀开关。

## 安装与使用

1. 安装构建好的 APK（或从 GitHub Releases / Actions Artifacts 下载）。
2. 在 **LSPosed** 中启用模块「**负一屏增强**」，确认已勾选作用域：
   - `com.oplus.pantanal.ums`
   - `com.coloros.assistantscreen`
   （也可直接打开配套 App，点击顶部「一键申请缺少的作用域」。）
3. 强制停止上述两个应用，或直接重启手机。
4. 打开负一屏 → 右上角「**+**」→「**全部卡片**」，即可按应用分组查看并添加原生安卓小部件。
5. 修改设置或应用过滤后，模块会通过 `RemotePreferences` 自动通知 UMS 重新同步；若未即时生效，可点击 App 内的「**立即刷新负一屏小部件列表**」按钮并重新打开卡片商店。

## 实现原理简述

- **`HookEntry`**（`META-INF/xposed/java_init.list`）：继承 `io.github.libxposed.api.XposedModule`，在 `onPackageReady` 按包名路由至目标 Hook，在非目标进程主动调用 `detach()`。
- **UMS 侧（`UmsOperationWidgetHook`）**：
  - Hook `OperationWidgetConfigRepository` 的同步与分发方法，在保留官方列表的同时合成本机已安装 `AppWidget` 的 `OperationWidgetConfigPO`（`category = 5`、`displayArea = 1` 仅限负一屏展示）；
  - 按需解锁 `FeatureOption.d()` 与 `AppWidgetManagerCompat.g()`（可选包含 `HIDE_FROM_PICKER` 小部件）；
  - 监听 `RemotePreferences` 变更与 `ACTION_RELOAD_WIDGETS` 广播触发异步重同步。
- **负一屏侧（`AssistantScreenHook` / `WidgetHeightStore`）**：
  - Hook `CardStoreCardView` 处理回收复用清理与原生小部件预览渲染；
  - Hook `CardInfo.getHeight()`、`OperationWidgetHostView.onMeasure()` 与 `OperationWidgetHost.deleteAppWidgetId()` 实现自定义高度持久化与清理；
  - Hook 长按弹窗构造逻辑注入「调整高度」与「重新配置」，并 Hook `OperationWidgetConfigureActivity.onActivityResult()` 防止重配取消时误删卡片。

## 本地构建

环境要求：JDK 17、Android SDK `platforms;android-37.0` 与 `build-tools;37.0.0`。

```bash
# 运行单元测试并构建 Debug APK（无需签名配置）
./gradlew testDebugUnitTest assembleDebug

# 构建 Release APK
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

> **提示**：项目源码已通过 `META-INF/xposed/` 声明模块信息与作用域（`minApiVersion=101`、`targetApiVersion=102`、`exceptionMode=protective`），不包含任何旧版 `assets/xposed_init` 或 Manifest `xposed*` `<meta-data>`。

## 作者

- **酷安@茶凉酒寒cc**
- **Antigravity**（AI 协作开发）

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。

## 免责声明

- 本项目与 OPPO、OnePlus、Realme 或 ColorOS 无任何隶属关系，仅用于学习与个人研究交流。
- 模块依赖 ColorOS 内部类名/方法签名反射，未来系统大版本更新后可能需要适配。
