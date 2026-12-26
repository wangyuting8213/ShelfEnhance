package io.github.oplusassistantwidgets.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Process
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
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
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "WidgetCounterLoader").apply { isDaemon = true }
    }

    private lateinit var colors: M3Colors
    private var appliedDynamicColor: Boolean = true

    private var xposedService: XposedService? = null
    private var prefs: SharedPreferences? = null
    private var detectedPackages: Set<String> = emptySet()
    private var detectedWidgetCount: Int = 0
    private var scanFinished: Boolean = false
    private var bindingSwitches: Boolean = false

    private val settingSwitches = HashMap<String, Pair<Switch, Boolean>>()

    private lateinit var statusCard: LinearLayout
    private lateinit var statusIconBadge: LinearLayout
    private lateinit var statusIconView: ImageView
    private lateinit var statusTitleView: TextView
    private lateinit var statusDetailView: TextView
    private lateinit var requestScopeButton: LinearLayout
    private lateinit var filterSubtitleView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedDynamicColor = UiPrefs.isDynamicColorEnabled(this)
        colors = MaterialYouTheme.resolve(this, appliedDynamicColor)
        MaterialYouTheme.applyEdgeToEdge(this, colors)

        prefs = PrefsBridge.resolveModulePrefs(this, App.mService)
        setContentView(buildContentView())
        updateServiceBanner(App.mService)
        updateFilterSubtitle()
        scanProvidersAsync()
    }

    override fun onStart() {
        super.onStart()
        App.addServiceStateListener(this, true)
    }

    override fun onResume() {
        super.onResume()
        if (UiPrefs.isDynamicColorEnabled(this) != appliedDynamicColor) {
            recreate()
            return
        }
        prefs = PrefsBridge.resolveModulePrefs(this, xposedService ?: App.mService)
        syncSwitchStatesFromPrefs()
        updateFilterSubtitle()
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
            prefs = PrefsBridge.resolveModulePrefs(this, service)
            syncSwitchStatesFromPrefs()
            updateServiceBanner(service)
            updateFilterSubtitle()
        }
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

    private fun updateFilterSubtitle() {
        if (!scanFinished) {
            filterSubtitleView.text = "正在扫描本机原生小部件…"
            return
        }
        val excluded = prefs?.getStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, emptySet()) ?: emptySet()
        val totalApps = detectedPackages.size
        val enabledApps = detectedPackages.count { !excluded.contains(it) }
        filterSubtitleView.text = "已启用 $enabledApps / $totalApps 个应用 · 共 $detectedWidgetCount 个小部件"
    }

    private fun updateServiceBanner(service: XposedService?) {
        val radius = dp(24)
        if (service == null) {
            statusCard.background = MaterialYouTheme.roundRect(colors.errorContainer, radius)
            statusIconBadge.background = MaterialYouTheme.roundRect(
                MaterialYouTheme.withAlpha(colors.onErrorContainer, 0.14f),
                dp(22)
            )
            statusIconView.setImageResource(R.drawable.ic_warning)
            statusIconView.imageTintList = ColorStateList.valueOf(colors.onErrorContainer)
            statusTitleView.text = "模块尚未在 LSPosed 中激活"
            statusTitleView.setTextColor(colors.onErrorContainer)
            statusDetailView.text =
                "请在 LSPosed 中启用「负一屏增强」，并勾选 com.oplus.pantanal.ums 与 com.coloros.assistantscreen，随后重启这两个应用。"
            statusDetailView.setTextColor(MaterialYouTheme.withAlpha(colors.onErrorContainer, 0.85f))
            requestScopeButton.visibility = View.GONE
            return
        }

        val info = try {
            val fwLabel = "${service.frameworkName} ${service.frameworkVersion} (API ${service.apiVersion})"
            val scope = service.scope
            val missing = ModuleConfig.REQUIRED_SCOPES.filterNot { scope.contains(it) }
            Triple(fwLabel, missing, null)
        } catch (t: Throwable) {
            Triple("LSPosed (API 102)", emptyList(), t.message)
        }

        val fwLabel = info.first
        val missingScopes = info.second
        val err = info.third

        if (err != null) {
            statusCard.background = MaterialYouTheme.roundRect(colors.errorContainer, radius)
            statusIconBadge.background = MaterialYouTheme.roundRect(
                MaterialYouTheme.withAlpha(colors.onErrorContainer, 0.14f),
                dp(22)
            )
            statusIconView.setImageResource(R.drawable.ic_warning)
            statusIconView.imageTintList = ColorStateList.valueOf(colors.onErrorContainer)
            statusTitleView.text = "服务状态读取异常"
            statusTitleView.setTextColor(colors.onErrorContainer)
            statusDetailView.text = err
            statusDetailView.setTextColor(MaterialYouTheme.withAlpha(colors.onErrorContainer, 0.85f))
            requestScopeButton.visibility = View.GONE
            return
        }

        if (missingScopes.isEmpty()) {
            statusCard.background = MaterialYouTheme.roundRect(colors.primaryContainer, radius)
            statusIconBadge.background = MaterialYouTheme.roundRect(
                MaterialYouTheme.withAlpha(colors.onPrimaryContainer, 0.12f),
                dp(22)
            )
            statusIconView.setImageResource(R.drawable.ic_check_circle)
            statusIconView.imageTintList = ColorStateList.valueOf(colors.onPrimaryContainer)
            statusTitleView.text = "模块已激活 · $fwLabel"
            statusTitleView.setTextColor(colors.onPrimaryContainer)
            statusDetailView.text = "作用域已就绪，设置项通过 RemotePreferences 实时同步。"
            statusDetailView.setTextColor(MaterialYouTheme.withAlpha(colors.onPrimaryContainer, 0.82f))
            requestScopeButton.visibility = View.GONE
        } else {
            statusCard.background = MaterialYouTheme.roundRect(colors.warningContainer, radius)
            statusIconBadge.background = MaterialYouTheme.roundRect(
                MaterialYouTheme.withAlpha(colors.onWarningContainer, 0.14f),
                dp(22)
            )
            statusIconView.setImageResource(R.drawable.ic_warning)
            statusIconView.imageTintList = ColorStateList.valueOf(colors.onWarningContainer)
            statusTitleView.text = "已激活 · $fwLabel"
            statusTitleView.setTextColor(colors.onWarningContainer)
            statusDetailView.text = "缺少作用域：${missingScopes.joinToString("、")}"
            statusDetailView.setTextColor(MaterialYouTheme.withAlpha(colors.onWarningContainer, 0.85f))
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

    private fun buildContentView(): View {
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(colors.surface)
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
        }

        scrollView.setOnApplyWindowInsetsListener { _, insets ->
            val sysBars = insets.getInsets(WindowInsets.Type.systemBars())
            val pad = dp(16)
            root.setPadding(
                pad + sysBars.left,
                pad + sysBars.top + dp(6),
                pad + sysBars.right,
                pad + sysBars.bottom + dp(12)
            )
            insets
        }

        // Top Header
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(14))
        }
        val appIcon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = MaterialYouTheme.roundRect(Color.TRANSPARENT, dp(12))
            clipToOutline = true
        }
        headerRow.addView(appIcon, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            marginEnd = dp(14)
        })

        val headerTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleLine.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colors.onSurface)
        })
        titleLine.addView(TextView(this).apply {
            text = "v1.1.0 · API 102"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(colors.onSecondaryContainer)
            background = MaterialYouTheme.roundRect(colors.secondaryContainer, dp(10))
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = dp(10)
        })
        headerTextCol.addView(titleLine)
        headerTextCol.addView(TextView(this).apply {
            text = getString(R.string.author_attribution)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.onSurfaceVariant)
            setPadding(0, dp(3), 0, 0)
        })
        headerRow.addView(headerTextCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(headerRow)

        // Hero Status Card
        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(18)
            setPadding(pad, pad, pad, pad)
        }
        val statusHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusIconBadge = LinearLayout(this).apply {
            gravity = Gravity.CENTER
        }
        statusIconView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        statusIconBadge.addView(statusIconView, LinearLayout.LayoutParams(dp(22), dp(22)))
        statusHeader.addView(statusIconBadge, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
            marginEnd = dp(14)
        })
        val statusTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        statusTitleView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        statusDetailView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setPadding(0, dp(3), 0, 0)
        }
        statusTextCol.addView(statusTitleView)
        statusTextCol.addView(statusDetailView)
        statusHeader.addView(statusTextCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusCard.addView(statusHeader)

        requestScopeButton = MaterialYouTheme.createPillButton(
            ctx = this,
            text = "一键申请缺少的作用域",
            bgColor = colors.onWarningContainer,
            fgColor = colors.warningContainer,
            rippleColor = MaterialYouTheme.withAlpha(colors.warningContainer, 0.25f),
            heightDp = 42
        ).apply {
            visibility = View.GONE
        }
        statusCard.addView(
            requestScopeButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        )
        root.addView(statusCard, marginBottomLp(dp(14)))

        // Quick Entry Card (Dedicated App Filter Page + Force Refresh)
        val quickCard = MaterialYouTheme.createCard(this, colors, radiusDp = 22)
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(16), dp(14), dp(14), dp(14))
            background = MaterialYouTheme.rippleRoundRect(
                fillColor = Color.TRANSPARENT,
                rippleColor = MaterialYouTheme.withAlpha(colors.primary, 0.14f),
                radiusPx = dp(22)
            )
            setOnClickListener {
                startActivity(Intent(this@MainActivity, AppFilterActivity::class.java))
            }
        }
        filterRow.addView(
            MaterialYouTheme.createIconBadge(
                this,
                R.drawable.ic_apps,
                colors.secondaryContainer,
                colors.onSecondaryContainer,
                sizeDp = 42,
                iconSizeDp = 22
            ),
            LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                marginEnd = dp(14)
            }
        )
        val filterTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        filterTextCol.addView(TextView(this).apply {
            text = "应用过滤"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colors.onSurface)
        })
        filterSubtitleView = TextView(this).apply {
            text = "正在扫描本机原生小部件…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colors.onSurfaceVariant)
            setPadding(0, dp(2), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        filterTextCol.addView(filterSubtitleView)
        filterRow.addView(filterTextCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        filterRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(colors.onSurfaceVariant)
        }, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
            marginStart = dp(6)
        })
        quickCard.addView(filterRow)

        quickCard.addView(MaterialYouTheme.createDivider(this, colors, insetStartDp = 16, insetEndDp = 16))

        val refreshWrap = LinearLayout(this).apply {
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        val refreshBtn = MaterialYouTheme.createPillButton(
            ctx = this,
            text = "立即刷新负一屏小部件列表",
            bgColor = colors.primary,
            fgColor = colors.onPrimary,
            rippleColor = MaterialYouTheme.withAlpha(colors.onPrimary, 0.2f),
            iconRes = R.drawable.ic_refresh,
            heightDp = 46
        ).apply {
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
        refreshWrap.addView(refreshBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        quickCard.addView(refreshWrap)
        root.addView(quickCard, marginBottomLp(dp(14)))

        // Appearance & Dynamic Color Card
        val themeCard = MaterialYouTheme.createCard(this, colors, radiusDp = 22)
        val themeTitle = sectionTitle("外观与主题")
        themeTitle.setPadding(dp(18), dp(14), dp(18), dp(4))
        themeCard.addView(themeTitle)

        val dynamicRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(16), dp(10), dp(16), dp(12))
            background = MaterialYouTheme.rippleRoundRect(
                fillColor = Color.TRANSPARENT,
                rippleColor = MaterialYouTheme.withAlpha(colors.primary, 0.12f),
                radiusPx = dp(16)
            )
        }
        dynamicRow.addView(
            MaterialYouTheme.createIconBadge(
                this,
                R.drawable.ic_palette,
                colors.tertiaryContainer,
                colors.onTertiaryContainer,
                sizeDp = 40,
                iconSizeDp = 20
            ),
            LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                marginEnd = dp(14)
            }
        )
        val dynamicTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        dynamicTextCol.addView(TextView(this).apply {
            text = "Material You 动态取色"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(colors.onSurface)
        })
        dynamicTextCol.addView(TextView(this).apply {
            text = "跟随系统壁纸自动取色（Android 12+）"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.onSurfaceVariant)
            setPadding(0, dp(2), dp(8), 0)
        })
        val dynamicToggle = MaterialYouTheme.createM3Switch(this, colors).apply {
            isChecked = appliedDynamicColor
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked != appliedDynamicColor) {
                    UiPrefs.setDynamicColorEnabled(this@MainActivity, isChecked)
                    recreate()
                }
            }
        }
        dynamicRow.setOnClickListener { dynamicToggle.isChecked = !dynamicToggle.isChecked }
        dynamicRow.addView(dynamicTextCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        dynamicRow.addView(dynamicToggle)
        themeCard.addView(dynamicRow)

        // Color swatch strip
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(2), dp(18), dp(14))
        }
        swatchRow.addView(TextView(this).apply {
            text = "当前主题色板"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.onSurfaceVariant)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val swatches = intArrayOf(
            colors.primary,
            colors.primaryContainer,
            colors.secondaryContainer,
            colors.tertiaryContainer
        )
        swatches.forEachIndexed { idx, swatchColor ->
            swatchRow.addView(View(this).apply {
                background = MaterialYouTheme.roundRect(
                    fillColor = swatchColor,
                    radiusPx = dp(11),
                    strokeColor = MaterialYouTheme.withAlpha(colors.outline, 0.35f),
                    strokeWidthPx = dp(1).coerceAtLeast(1)
                )
            }, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                if (idx > 0) marginStart = dp(8)
            })
        }
        themeCard.addView(swatchRow)
        root.addView(themeCard, marginBottomLp(dp(14)))

        // Feature Settings Card
        val settingsCard = MaterialYouTheme.createCard(this, colors, radiusDp = 22)
        val settingsHeader = sectionTitle("功能设置")
        settingsHeader.setPadding(dp(18), dp(14), dp(18), dp(4))
        settingsCard.addView(settingsHeader)

        val rows = listOf(
            Triple("启用原生小部件解锁", "总开关：向负一屏注入已安装的原生 AppWidget", ModuleConfig.KEY_ENABLED to ModuleConfig.DEFAULT_ENABLED),
            Triple("生成多尺寸变体", "为可缩放小部件同时提供 2×2 / 4×2 / 4×4（遵循平台限制）", ModuleConfig.KEY_MULTI_SIZE to ModuleConfig.DEFAULT_MULTI_SIZE),
            Triple("包含系统应用小部件", "允许显示系统自带及预装应用提供的原生小部件", ModuleConfig.KEY_INCLUDE_SYSTEM to ModuleConfig.DEFAULT_INCLUDE_SYSTEM),
            Triple("包含隐藏小部件", "显示标记了 HIDE_FROM_PICKER 的小部件（可能含调试组件）", ModuleConfig.KEY_INCLUDE_HIDDEN to ModuleConfig.DEFAULT_INCLUDE_HIDDEN),
            Triple("名称显示尺寸后缀", "在卡片名称后附加 (2×2) / (4×2) / (4×4) 以便区分", ModuleConfig.KEY_SHOW_SIZE_SUFFIX to ModuleConfig.DEFAULT_SHOW_SIZE_SUFFIX)
        )
        rows.forEachIndexed { index, (title, subtitle, kv) ->
            settingsCard.addView(makeSwitchRow(title, subtitle, kv.first, kv.second))
            if (index < rows.lastIndex) {
                settingsCard.addView(MaterialYouTheme.createDivider(this, colors, insetStartDp = 18, insetEndDp = 18))
            }
        }
        settingsCard.setPadding(0, 0, 0, dp(6))
        root.addView(settingsCard, marginBottomLp(dp(14)))

        // Usage Guide & Attribution Card
        val guideCard = MaterialYouTheme.createCard(this, colors, radiusDp = 22).apply {
            val pad = dp(18)
            setPadding(pad, dp(16), pad, dp(16))
        }
        val guideHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        guideHeader.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_info)
            imageTintList = ColorStateList.valueOf(colors.primary)
        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply {
            marginEnd = dp(8)
        })
        guideHeader.addView(sectionTitle("使用说明"))
        guideCard.addView(guideHeader)
        guideCard.addView(TextView(this).apply {
            text = "1. 本版本基于现代 libxposed API 102，兼容 LSPosed API 调用保护。\n" +
                "2. 在 LSPosed 中启用模块「负一屏增强」并确认作用域：\n" +
                "   • com.oplus.pantanal.ums（智能服务框架）\n" +
                "   • com.coloros.assistantscreen（速览 / 负一屏）\n" +
                "3. 强制停止上述两个应用，或直接重启手机。\n" +
                "4. 打开负一屏 → 右上角「+」→「全部卡片」，即可按应用分组添加原生安卓小部件。\n" +
                "5. 已添加小部件长按菜单支持「调整高度」与「重新配置」。\n" +
                "6. 修改设置或应用过滤后通过 RemotePreferences 实时同步；必要时可点击上方刷新按钮。"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(3.5f).toFloat(), 1.0f)
            setTextColor(colors.onSurfaceVariant)
            setPadding(0, dp(10), 0, dp(12))
        })

        val authorBadgeWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        authorBadgeWrap.addView(TextView(this).apply {
            text = getString(R.string.author_attribution)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.onPrimaryContainer)
            background = MaterialYouTheme.roundRect(colors.primaryContainer, dp(12))
            setPadding(dp(10), dp(4), dp(10), dp(4))
        })
        guideCard.addView(authorBadgeWrap)
        root.addView(guideCard)

        scrollView.addView(root)
        return scrollView
    }

    private fun sectionTitle(title: String): TextView {
        return TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colors.primary)
        }
    }

    private fun makeSwitchRow(
        title: String,
        subtitle: String,
        key: String,
        defaultValue: Boolean
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(18), dp(12), dp(16), dp(12))
            background = MaterialYouTheme.rippleRoundRect(
                fillColor = Color.TRANSPARENT,
                rippleColor = MaterialYouTheme.withAlpha(colors.primary, 0.10f),
                radiusPx = dp(12)
            )
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        textCol.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(colors.onSurface)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.onSurfaceVariant)
            setPadding(0, dp(2), dp(10), 0)
        })
        val toggle = MaterialYouTheme.createM3Switch(this, colors).apply {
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

    private fun scanProvidersAsync() {
        ioExecutor.execute {
            val awm = AppWidgetManager.getInstance(this)
            val providers = try {
                awm?.getInstalledProvidersForProfile(Process.myUserHandle()) ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }

            val pkgs = HashSet<String>()
            var total = 0
            for (info in providers) {
                val pkg = info.provider?.packageName ?: continue
                if (pkg == ModuleConfig.TARGET_ASSISTANT_PACKAGE ||
                    pkg == ModuleConfig.TARGET_UMS_PACKAGE ||
                    pkg == ModuleConfig.MODULE_PACKAGE
                ) {
                    continue
                }
                pkgs.add(pkg)
                total++
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                detectedPackages = pkgs
                detectedWidgetCount = total
                scanFinished = true
                updateFilterSubtitle()
            }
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

    private fun dp(value: Int): Int = MaterialYouTheme.dp(this, value)
    private fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value,
        resources.displayMetrics
    ).toInt()
}
