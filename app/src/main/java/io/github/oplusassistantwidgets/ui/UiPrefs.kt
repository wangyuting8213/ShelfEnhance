package io.github.oplusassistantwidgets.ui

import android.content.Context
import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import io.github.oplusassistantwidgets.config.ModuleConfig

object UiPrefs {
    private const val PREFS_NAME = "ui_prefs"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"

    fun isDynamicColorEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DYNAMIC_COLOR, true)
    }

    fun setDynamicColorEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DYNAMIC_COLOR, enabled)
            .apply()
    }
}

object PrefsBridge {
    fun resolveModulePrefs(context: Context, service: XposedService?): SharedPreferences {
        if (service != null) {
            val hasRemote = try {
                (service.frameworkProperties and XposedService.PROP_CAP_REMOTE) != 0L
            } catch (_: Throwable) {
                false
            }
            if (hasRemote) {
                try {
                    return service.getRemotePreferences(ModuleConfig.PREFS_NAME)
                } catch (_: Throwable) {
                }
            }
        }
        return context.getSharedPreferences(ModuleConfig.PREFS_NAME, Context.MODE_PRIVATE)
    }
}
