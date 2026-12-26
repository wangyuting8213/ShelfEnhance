package com.shelfenhance.coloros.xposed

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.config.RemoteConfigReader

class HookEntry : XposedModule() {
    private companion object {
        const val TAG = "OplusAssistantWidgets"
    }

    @Volatile
    private var processName: String = ""

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        processName = param.processName
        val props = frameworkProperties
        val hasRemote = (props and XposedInterface.PROP_CAP_REMOTE) != 0L
        val hasProtection = (props and XposedInterface.PROP_RT_API_PROTECTION) != 0L
        log(
            Log.INFO,
            TAG,
            "loaded in process=$processName, framework=$frameworkName $frameworkVersion " +
                "(API $apiVersion, remote=$hasRemote, apiProtection=$hasProtection)"
        )
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (!param.isFirstPackage) return

        when (param.packageName) {
            ModuleConfig.TARGET_UMS_PACKAGE -> {
                RemoteConfigReader.init(this)
                log(Log.INFO, TAG, "installing UMS hook in $processName")
                UmsOperationWidgetHook.install(this, param.classLoader, processName, param.applicationInfo)
            }

            ModuleConfig.TARGET_ASSISTANT_PACKAGE -> {
                RemoteConfigReader.init(this)
                log(Log.INFO, TAG, "installing AssistantScreen hook in $processName")
                AssistantScreenHook.install(this, param.classLoader, processName, param.applicationInfo)
            }

            else -> {
                if (apiVersion >= XposedInterface.API_102) {
                    detach()
                }
            }
        }
    }
}
