package com.shelfenhance.coloros.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shelfenhance.coloros.App
import com.shelfenhance.coloros.R
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.core.WidgetFilterPolicy
import com.shelfenhance.coloros.ui.components.SegmentedRowSurface
import com.shelfenhance.coloros.ui.theme.ShelfEnhanceTheme
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

private enum class AppFilterMode(@StringRes val labelRes: Int) {
    ALL(R.string.filter_mode_all),
    USER(R.string.filter_mode_user),
    SYSTEM(R.string.filter_mode_system),
    EXCLUDED(R.string.filter_mode_excluded)
}

private data class AppWidgetGroupUi(
    val packageName: String,
    val label: String,
    val normalWidgetCount: Int,
    val hiddenWidgetCount: Int,
    val isSystem: Boolean,
    val icon: ImageBitmap?
) {
    fun effectiveWidgetCount(includeHidden: Boolean): Int {
        return normalWidgetCount + if (includeHidden) hiddenWidgetCount else 0
    }
}

class AppFilterActivity : ComponentActivity(), App.ServiceStateListener {
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AppFilterLoader").apply { isDaemon = true }
    }

    private var prefs: SharedPreferences? = null
    private var dynamicColor by mutableStateOf(true)
    private var loaded by mutableStateOf(false)
    private var allGroups by mutableStateOf<List<AppWidgetGroupUi>>(emptyList())
    private var excludedPackages by mutableStateOf<Set<String>>(emptySet())
    private var includeSystem by mutableStateOf(ModuleConfig.DEFAULT_INCLUDE_SYSTEM)
    private var includeHidden by mutableStateOf(ModuleConfig.DEFAULT_INCLUDE_HIDDEN)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        dynamicColor = UiPrefs.isDynamicColorEnabled(this)
        prefs = PrefsBridge.resolveModulePrefs(this, App.mService)
        syncPrefsState()

        setContent {
            val isDark = isSystemInDarkTheme()
            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
            }

            ShelfEnhanceTheme(dynamicColor = dynamicColor, darkTheme = isDark) {
                AppFilterScreen(
                    loaded = loaded,
                    groups = allGroups,
                    excluded = excludedPackages,
                    includeSystem = includeSystem,
                    includeHidden = includeHidden,
                    onBack = { finish() },
                    onTogglePackage = { pkg, enabled ->
                        val next = excludedPackages.toMutableSet()
                        if (enabled) next.remove(pkg) else next.add(pkg)
                        excludedPackages = next
                        persistExcluded(next)
                    },
                    onBatchSet = { targetPkgs, enabled ->
                        val next = excludedPackages.toMutableSet()
                        if (enabled) next.removeAll(targetPkgs) else next.addAll(targetPkgs)
                        excludedPackages = next
                        persistExcluded(next)
                    }
                )
            }
        }

        loadWidgetAppsAsync()
    }

    override fun onStart() {
        super.onStart()
        App.addServiceStateListener(this, true)
    }

    override fun onResume() {
        super.onResume()
        dynamicColor = UiPrefs.isDynamicColorEnabled(this)
        prefs = PrefsBridge.resolveModulePrefs(this, App.mService)
        syncPrefsState()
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
            syncPrefsState()
        }
    }

    private fun syncPrefsState() {
        val sp = prefs
        excludedPackages = sp?.getStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet()
        includeSystem = sp?.getBoolean(ModuleConfig.KEY_INCLUDE_SYSTEM, ModuleConfig.DEFAULT_INCLUDE_SYSTEM)
            ?: ModuleConfig.DEFAULT_INCLUDE_SYSTEM
        includeHidden = sp?.getBoolean(ModuleConfig.KEY_INCLUDE_HIDDEN, ModuleConfig.DEFAULT_INCLUDE_HIDDEN)
            ?: ModuleConfig.DEFAULT_INCLUDE_HIDDEN
    }

    private fun persistExcluded(set: Set<String>) {
        prefs?.edit()?.putStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, HashSet(set))?.apply()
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

            val allPackages = LinkedHashSet<String>()
            val normalCounts = HashMap<String, Int>()
            val hiddenCounts = HashMap<String, Int>()
            for (info in providers) {
                val pkg = info.provider?.packageName ?: continue
                if (WidgetFilterPolicy.isInternalPackage(pkg)) {
                    continue
                }
                allPackages.add(pkg)
                val isHidden = (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0
                if (isHidden) {
                    hiddenCounts[pkg] = (hiddenCounts[pkg] ?: 0) + 1
                } else {
                    normalCounts[pkg] = (normalCounts[pkg] ?: 0) + 1
                }
            }

            val iconSizePx = (44f * resources.displayMetrics.density).toInt().coerceAtLeast(48)
            val groups = allPackages.map { pkg ->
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
                    drawableToBitmap(pm.getApplicationIcon(pkg), iconSizePx)
                } catch (_: Throwable) {
                    null
                }
                val isSystem = appInfo != null && (
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    )
                AppWidgetGroupUi(
                    packageName = pkg,
                    label = label,
                    normalWidgetCount = normalCounts[pkg] ?: 0,
                    hiddenWidgetCount = hiddenCounts[pkg] ?: 0,
                    isSystem = isSystem,
                    icon = icon
                )
            }.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allGroups = groups
                loaded = true
            }
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): ImageBitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppFilterScreen(
    loaded: Boolean,
    groups: List<AppWidgetGroupUi>,
    excluded: Set<String>,
    includeSystem: Boolean,
    includeHidden: Boolean,
    onBack: () -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onBatchSet: (Set<String>, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf(AppFilterMode.ALL) }

    val eligibleGroups = remember(groups, includeSystem, includeHidden) {
        groups.filter { group ->
            WidgetFilterPolicy.isEligible(
                packageName = group.packageName,
                isSystem = group.isSystem,
                isHidden = false,
                includeSystem = includeSystem,
                includeHidden = true
            ) && group.effectiveWidgetCount(includeHidden) > 0
        }
    }
    val enabledTotal = eligibleGroups.count { !excluded.contains(it.packageName) }
    val visible = remember(eligibleGroups, excluded, searchQuery, filterMode) {
        val q = searchQuery.trim().lowercase()
        eligibleGroups.filter { group ->
            val modeOk = when (filterMode) {
                AppFilterMode.ALL -> true
                AppFilterMode.USER -> !group.isSystem
                AppFilterMode.SYSTEM -> group.isSystem
                AppFilterMode.EXCLUDED -> excluded.contains(group.packageName)
            }
            val queryOk = q.isEmpty() ||
                group.label.lowercase().contains(q) ||
                group.packageName.lowercase().contains(q)
            modeOk && queryOk
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                navigationIcon = {
                    Surface(
                        modifier = Modifier
                            .padding(start = 8.dp, end = 4.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBack),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.cd_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                title = {
                    Column(modifier = Modifier.padding(start = 6.dp)) {
                        Text(
                            text = stringResource(R.string.filter_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (loaded) {
                                stringResource(R.string.filter_subtitle_loaded, enabledTotal, eligibleGroups.size)
                            } else {
                                stringResource(R.string.filter_scanning)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            // Pill Search Bar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .defaultMinSize(minHeight = 50.dp),
                shape = RoundedCornerShape(25.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.filter_search_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { searchQuery = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_close),
                                contentDescription = stringResource(R.string.cd_clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppFilterMode.values().forEach { mode ->
                    val selected = mode == filterMode
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { filterMode = mode },
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ) {
                        Text(
                            text = stringResource(mode.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Batch Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.filter_hint_enabled_means_visible),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = visible.isNotEmpty()) {
                            val target = visible.map { it.packageName }.toSet()
                            onBatchSet(target, true)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.snackbar_batch_enabled, target.size)
                                )
                            }
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.filter_batch_enable_all),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = visible.isNotEmpty()) {
                            val target = visible.map { it.packageName }.toSet()
                            onBatchSet(target, false)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.snackbar_batch_disabled, target.size)
                                )
                            }
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = stringResource(R.string.filter_batch_disable_all),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            when {
                !loaded -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.filter_scanning),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                visible.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyTextRes = when {
                            filterMode == AppFilterMode.SYSTEM && !includeSystem ->
                                R.string.filter_empty_system_disabled
                            eligibleGroups.isEmpty() -> R.string.filter_empty_no_apps
                            else -> R.string.filter_empty_no_match
                        }
                        Text(
                            text = stringResource(emptyTextRes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = navBottom + 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(
                            items = visible,
                            key = { _, item -> item.packageName }
                        ) { index, group ->
                            val isEnabled = !excluded.contains(group.packageName)
                            SegmentedRowSurface(
                                index = index,
                                count = visible.size,
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                onClick = { onTogglePackage(group.packageName, !isEnabled) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 72.dp)
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (group.icon != null) {
                                        Image(
                                            bitmap = group.icon,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_apps),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = group.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.filter_widget_count_badge,
                                                        group.effectiveWidgetCount(includeHidden)
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                                                )
                                            }
                                            if (group.isSystem) {
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.filter_system_badge),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = group.packageName,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Switch(
                                        checked = isEnabled,
                                        onCheckedChange = { onTogglePackage(group.packageName, it) },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            uncheckedBorderColor = MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
