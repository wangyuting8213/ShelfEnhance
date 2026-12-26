package com.shelfenhance.coloros.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.shelfenhance.coloros.App
import com.shelfenhance.coloros.R
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.core.WidgetFilterPolicy
import com.shelfenhance.coloros.ui.theme.ShelfEnhanceTheme
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), App.ServiceStateListener {
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "WidgetCounterLoader").apply { isDaemon = true }
    }

    private var xposedService: XposedService? = null
    private var prefs: SharedPreferences? = null
    private var scannedProviders: List<WidgetFilterPolicy.ProviderDescriptor> = emptyList()
    private var scanFinished: Boolean = false
    private var appVersionName: String = ""

    private var uiState by mutableStateOf(MainUiState())
    private var pendingSnackbar: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appVersionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName?.takeIf { it.isNotBlank() } ?: "1.2.0"
        } catch (_: Throwable) {
            "1.2.0"
        }
        prefs = PrefsBridge.resolveModulePrefs(this, App.mService)
        val initialDynamic = UiPrefs.isDynamicColorEnabled(this)
        uiState = uiState.copy(
            versionName = appVersionName,
            dynamicColor = initialDynamic,
            settings = readSettings(),
            serviceStatus = buildServiceStatus(App.mService)
        )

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

            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            pendingSnackbar = { message ->
                scope.launch { snackbarHostState.showSnackbar(message) }
            }

            ShelfEnhanceTheme(dynamicColor = uiState.dynamicColor, darkTheme = isDark) {
                MainScreen(
                    state = uiState,
                    onDynamicColorChange = { enabled ->
                        UiPrefs.setDynamicColorEnabled(this, enabled)
                        uiState = uiState.copy(dynamicColor = enabled)
                    },
                    onSettingChange = { key, value ->
                        prefs?.edit()?.putBoolean(key, value)?.apply()
                        refreshUiSnapshot(xposedService ?: App.mService)
                    },
                    onOpenAppFilter = {
                        startActivity(Intent(this, AppFilterActivity::class.java))
                    },
                    onRefreshWidgets = {
                        val intent = Intent(ModuleConfig.ACTION_RELOAD_WIDGETS).apply {
                            setPackage(ModuleConfig.TARGET_UMS_PACKAGE)
                        }
                        sendBroadcast(intent)
                    },
                    onRequestMissingScopes = { missing ->
                        val service = xposedService ?: App.mService ?: return@MainScreen
                        requestMissingScopes(service, missing)
                    },
                    snackbarHostState = snackbarHostState
                )
            }
        }

        scanProvidersAsync()
    }

    override fun onStart() {
        super.onStart()
        App.addServiceStateListener(this, true)
    }

    override fun onResume() {
        super.onResume()
        prefs = PrefsBridge.resolveModulePrefs(this, xposedService ?: App.mService)
        refreshUiSnapshot(xposedService ?: App.mService)
    }

    override fun onStop() {
        App.removeServiceStateListener(this)
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        pendingSnackbar = null
        ioExecutor.shutdownNow()
    }

    override fun onServiceStateChanged(service: XposedService?) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            xposedService = service
            prefs = PrefsBridge.resolveModulePrefs(this, service)
            refreshUiSnapshot(service)
        }
    }

    private fun refreshUiSnapshot(service: XposedService?) {
        val currentSettings = readSettings()
        val excluded = prefs?.getStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, emptySet()) ?: emptySet()
        val summary = WidgetFilterPolicy.summarize(
            providers = scannedProviders,
            includeSystem = currentSettings.includeSystem,
            includeHidden = currentSettings.includeHidden,
            excludedPackages = excluded
        )
        uiState = uiState.copy(
            versionName = appVersionName,
            dynamicColor = UiPrefs.isDynamicColorEnabled(this),
            serviceStatus = buildServiceStatus(service),
            settings = currentSettings,
            scanFinished = scanFinished,
            enabledApps = summary.enabledAppCount,
            totalApps = summary.totalAppCount,
            totalWidgets = summary.totalWidgetCount
        )
    }

    private fun readSettings(): ModuleSettingsUiState {
        val sp = prefs ?: return ModuleSettingsUiState()
        return ModuleSettingsUiState(
            enabled = sp.getBoolean(ModuleConfig.KEY_ENABLED, ModuleConfig.DEFAULT_ENABLED),
            multiSize = sp.getBoolean(ModuleConfig.KEY_MULTI_SIZE, ModuleConfig.DEFAULT_MULTI_SIZE),
            includeSystem = sp.getBoolean(ModuleConfig.KEY_INCLUDE_SYSTEM, ModuleConfig.DEFAULT_INCLUDE_SYSTEM),
            includeHidden = sp.getBoolean(ModuleConfig.KEY_INCLUDE_HIDDEN, ModuleConfig.DEFAULT_INCLUDE_HIDDEN),
            showSizeSuffix = sp.getBoolean(ModuleConfig.KEY_SHOW_SIZE_SUFFIX, ModuleConfig.DEFAULT_SHOW_SIZE_SUFFIX)
        )
    }

    private fun buildServiceStatus(service: XposedService?): ServiceStatusUiState {
        if (service == null) return ServiceStatusUiState(active = false)
        return try {
            val fwLabel = "${service.frameworkName} ${service.frameworkVersion} · API ${service.apiVersion}"
            val scope = service.scope
            val missing = ModuleConfig.REQUIRED_SCOPES.filterNot { scope.contains(it) }
            ServiceStatusUiState(
                active = true,
                frameworkLabel = fwLabel,
                missingScopes = missing
            )
        } catch (t: Throwable) {
            ServiceStatusUiState(
                active = true,
                frameworkLabel = "LSPosed · API 102",
                errorMessage = t.message ?: getString(R.string.status_error_fallback)
            )
        }
    }

    private fun requestMissingScopes(service: XposedService, missing: List<String>) {
        uiState = uiState.copy(
            serviceStatus = uiState.serviceStatus.copy(requestingScope = true)
        )
        try {
            service.requestScope(missing, object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        uiState = uiState.copy(serviceStatus = buildServiceStatus(xposedService))
                        val sep = getString(R.string.list_separator)
                        pendingSnackbar?.invoke(
                            getString(R.string.snackbar_scope_approved, approved.joinToString(sep))
                        )
                    }
                }

                override fun onScopeRequestFailed(message: String) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        uiState = uiState.copy(serviceStatus = buildServiceStatus(xposedService))
                        pendingSnackbar?.invoke(getString(R.string.snackbar_scope_failed, message))
                    }
                }
            })
        } catch (t: Throwable) {
            uiState = uiState.copy(serviceStatus = buildServiceStatus(xposedService))
            pendingSnackbar?.invoke(getString(R.string.snackbar_scope_exception, t.message.orEmpty()))
        }
    }

    private fun scanProvidersAsync() {
        ioExecutor.execute {
            val awm = AppWidgetManager.getInstance(this)
            val pm = packageManager
            val providers = try {
                awm?.getInstalledProvidersForProfile(Process.myUserHandle()) ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }

            val isSystemCache = HashMap<String, Boolean>()
            val descriptors = ArrayList<WidgetFilterPolicy.ProviderDescriptor>(providers.size)
            for (info in providers) {
                val pkg = info.provider?.packageName ?: continue
                if (WidgetFilterPolicy.isInternalPackage(pkg)) {
                    continue
                }
                val isHidden = (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0
                val isSystem = isSystemCache.getOrPut(pkg) {
                    try {
                        val appInfo = pm.getApplicationInfo(pkg, 0)
                        (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    } catch (_: Throwable) {
                        false
                    }
                }
                descriptors.add(
                    WidgetFilterPolicy.ProviderDescriptor(
                        packageName = pkg,
                        isSystem = isSystem,
                        isHidden = isHidden
                    )
                )
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                scannedProviders = descriptors
                scanFinished = true
                refreshUiSnapshot(xposedService ?: App.mService)
            }
        }
    }
}
