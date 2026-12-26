package com.shelfenhance.coloros.xposed

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.xposed.assistant.CardStorePreviewHook
import com.shelfenhance.coloros.xposed.assistant.GlideIconHook
import com.shelfenhance.coloros.xposed.assistant.LongPressMenuHook
import com.shelfenhance.coloros.xposed.assistant.WidgetHeightHook
import com.shelfenhance.coloros.xposed.symbols.AssistantSymbolResolver
import io.github.libxposed.api.XposedInterface

object AssistantScreenHook {
    private const val TAG = "OplusAssistantWidgets-AS"

    fun install(
        module: XposedInterface,
        cl: ClassLoader,
        processName: String,
        appInfo: ApplicationInfo? = null
    ) {
        module.log(Log.INFO, TAG, "install start in $processName")
        hookApplicationInit(module)
        val symbols = AssistantSymbolResolver.resolve(module, cl, appInfo)
        WidgetHeightHook.install(module, symbols)
        CardStorePreviewHook.install(module, symbols)
        LongPressMenuHook.install(module, symbols)
        GlideIconHook.install(module, cl, symbols)
    }

    private fun hookApplicationInit(module: XposedInterface) {
        try {
            val method = Application::class.java.getDeclaredMethod("onCreate")
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val app = chain.thisObject as? Application
                    if (app != null && app.packageName == ModuleConfig.TARGET_ASSISTANT_PACKAGE) {
                        WidgetHeightStore.init(app)
                        module.log(Log.INFO, TAG, "WidgetHeightStore initialized")
                    }
                    result
                }
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "Application.onCreate hook failed: ${t.message}")
        }
    }
}
