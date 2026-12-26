package com.shelfenhance.coloros.xposed.symbols

import android.content.pm.ApplicationInfo
import com.shelfenhance.coloros.core.SymbolCacheCodec
import java.io.File

/**
 * Persists resolved obfuscated symbols under the target app's `no_backup/` directory,
 * keyed by the target APK's size, last-modified timestamp, and resolver schema version.
 */
class TargetSymbolCache(
    private val scopeKey: String,
    private val appInfo: ApplicationInfo?
) {
    val apkPath: String?
        get() = appInfo?.sourceDir?.takeIf { it.isNotBlank() }

    val fingerprint: String? by lazy {
        val path = apkPath ?: return@lazy null
        try {
            val apk = File(path)
            if (!apk.isFile) return@lazy null
            SymbolCacheCodec.buildApkFingerprint(
                apkSizeBytes = apk.length(),
                apkLastModifiedMs = apk.lastModified(),
                schemaVersion = SymbolCacheCodec.SCHEMA_VERSION
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun cacheFile(): File? {
        val dataDir = appInfo?.dataDir?.takeIf { it.isNotBlank() } ?: return null
        return File(File(dataDir, "no_backup"), "shelfenhance_symbols_$scopeKey.cache")
    }

    fun load(): Map<String, String> {
        val expectedFp = fingerprint ?: return emptyMap()
        val file = cacheFile() ?: return emptyMap()
        if (!file.isFile) return emptyMap()
        return try {
            val raw = file.readText(Charsets.UTF_8)
            SymbolCacheCodec.decodeIfMatching(raw, expectedFp) ?: emptyMap()
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun save(symbols: Map<String, String>) {
        if (symbols.isEmpty()) return
        val fp = fingerprint ?: return
        val file = cacheFile() ?: return
        try {
            file.parentFile?.mkdirs()
            val encoded = SymbolCacheCodec.encode(fp, symbols)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(encoded, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }
}
