package io.github.oplusassistantwidgets.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.service.XposedService
import io.github.oplusassistantwidgets.App
import io.github.oplusassistantwidgets.R
import io.github.oplusassistantwidgets.config.ModuleConfig
import java.util.concurrent.Executors

class AppFilterActivity : Activity(), App.ServiceStateListener {
    private enum class FilterMode(val label: String) {
        ALL("全部"),
        USER("用户应用"),
        SYSTEM("系统应用"),
        EXCLUDED("已屏蔽")
    }

    private data class AppWidgetGroup(
        val packageName: String,
        val label: String,
        val widgetCount: Int,
        val isSystem: Boolean,
        val icon: Drawable?
    )

    private class RowHolder(
        val root: LinearLayout,
        val iconView: ImageView,
        val titleView: TextView,
        val countBadge: TextView,
        val sysBadge: TextView,
        val pkgView: TextView,
        val toggle: Switch
    )

    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AppFilterLoader").apply { isDaemon = true }
    }

    private lateinit var colors: M3Colors
    private var appliedDynamicColor: Boolean = true
    private var prefs: SharedPreferences? = null
    private var excludedPackages: MutableSet<String> = HashSet()
    private var allGroups: List<AppWidgetGroup> = emptyList()
    private var visibleGroups: List<AppWidgetGroup> = emptyList()
    private var filterQuery: String = ""
    private var filterMode: FilterMode = FilterMode.ALL
    private var loaded: Boolean = false

    private lateinit var subtitleView: TextView
    private lateinit var clearSearchBtn: ImageView
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private val chipViews = HashMap<FilterMode, TextView>()
    private lateinit var adapter: AppListAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appliedDynamicColor = UiPrefs.isDynamicColorEnabled(this)
        colors = MaterialYouTheme.resolve(this, appliedDynamicColor)
        MaterialYouTheme.applyEdgeToEdge(this, colors)

        prefs = PrefsBridge.resolveModulePrefs(this, App.mService)
        loadExcludedFromPrefs()

        setContentView(buildContentView())
        loadWidgetAppsAsync()
    }

    override fun onStart() {
        super.onStart()
        App.addServiceStateListener(this, true)
    }

    override fun onResume() {
        super.onResume()
        if (UiPrefs.isDynamicColorEnabled(this) != appliedDynamicColor) {
            recreate()
        }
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
            prefs = PrefsBridge.resolveModulePrefs(this, service)
            loadExcludedFromPrefs()
            applyFilters()
        }
    }

    private fun loadExcludedFromPrefs() {
        excludedPackages = prefs
            ?.getStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, emptySet())
            ?.toMutableSet()
            ?: HashSet()
    }

    private fun persistExcluded() {
        prefs?.edit()
            ?.putStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, HashSet(excludedPackages))
            ?.apply()
    }

    private fun buildContentView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.surface)
        }

        val headerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.surface)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(10))
        }
        val backBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = MaterialYouTheme.rippleRoundRect(
                fillColor = Color.TRANSPARENT,
                rippleColor = MaterialYouTheme.withAlpha(colors.onSurface, 0.14f),
                radiusPx = dp(22)
            )
            setOnClickListener { finish() }
        }
        backBtn.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ColorStateList.valueOf(colors.onSurface)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        topBar.addView(backBtn, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
            marginEnd = dp(8)
        })

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        titleCol.addView(TextView(this).apply {
            text = "应用过滤"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colors.onSurface)
        })
        subtitleView = TextView(this).apply {
            text = "正在扫描本机原生小部件…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.onSurfaceVariant)
            setPadding(0, dp(1), 0, 0)
        }
        titleCol.addView(subtitleView)
        topBar.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        headerContainer.addView(topBar)

        // Material 3 Pill Search Bar
        val searchBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(16), dp(4), dp(12), dp(4))
            background = MaterialYouTheme.roundRect(colors.surfaceContainerHigh, dp(24))
        }
        searchBar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(colors.onSurfaceVariant)
        }, LinearLayout.LayoutParams(dp(20), dp(20)).apply {
            marginEnd = dp(10)
        })
        val searchInput = EditText(this).apply {
            hint = "搜索应用名称或包名…"
            setTextColor(colors.onSurface)
            setHintTextColor(colors.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            isSingleLine = true
            background = null
            setPadding(0, dp(8), 0, dp(8))
        }
        clearSearchBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(colors.onSurfaceVariant)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = MaterialYouTheme.rippleRoundRect(
                fillColor = Color.TRANSPARENT,
                rippleColor = MaterialYouTheme.withAlpha(colors.onSurface, 0.12f),
                radiusPx = dp(16)
            )
            setOnClickListener {
                searchInput.setText("")
            }
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterQuery = s?.toString()?.trim().orEmpty()
                clearSearchBtn.visibility = if (filterQuery.isEmpty()) View.GONE else View.VISIBLE
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        searchBar.addView(searchInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchBar.addView(clearSearchBtn, LinearLayout.LayoutParams(dp(32), dp(32)))
        headerContainer.addView(searchBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
            bottomMargin = dp(10)
        })

        // Filter Chips Row
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        FilterMode.values().forEachIndexed { idx, mode ->
            val chip = TextView(this).apply {
                text = mode.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(7), dp(16), dp(7))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    filterMode = mode
                    styleChips()
                    applyFilters()
                }
            }
            chipViews[mode] = chip
            chipRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (idx > 0) marginStart = dp(8)
            })
        }
        styleChips()
        chipScroll.addView(chipRow)
        headerContainer.addView(chipScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(10)
        })

        // Batch Actions Row
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(2))
        }
        actionRow.addView(TextView(this).apply {
            text = "开启 = 显示在负一屏"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.onSurfaceVariant)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val enableAllBtn = MaterialYouTheme.createPillButton(
            ctx = this,
            text = "全部开启",
            bgColor = colors.secondaryContainer,
            fgColor = colors.onSecondaryContainer,
            rippleColor = MaterialYouTheme.withAlpha(colors.onSecondaryContainer, 0.16f),
            heightDp = 34
        ).apply {
            setPadding(dp(14), dp(5), dp(14), dp(5))
            setOnClickListener { setAllVisible(enabled = true) }
        }
        val disableAllBtn = MaterialYouTheme.createPillButton(
            ctx = this,
            text = "全部关闭",
            bgColor = colors.surfaceContainerHigh,
            fgColor = colors.onSurfaceVariant,
            rippleColor = MaterialYouTheme.withAlpha(colors.onSurface, 0.12f),
            heightDp = 34
        ).apply {
            setPadding(dp(14), dp(5), dp(14), dp(5))
            setOnClickListener { setAllVisible(enabled = false) }
        }
        actionRow.addView(enableAllBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            marginEnd = dp(8)
        })
        actionRow.addView(disableAllBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        headerContainer.addView(actionRow)
        root.addView(headerContainer)

        // ListView
        adapter = AppListAdapter()
        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            clipToPadding = false
            setPadding(dp(16), dp(4), dp(16), dp(16))
            selector = MaterialYouTheme.roundRect(Color.TRANSPARENT, 0)
            this.adapter = this@AppFilterActivity.adapter
        }
        emptyView = TextView(this).apply {
            text = "正在扫描本机原生小部件…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(colors.onSurfaceVariant)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(48), dp(24), dp(48))
        }
        root.addView(emptyView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        root.addView(listView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        listView.visibility = View.GONE

        root.setOnApplyWindowInsetsListener { _, insets ->
            val sysBars = insets.getInsets(WindowInsets.Type.systemBars())
            headerContainer.setPadding(
                dp(12) + sysBars.left,
                dp(8) + sysBars.top,
                dp(12) + sysBars.right,
                dp(8)
            )
            listView.setPadding(
                dp(16) + sysBars.left,
                dp(4),
                dp(16) + sysBars.right,
                dp(16) + sysBars.bottom
            )
            insets
        }

        return root
    }

    private fun styleChips() {
        for ((mode, chip) in chipViews) {
            val selected = mode == filterMode
            if (selected) {
                chip.setTextColor(colors.onSecondaryContainer)
                chip.background = MaterialYouTheme.rippleRoundRect(
                    fillColor = colors.secondaryContainer,
                    rippleColor = MaterialYouTheme.withAlpha(colors.onSecondaryContainer, 0.16f),
                    radiusPx = dp(18)
                )
            } else {
                chip.setTextColor(colors.onSurfaceVariant)
                chip.background = MaterialYouTheme.rippleRoundRect(
                    fillColor = Color.TRANSPARENT,
                    rippleColor = MaterialYouTheme.withAlpha(colors.onSurface, 0.10f),
                    radiusPx = dp(18),
                    strokeColor = colors.outlineVariant,
                    strokeWidthPx = dp(1).coerceAtLeast(1)
                )
            }
        }
    }

    private fun setAllVisible(enabled: Boolean) {
        if (visibleGroups.isEmpty()) return
        for (group in visibleGroups) {
            if (enabled) {
                excludedPackages.remove(group.packageName)
            } else {
                excludedPackages.add(group.packageName)
            }
        }
        persistExcluded()
        applyFilters()
        Toast.makeText(
            this,
            if (enabled) "已开启当前列表全部 ${visibleGroups.size} 个应用" else "已关闭当前列表全部 ${visibleGroups.size} 个应用",
            Toast.LENGTH_SHORT
        ).show()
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
            for (info in providers) {
                val pkg = info.provider?.packageName ?: continue
                if (pkg == ModuleConfig.TARGET_ASSISTANT_PACKAGE ||
                    pkg == ModuleConfig.TARGET_UMS_PACKAGE ||
                    pkg == ModuleConfig.MODULE_PACKAGE
                ) {
                    continue
                }
                counts[pkg] = (counts[pkg] ?: 0) + 1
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
                loaded = true
                applyFilters()
            }
        }
    }

    private fun applyFilters() {
        val total = allGroups.size
        val enabledCount = allGroups.count { !excludedPackages.contains(it.packageName) }
        subtitleView.text = if (loaded) {
            "已启用 $enabledCount / $total 个应用"
        } else {
            "正在扫描本机原生小部件…"
        }

        val q = filterQuery.lowercase()
        visibleGroups = allGroups.filter { group ->
            val modeOk = when (filterMode) {
                FilterMode.ALL -> true
                FilterMode.USER -> !group.isSystem
                FilterMode.SYSTEM -> group.isSystem
                FilterMode.EXCLUDED -> excludedPackages.contains(group.packageName)
            }
            val queryOk = q.isEmpty() ||
                group.label.lowercase().contains(q) ||
                group.packageName.lowercase().contains(q)
            modeOk && queryOk
        }

        adapter.notifyDataSetChanged()
        if (!loaded) {
            emptyView.text = "正在扫描本机原生小部件…"
            emptyView.visibility = View.VISIBLE
            listView.visibility = View.GONE
        } else if (visibleGroups.isEmpty()) {
            emptyView.text = if (allGroups.isEmpty()) "未检测到可用小部件应用" else "没有匹配的应用"
            emptyView.visibility = View.VISIBLE
            listView.visibility = View.GONE
        } else {
            emptyView.visibility = View.GONE
            listView.visibility = View.VISIBLE
        }
    }

    private inner class AppListAdapter : BaseAdapter() {
        override fun getCount(): Int = visibleGroups.size
        override fun getItem(position: Int): AppWidgetGroup = visibleGroups[position]
        override fun getItemId(position: Int): Long = visibleGroups[position].packageName.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: RowHolder
            val outer: LinearLayout
            if (convertView == null) {
                outer = LinearLayout(this@AppFilterActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                val card = LinearLayout(this@AppFilterActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = MaterialYouTheme.rippleRoundRect(
                        fillColor = colors.surfaceContainerLow,
                        rippleColor = MaterialYouTheme.withAlpha(colors.primary, 0.10f),
                        radiusPx = dp(18),
                        strokeColor = MaterialYouTheme.withAlpha(
                            colors.outlineVariant,
                            if (colors.isNight) 0.4f else 0.55f
                        ),
                        strokeWidthPx = dp(1).coerceAtLeast(1)
                    )
                }

                val iconView = ImageView(this@AppFilterActivity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                card.addView(iconView, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                    marginEnd = dp(12)
                })

                val infoCol = LinearLayout(this@AppFilterActivity).apply {
                    orientation = LinearLayout.VERTICAL
                }
                val titleView = TextView(this@AppFilterActivity).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colors.onSurface)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                infoCol.addView(titleView)

                val badgeRow = LinearLayout(this@AppFilterActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(3), 0, dp(2))
                }
                val countBadge = TextView(this@AppFilterActivity).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTextColor(colors.onPrimaryContainer)
                    background = MaterialYouTheme.roundRect(colors.primaryContainer, dp(8))
                    setPadding(dp(7), dp(1), dp(7), dp(1))
                }
                val sysBadge = TextView(this@AppFilterActivity).apply {
                    text = "系统"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTextColor(colors.onTertiaryContainer)
                    background = MaterialYouTheme.roundRect(colors.tertiaryContainer, dp(8))
                    setPadding(dp(7), dp(1), dp(7), dp(1))
                }
                badgeRow.addView(countBadge)
                badgeRow.addView(sysBadge, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(6)
                })
                infoCol.addView(badgeRow)

                val pkgView = TextView(this@AppFilterActivity).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTextColor(colors.onSurfaceVariant)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                infoCol.addView(pkgView)

                val toggle = MaterialYouTheme.createM3Switch(this@AppFilterActivity, colors)

                card.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                })
                card.addView(toggle)
                outer.addView(card)

                holder = RowHolder(card, iconView, titleView, countBadge, sysBadge, pkgView, toggle)
                outer.tag = holder
            } else {
                outer = convertView as LinearLayout
                holder = outer.tag as RowHolder
            }

            val group = getItem(position)
            holder.iconView.setImageDrawable(group.icon)
            holder.titleView.text = group.label
            holder.countBadge.text = "${group.widgetCount} 个小部件"
            holder.sysBadge.visibility = if (group.isSystem) View.VISIBLE else View.GONE
            holder.pkgView.text = group.packageName

            val isEnabled = !excludedPackages.contains(group.packageName)
            holder.toggle.setOnCheckedChangeListener(null)
            holder.toggle.isChecked = isEnabled
            holder.toggle.setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    excludedPackages.remove(group.packageName)
                } else {
                    excludedPackages.add(group.packageName)
                }
                persistExcluded()
                val total = allGroups.size
                val enabledCount = allGroups.count { !excludedPackages.contains(it.packageName) }
                subtitleView.text = "已启用 $enabledCount / $total 个应用"
                if (filterMode == FilterMode.EXCLUDED && checked) {
                    applyFilters()
                }
            }
            holder.root.setOnClickListener {
                holder.toggle.isChecked = !holder.toggle.isChecked
            }

            return outer
        }
    }

    private fun dp(value: Int): Int = MaterialYouTheme.dp(this, value)
}
