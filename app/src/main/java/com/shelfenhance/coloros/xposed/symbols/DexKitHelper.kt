package com.shelfenhance.coloros.xposed.symbols

import android.util.Log
import io.github.libxposed.api.XposedInterface
import org.luckypray.dexkit.DexKitBridge

/**
 * Lazy loader for DexKit so the native library is only initialized when
 * cached and fast-path structural checks fail after an OTA / OxygenOS update.
 */
object DexKitHelper {
    @Volatile
    private var loadAttempted = false

    @Volatile
    private var loaded = false

    private fun ensureLoaded(module: XposedInterface, tag: String): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            if (loadAttempted) return false
            loadAttempted = true
            return try {
                System.loadLibrary("dexkit")
                loaded = true
                module.log(Log.INFO, tag, "DexKit native library loaded for fallback symbol resolution")
                true
            } catch (t: Throwable) {
                module.log(Log.WARN, tag, "DexKit native library unavailable: ${t.message}")
                false
            }
        }
    }

    fun <T> withBridge(
        module: XposedInterface,
        tag: String,
        apkPath: String?,
        block: (DexKitBridge) -> T
    ): T? {
        if (apkPath.isNullOrBlank()) return null
        if (!ensureLoaded(module, tag)) return null
        return try {
            DexKitBridge.create(apkPath).use(block)
        } catch (t: Throwable) {
            module.log(Log.WARN, tag, "DexKit scan failed for $apkPath: ${t.message}")
            null
        }
    }
}
