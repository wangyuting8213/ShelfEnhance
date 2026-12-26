package com.shelfenhance.coloros.core

/**
 * Pure Kotlin codec for version-keyed Xposed symbol cache files.
 *
 * Format: UTF-8 line-oriented key=value pairs with backslash escaping for
 * `\`, `\n`, `\r`, and `=`. The reserved `_fingerprint` entry binds the cache
 * to a specific target APK size, modification time, and resolver schema version.
 */
object SymbolCacheCodec {
    const val SCHEMA_VERSION = 1
    const val FINGERPRINT_KEY = "_fingerprint"

    fun buildApkFingerprint(
        apkSizeBytes: Long,
        apkLastModifiedMs: Long,
        schemaVersion: Int = SCHEMA_VERSION
    ): String {
        val safeSize = apkSizeBytes.coerceAtLeast(0L)
        val safeModified = apkLastModifiedMs.coerceAtLeast(0L)
        val safeSchema = schemaVersion.coerceAtLeast(1)
        return "v$safeSchema:$safeSize:$safeModified"
    }

    fun encode(fingerprint: String, symbols: Map<String, String>): String {
        val sb = StringBuilder()
        sb.append(FINGERPRINT_KEY).append('=').append(escape(fingerprint)).append('\n')
        symbols.entries
            .filter { (key, _) -> key.isNotBlank() && key != FINGERPRINT_KEY }
            .sortedBy { it.key }
            .forEach { (key, value) ->
                sb.append(escape(key))
                    .append('=')
                    .append(escape(value))
                    .append('\n')
            }
        return sb.toString()
    }

    fun decodeIfMatching(raw: String, expectedFingerprint: String): Map<String, String>? {
        if (expectedFingerprint.isBlank() || raw.isBlank()) return null

        val parsed = LinkedHashMap<String, String>()
        var foundFingerprint: String? = null

        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank() || line.startsWith('#')) continue

            val eqIdx = findUnescapedEquals(line)
            if (eqIdx <= 0) return null

            val key = unescape(line.substring(0, eqIdx)) ?: return null
            val value = unescape(line.substring(eqIdx + 1)) ?: return null
            if (key.isBlank()) return null

            if (key == FINGERPRINT_KEY) {
                foundFingerprint = value
            } else {
                parsed[key] = value
            }
        }

        if (foundFingerprint != expectedFingerprint) return null
        return parsed
    }

    private fun findUnescapedEquals(line: String): Int {
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == '=') {
                return i
            }
        }
        return -1
    }

    private fun escape(input: String): String {
        val sb = StringBuilder(input.length + 8)
        for (c in input) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '=' -> sb.append("\\=")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun unescape(input: String): String? {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '\\') {
                if (i + 1 >= input.length) return null
                when (val next = input[i + 1]) {
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    '=' -> sb.append('=')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
