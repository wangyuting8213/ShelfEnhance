package io.github.oplusassistantwidgets.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Process
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.service.XposedService
import io.github.oplusassistantwidgets.App
import io.github.oplusassistantwidgets.R
import io.github.oplusassistantwidgets.config.ModuleConfig
import java.util.concurrent.Executors

class MainActivity : Activity(), App.ServiceStateListener {
    private data class AppWidgetGroup(
        val packageName: String,
        val label: String,
        val widgetCount: Int,
        val isSystem: Boolean,
        val icon: Drawable?
    )

    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "WidgetAppLoader").apply { isDaemon = true }
    }

    private var xposedService: XposedService? = null
    private var prefs: SharedPreferences? = null
    private var excludedPackages: MutableSet<String> = HashSet()
    private var allGroups: List<AppWidgetGroup> = emptyList()
    private var filterQuery: String = ""
    private var bindingSwitches: Boolean = false

    private val settingSwitches = HashMap<String, Pair<Switch, Boolean>>()

    private lateinit var statusCard: LinearLayout
    private lateinit var statusTitleView: TextView
    private lateinit var statusDetailView: TextView
    private lateinit var requestScopeButton: Button
    private lateinit var providerCountView: TextView
    private lateinit var appListContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
        loadExcludedPackagesFromPrefs()
        setContentView(buildContentView())
        updateServiceBanner(App.mService)
        loadWidgetAppsAsync()
    }

    override fun onStart() {
        super.onStart()
        App.addServiceStateListener(this, true)
    }

    override fun onStop() {
        App.removeServiceStateListener(this)
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }

    override fun onServiceStateChanged(service: XposedService?) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            xposedService = service
            if (service != null) {
                val hasRemote = try {
                    (service.frameworkProperties and XposedService.PROP_CAP_REMOTE) != 0L
                } catch (_: Throwable) {
                    false
                }
                prefs = if (hasRemote) {
                    try {
                        service.getRemotePreferences(ModuleConfig.PREFS_NAME)
                    } catch (_: Throwable) {
                        getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
                    }
                } else {
                    getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
                }
            } else {
                prefs = getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
            }
            loadExcludedPackagesFromPrefs()
            syncSwitchStatesFromPrefs()
            updateServiceBanner(service)
            renderAppGroups()
        }
    }

    private fun loadExcludedPackagesFromPrefs() {
        excludedPackages = prefs
            ?.getStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, emptySet())
            ?.toMutableSet()
            ?: HashSet()
    }

    private fun syncSwitchStatesFromPrefs() {
        bindingSwitches = true
        try {
            for ((key, pair) in settingSwitches) {
                val (toggle, defaultVal) = pair
                toggle.isChecked = prefs?.getBoolean(key, defaultVal) ?: defaultVal
            }
        } finally {
            bindingSwitches = false
        }
    }

    private fun updateServiceBanner(service: XposedService?) {
        val night = isNight()
        if (service == null) {
            statusCard.background = roundRect(
                if (night) Color.parseColor("#3B2418") else Color.parseColor("#FFF2E8"),
                dp(14)
            )
            statusTitleView.text = "模块尚未在 LSPosed 中激活"
            statusTitleView.setTextColor(
                if (night) Color.parseColor("#FFB074") else Color.parseColor("#B84A00")
            )
            statusDetailView.text =
                "请在 LSPosed 中启用本模块，并勾选作用域：com.oplus.pantanal.ums 与 com.coloros.assistantscreen，随后重启这两个应用。"
            requestScopeButton.visibility = View.GONE
            return
        }

        val info = try {
            val fwName = service.frameworkName
            val fwVersion = service.frameworkVersion
            val api = service.apiVersion
            val scope = service.scope
            val missing = ModuleConfig.REQUIRED_SCOPES.filterNot { scope.contains(it) }
            Triple("$fwName $fwVersion (API $api)", missing, null)
        } catch (t: Throwable) {
            Triple("LSPosed (API 102)", emptyList(), t.message)
        }

        val fwLabel = info.first
        val missingScopes = info.second
        val err = info.third

        if (err != null) {
            statusCard.background = roundRect(
                if (night) Color.parseColor("#3B2418") else Color.parseColor("#FFF2E8"),
                dp(14)
            )
            statusTitleView.text = "服务状态读取异常"
            statusTitleView.setTextColor(
                if (night) Color.parseColor("#FFB074") else Color.parseColor("#B84A00")
            )
            statusDetailView.text = err
            requestScopeButton.visibility = View.GONE
            return
        }

        if (missingScopes.isEmpty()) {
            statusCard.background = roundRect(
                if (night) Color.parseColor("#173324") else Color.parseColor("#E8F7EE"),
                dp(14)
            )
            statusTitleView.text = "模块已激活 · $fwLabel"
            statusTitleView.setTextColor(
                if (night) Color.parseColor("#6CE09B") else Color.parseColor("#177B42")
            )
            statusDetailView.text =
                "作用域已就绪（RemotePreferences 实时同步中）。修改设置后会自动通知 UMS 重新同步。"
            requestScopeButton.visibility = View.GONE
        } else {
            statusCard.background = roundRect(
                if (night) Color.parseColor("#3B2E16") else Color.parseColor("#FFF7E6"),
                dp(14)
            )
            statusTitleView.text = "已激活 · $fwLabel（缺少作用域）"
            statusTitleView.setTextColor(
                if (night) Color.parseColor("#FFD274") else Color.parseColor("#AD6800")
            )
            statusDetailView.text = "缺少以下作用域：${missingScopes.joinToString("、")}"
            requestScopeButton.visibility = View.VISIBLE
            requestScopeButton.setOnClickListener {
                requestMissingScopes(service, missingScopes)
            }
        }
    }

    private fun requestMissingScopes(service: XposedService, missing: List<String>) {
        requestScopeButton.isEnabled = false
        try {
            service.requestScope(missing, object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        requestScopeButton.isEnabled = true
                        Toast.makeText(
                            this@MainActivity,
                            "已授权作用域：${approved.joinToString("、")}，请重启目标应用生效",
                            Toast.LENGTH_LONG
                        ).show()
                        updateServiceBanner(xposedService)
                    }
                }

                override fun onScopeRequestFailed(message: String) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        requestScopeButton.isEnabled = true
                        Toast.makeText(
                            this@MainActivity,
                            "申请作用域失败：$message",
                            Toast.LENGTH_SHORT
                        ).show()
                        updateServiceBanner(xposedService)
                    }
                }
            })
        } catch (t: Throwable) {
            requestScopeButton.isEnabled = true
            Toast.makeText(this, "申请作用域异常：${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isNight(): Boolean {
        return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun buildContentView(): View {
        val night = isNight()
        val bgColor = if (night) Color.parseColor("#111318") else Color.parseColor("#F3F5F9")
        val cardColor = if (night) Color.parseColor("#1C1F26") else Color.WHITE
        val textPrimary = if (night) Color.parseColor("#ECEEF2") else Color.parseColor("#16181D")
        val textSecondary = if (night) Color.parseColor("#9DA4B2") else Color.parseColor("#5C6473")
        val accent = Color.parseColor("#1A6EFF")

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
        }

        // Edge-to-edge safe insets handling for Android 15+ (targetSdk 37).
        scrollView.setOnApplyWindowInsetsListener { _, insets ->
            val sysBars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val pad = dp(16)
            root.setPadding(pad + sysBars.left, pad + sysBars.top, pad + sysBars.right, pad + sysBars.bottom)
            insets
        }

        // Header title
        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textPrimary)
        })
        root.addView(TextView(this).apply {
            text = "v1.1.0 · libxposed API 102"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(textSecondary)
            setPadding(0, dp(2), 0, 0)
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.author_attribution)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(textSecondary)
            setPadding(0, dp(2), 0, dp(12))
        })

        // Status banner
        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(14)
            setPadding(pad, pad, pad, pad)
            background = roundRect(
                if (night) Color.parseColor("#3B2418") else Color.parseColor("#FFF2E8"),
                dp(14)
            )
        }
        statusTitleView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        statusDetailView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(textSecondary)
            setPadding(0, dp(4), 0, 0)
        }
        requestScopeButton = Button(this).apply {
            text = "一键申请缺少的作用域"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundRect(accent, dp(9))
            visibility = View.GONE
        }
        statusCard.addView(statusTitleView)
        statusCard.addView(statusDetailView)
        statusCard.addView(
            requestScopeButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply {
                topMargin = dp(10)
            }
        )
        root.addView(statusCard, marginBottomLp(dp(12)))

        // Settings card
        val settingsCard = makeCard(cardColor)
        settingsCard.addView(sectionTitle("功能设置", textPrimary))
        settingsCard.addView(
            makeSwitchRow(
                title = "启用原生小部件解锁",
                subtitle = "总开关：向负一屏注入已安装的原生 AppWidget",
                key = ModuleConfig.KEY_ENABLED,
                defaultValue = ModuleConfig.DEFAULT_ENABLED,
                textPrimary = textPrimary,
                textSecondary = textSecondary
            )
        )
        settingsCard.addView(
            makeSwitchRow(
                title = "生成多尺寸变体",
                subtitle = "为可缩放小部件同时提供 2×2 / 4×2 / 4×4（遵循平台限制）",
                key = ModuleConfig.KEY_MULTI_SIZE,
                defaultValue = ModuleConfig.DEFAULT_MULTI_SIZE,
                textPrimary = textPrimary,
                textSecondary = textSecondary
            )
        )
        settingsCard.addView(
            makeSwitchRow(
                title = "包含系统应用小部件",
                subtitle = "允许显示系统自带及预装应用提供的原生小部件",
                key = ModuleConfig.KEY_INCLUDE_SYSTEM,
                defaultValue = ModuleConfig.DEFAULT_INCLUDE_SYSTEM,
                textPrimary = textPrimary,
                textSecondary = textSecondary
            )
        )
        settingsCard.addView(
            makeSwitchRow(
                title = "包含隐藏小部件",
                subtitle = "显示标记了 HIDE_FROM_PICKER 的小部件（可能含调试组件）",
                key = ModuleConfig.KEY_INCLUDE_HIDDEN,
                defaultValue = ModuleConfig.DEFAULT_INCLUDE_HIDDEN,
                textPrimary = textPrimary,
                textSecondary = textSecondary
            )
        )
        settingsCard.addView(
            makeSwitchRow(
                title = "名称显示尺寸后缀",
                subtitle = "在卡片名称后附加 (2×2) / (4×2) / (4×4) 以便区分",
                key = ModuleConfig.KEY_SHOW_SIZE_SUFFIX,
                defaultValue = ModuleConfig.DEFAULT_SHOW_SIZE_SUFFIX,
                textPrimary = textPrimary,
                textSecondary = textSecondary
            )
        )
        root.addView(settingsCard, marginBottomLp(dp(12)))

        // Sync card
        val syncCard = makeCard(cardColor)
        providerCountView = TextView(this).apply {
            text = "正在扫描本机原生小部件…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(textSecondary)
        }
        syncCard.addView(providerCountView)

        val refreshButton = Button(this).apply {
            text = "立即刷新负一屏小部件列表"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundRect(accent, dp(10))
            setOnClickListener {
                val intent = Intent(ModuleConfig.ACTION_RELOAD_WIDGETS).apply {
                    setPackage(ModuleConfig.TARGET_UMS_PACKAGE)
                }
                sendBroadcast(intent)
                Toast.makeText(
                    this@MainActivity,
                    "已发送刷新广播，请重新打开负一屏卡片商店查看",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        val btnLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(44)
        ).apply {
            topMargin = dp(10)
        }
        syncCard.addView(refreshButton, btnLp)
        root.addView(syncCard, marginBottomLp(dp(12)))

        // Per-app filter card
        val filterCard = makeCard(cardColor)
        filterCard.addView(sectionTitle("应用过滤（开启 = 显示在负一屏）", textPrimary))

        val searchInput = EditText(this).apply {
            hint = "搜索应用名称或包名…"
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            val hPad = dp(12)
            val vPad = dp(8)
            setPadding(hPad, vPad, hPad, vPad)
            background = roundRect(
                if (night) Color.parseColor("#252932") else Color.parseColor("#F1F3F7"),
                dp(10)
            )
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    filterQuery = s?.toString()?.trim().orEmpty()
                    renderAppGroups()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        filterCard.addView(searchInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })

        appListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        filterCard.addView(appListContainer)
        root.addView(filterCard, marginBottomLp(dp(12)))

        // Usage guide card
        val guideCard = makeCard(cardColor)
        guideCard.addView(sectionTitle("使用说明", textPrimary))
        guideCard.addView(TextView(this).apply {
            text = "1. 本版本已迁移至现代 libxposed API 102，兼容 LSPosed API 调用保护。\n" +
                "2. 在 LSPosed 中启用模块并确认作用域：\n" +
                "   • com.oplus.pantanal.ums（智能服务框架）\n" +
                "   • com.coloros.assistantscreen（速览 / 负一屏）\n" +
                "3. 强制停止上述两个应用，或直接重启手机。\n" +
                "4. 打开负一屏 → 右上角「+」→「全部卡片」，即可按应用分组添加原生安卓小部件。\n" +
                "5. 已添加小部件长按菜单支持「调整高度」与「重新配置」。\n" +
                "6. 修改设置后通过 RemotePreferences 实时同步；必要时可点击上方按钮手动强制刷新。"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setTextColor(textSecondary)
            setPadding(0, dp(6), 0, 0)
        })
        guideCard.addView(TextView(this).apply {
            text = getString(R.string.author_attribution)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(textSecondary)
            setPadding(0, dp(10), 0, 0)
        })
        root.addView(guideCard)

        scrollView.addView(root)
        return scrollView
    }

    private fun makeCard(bgColor: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(14)
            setPadding(pad, pad, pad, pad)
            background = roundRect(bgColor, dp(14))
        }
    }

    private fun sectionTitle(title: String, color: Int): TextView {
        return TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color)
        }
    }

    private fun makeSwitchRow(
        title: String,
        subtitle: String,
        key: String,
        defaultValue: Boolean,
        textPrimary: Int,
        textSecondary: Int
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(6))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        textCol.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(textPrimary)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(textSecondary)
            setPadding(0, dp(2), dp(8), 0)
        })
        val toggle = Switch(this).apply {
            isChecked = prefs?.getBoolean(key, defaultValue) ?: defaultValue
            setOnCheckedChangeListener { _, isChecked ->
                if (!bindingSwitches) {
                    prefs?.edit()?.putBoolean(key, isChecked)?.apply()
                }
            }
        }
        settingSwitches[key] = toggle to defaultValue
        row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle)
        return row
    }

    private fun loadWidgetAppsAsync() {
        ioExecutor.execute {
            val awm = AppWidgetManager.getInstance(this)
            val pm = packageManager
            val providers = try {
                awm?.getInstalledProvidersForProfile(Process.myUserHandle()) ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }

            val counts = HashMap<String, Int>()
            var total = 0
            for (info in providers) {
                val pkg = info.provider?.packageName ?: continue
                if (pkg == ModuleConfig.TARGET_ASSISTANT_PACKAGE ||
                    pkg == ModuleConfig.TARGET_UMS_PACKAGE ||
                    pkg == ModuleConfig.MODULE_PACKAGE
                ) {
                    continue
                }
                counts[pkg] = (counts[pkg] ?: 0) + 1
                total++
            }

            val groups = counts.entries.map { (pkg, count) ->
                val appInfo = try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (_: Throwable) {
                    null
                }
                val label = try {
                    if (appInfo != null) pm.getApplicationLabel(appInfo).toString() else pkg
                } catch (_: Throwable) {
                    pkg
                }
                val icon = try {
                    pm.getApplicationIcon(pkg)
                } catch (_: Throwable) {
                    null
                }
                val isSystem = appInfo != null && (
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    )
                AppWidgetGroup(
                    packageName = pkg,
                    label = label,
                    widgetCount = count,
                    isSystem = isSystem,
                    icon = icon
                )
            }.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allGroups = groups
                providerCountView.text = "共检测到 ${groups.size} 个应用 / $total 个原生小部件"
                renderAppGroups()
            }
        }
    }

    private fun renderAppGroups() {
        appListContainer.removeAllViews()
        val night = isNight()
        val textPrimary = if (night) Color.parseColor("#ECEEF2") else Color.parseColor("#16181D")
        val textSecondary = if (night) Color.parseColor("#9DA4B2") else Color.parseColor("#5C6473")
        val dividerColor = if (night) Color.parseColor("#2A2E38") else Color.parseColor("#EAEDF3")

        val q = filterQuery.lowercase()
        val visible = if (q.isEmpty()) {
            allGroups
        } else {
            allGroups.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }

        if (visible.isEmpty()) {
            appListContainer.addView(TextView(this).apply {
                text = if (allGroups.isEmpty()) "未检测到可用小部件应用" else "无匹配应用"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(16))
            })
            return
        }

        visible.forEachIndexed { index, group ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }

            val iconView = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                if (group.icon != null) setImageDrawable(group.icon)
            }
            val iconSize = dp(34)
            row.addView(iconView, LinearLayout.LayoutParams(iconSize, iconSize).apply {
                marginEnd = dp(10)
            })

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            val tag = if (group.isSystem) " · 系统" else ""
            infoCol.addView(TextView(this).apply {
                text = "${group.label} (${group.widgetCount}$tag)"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            infoCol.addView(TextView(this).apply {
                text = group.packageName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(textSecondary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val toggle = Switch(this).apply {
                isChecked = !excludedPackages.contains(group.packageName)
                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        excludedPackages.remove(group.packageName)
                    } else {
                        excludedPackages.add(group.packageName)
                    }
                    prefs?.edit()
                        ?.putStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, HashSet(excludedPackages))
                        ?.apply()
                }
            }
            row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
            row.addView(toggle)
            appListContainer.addView(row)

            if (index < visible.lastIndex) {
                appListContainer.addView(View(this).apply {
                    setBackgroundColor(dividerColor)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            }
        }
    }

    private fun roundRect(color: Int, radiusPx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(color)
        }
    }

    private fun marginBottomLp(bottomPx: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = bottomPx
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
