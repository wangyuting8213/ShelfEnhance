package io.github.oplusassistantwidgets.config

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.CopyOnWriteArrayList

object ModuleConfig {
    const val MODULE_PACKAGE = "io.github.oplusassistantwidgets"
    const val TARGET_UMS_PACKAGE = "com.oplus.pantanal.ums"
    const val TARGET_ASSISTANT_PACKAGE = "com.coloros.assistantscreen"
    val REQUIRED_SCOPES = listOf(TARGET_UMS_PACKAGE, TARGET_ASSISTANT_PACKAGE)

    const val PREFS_NAME = "module_prefs"
    const val ACTION_RELOAD_WIDGETS = "io.github.oplusassistantwidgets.ACTION_RELOAD_WIDGETS"
    const val EXTRA_RECONFIGURE = "xposed_reconfigure"

    const val KEY_ENABLED = "enabled"
    const val KEY_MULTI_SIZE = "multi_size"
    const val KEY_INCLUDE_SYSTEM = "include_system"
    const val KEY_INCLUDE_HIDDEN = "include_hidden"
    const val KEY_SHOW_SIZE_SUFFIX = "show_size_suffix"
    const val KEY_EXCLUDED_PACKAGES = "excluded_packages"

    const val DEFAULT_ENABLED = true
    const val DEFAULT_MULTI_SIZE = true
    const val DEFAULT_INCLUDE_SYSTEM = true
    const val DEFAULT_INCLUDE_HIDDEN = false
    const val DEFAULT_SHOW_SIZE_SUFFIX = true
}

data class ModuleSettings(
    val enabled: Boolean = ModuleConfig.DEFAULT_ENABLED,
    val multiSize: Boolean = ModuleConfig.DEFAULT_MULTI_SIZE,
    val includeSystem: Boolean = ModuleConfig.DEFAULT_INCLUDE_SYSTEM,
    val includeHidden: Boolean = ModuleConfig.DEFAULT_INCLUDE_HIDDEN,
    val showSizeSuffix: Boolean = ModuleConfig.DEFAULT_SHOW_SIZE_SUFFIX,
    val excludedPackages: Set<String> = emptySet()
)

object RemoteConfigReader {
    private const val TAG = "OplusAssistantWidgets-Cfg"

    // RemotePreferences keeps listeners in a WeakHashMap, so we retain strong references here.
    private val strongListeners = CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    fun init(module: XposedInterface) {
        if (remotePrefs != null) return
        synchronized(this) {
            if (remotePrefs != null) return
            val obtained = try {
                if ((module.frameworkProperties and XposedInterface.PROP_CAP_REMOTE) == 0L) {
                    module.log(Log.WARN, TAG, "framework lacks PROP_CAP_REMOTE, using defaults")
                    return
                }
                module.getRemotePreferences(ModuleConfig.PREFS_NAME)
            } catch (t: Throwable) {
                module.log(Log.WARN, TAG, "getRemotePreferences failed: ${t.message}")
                null
            }
            if (obtained != null) {
                remotePrefs = obtained
                for (listener in strongListeners) {
                    try {
                        obtained.registerOnSharedPreferenceChangeListener(listener)
                    } catch (_: Throwable) {
                    }
                }
                module.log(Log.INFO, TAG, "RemotePreferences initialized (${ModuleConfig.PREFS_NAME})")
            }
        }
    }

    fun read(): ModuleSettings {
        val sp = remotePrefs ?: return ModuleSettings()
        return try {
            ModuleSettings(
                enabled = sp.getBoolean(ModuleConfig.KEY_ENABLED, ModuleConfig.DEFAULT_ENABLED),
                multiSize = sp.getBoolean(ModuleConfig.KEY_MULTI_SIZE, ModuleConfig.DEFAULT_MULTI_SIZE),
                includeSystem = sp.getBoolean(ModuleConfig.KEY_INCLUDE_SYSTEM, ModuleConfig.DEFAULT_INCLUDE_SYSTEM),
                includeHidden = sp.getBoolean(ModuleConfig.KEY_INCLUDE_HIDDEN, ModuleConfig.DEFAULT_INCLUDE_HIDDEN),
                showSizeSuffix = sp.getBoolean(ModuleConfig.KEY_SHOW_SIZE_SUFFIX, ModuleConfig.DEFAULT_SHOW_SIZE_SUFFIX),
                excludedPackages = sp.getStringSet(ModuleConfig.KEY_EXCLUDED_PACKAGES, emptySet())
                    ?.toSet()
                    ?: emptySet()
            )
        } catch (_: Throwable) {
            ModuleSettings()
        }
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        if (strongListeners.addIfAbsent(listener)) {
            val sp = remotePrefs
            if (sp != null) {
                try {
                    sp.registerOnSharedPreferenceChangeListener(listener)
                } catch (_: Throwable) {
                }
            }
        }
    }
}
