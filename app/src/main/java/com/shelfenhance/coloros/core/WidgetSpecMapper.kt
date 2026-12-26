package com.shelfenhance.coloros.core

import java.security.MessageDigest
import kotlin.math.ceil

/**
 * Pure Kotlin mapping & stable ID allocation utilities for synthetic OperationWidget configs.
 *
 * IMPORTANT (verified on ColorOS 17 mf0.b.a()):
 * Only size codes 1 (2x2), 2 (4x2), and 3 (4x4) map to fixed grid sizes.
 * Any other value (including 4 and 5) falls through to N_PLUS_FOUR with height = -2.
 */
object WidgetSpecMapper {
    const val SYNTHETIC_TYPE_BASE = 810_000_000
    const val SYNTHETIC_TYPE_SPAN = 89_000_000

    const val SYNTHETIC_GROUP_BASE = 81_000_000
    const val SYNTHETIC_GROUP_SPAN = 8_900_000

    const val SIZE_2X2 = 1
    const val SIZE_4X2 = 2
    const val SIZE_4X4 = 3

    const val RESIZE_NONE = 0
    const val RESIZE_HORIZONTAL = 1
    const val RESIZE_VERTICAL = 2

    private const val CELL_BASE_DP = 30.0
    private const val CELL_STEP_DP = 70.0

    data class WidgetMetrics(
        val minWidthDp: Int,
        val minHeightDp: Int,
        val minResizeWidthDp: Int = 0,
        val minResizeHeightDp: Int = 0,
        val maxResizeWidthDp: Int = 0,
        val maxResizeHeightDp: Int = 0,
        val resizeMode: Int = RESIZE_NONE,
        val targetCellWidth: Int = 0,
        val targetCellHeight: Int = 0
    )

    fun isSyntheticType(type: Int): Boolean {
        return type >= SYNTHETIC_TYPE_BASE && type < SYNTHETIC_TYPE_BASE + SYNTHETIC_TYPE_SPAN
    }

    fun isSyntheticGroup(groupId: Int): Boolean {
        return groupId >= SYNTHETIC_GROUP_BASE && groupId < SYNTHETIC_GROUP_BASE + SYNTHETIC_GROUP_SPAN
    }

    fun isSupportedSize(size: Int): Boolean {
        return size == SIZE_2X2 || size == SIZE_4X2 || size == SIZE_4X4
    }

    fun stableTypeId(
        packageName: String,
        componentName: String,
        size: Int,
        usedTypes: MutableSet<Int>
    ): Int {
        val rawHash = sha256PositiveInt("$packageName/$componentName#$size")
        var offset = rawHash % SYNTHETIC_TYPE_SPAN
        var candidate = SYNTHETIC_TYPE_BASE + offset
        var attempts = 0
        while (!usedTypes.add(candidate) && attempts < SYNTHETIC_TYPE_SPAN) {
            offset = (offset + 1) % SYNTHETIC_TYPE_SPAN
            candidate = SYNTHETIC_TYPE_BASE + offset
            attempts++
        }
        return candidate
    }

    fun stableGroupId(packageName: String): Int {
        val rawHash = sha256PositiveInt("group:$packageName")
        return SYNTHETIC_GROUP_BASE + (rawHash % SYNTHETIC_GROUP_SPAN)
    }

    /**
     * Standard Android AppWidget cell formula: ceil((dp + 30) / 70), clamped to at least 1.
     */
    fun computeCellCount(sizeDp: Int): Int {
        if (sizeDp <= 0) return 1
        return ceil((sizeDp + CELL_BASE_DP) / CELL_STEP_DP).toInt().coerceAtLeast(1)
    }

    fun mapDefaultSize(metrics: WidgetMetrics): Int {
        val cellsW = if (metrics.targetCellWidth > 0) {
            metrics.targetCellWidth
        } else {
            computeCellCount(metrics.minWidthDp)
        }
        val cellsH = if (metrics.targetCellHeight > 0) {
            metrics.targetCellHeight
        } else {
            computeCellCount(metrics.minHeightDp)
        }
        return when {
            cellsH >= 3 -> SIZE_4X4
            cellsW >= 3 -> SIZE_4X2
            else -> SIZE_2X2
        }
    }

    fun computeSizesForWidget(metrics: WidgetMetrics, multiSize: Boolean): List<Int> {
        val defaultSize = mapDefaultSize(metrics)
        if (!multiSize) {
            return listOf(defaultSize)
        }

        val canResizeH = (metrics.resizeMode and RESIZE_HORIZONTAL) != 0
        val canResizeV = (metrics.resizeMode and RESIZE_VERTICAL) != 0

        if (!canResizeH && !canResizeV) {
            return listOf(defaultSize)
        }

        val defaultCellsW = if (metrics.targetCellWidth > 0) {
            metrics.targetCellWidth
        } else {
            computeCellCount(metrics.minWidthDp)
        }
        val defaultCellsH = if (metrics.targetCellHeight > 0) {
            metrics.targetCellHeight
        } else {
            computeCellCount(metrics.minHeightDp)
        }

        val minCellsW = if (canResizeH) {
            if (metrics.minResizeWidthDp > 0) computeCellCount(metrics.minResizeWidthDp) else 1
        } else {
            defaultCellsW
        }
        val maxCellsW = if (canResizeH) {
            if (metrics.maxResizeWidthDp > 0) computeCellCount(metrics.maxResizeWidthDp) else Int.MAX_VALUE
        } else {
            defaultCellsW
        }
        val minCellsH = if (canResizeV) {
            if (metrics.minResizeHeightDp > 0) computeCellCount(metrics.minResizeHeightDp) else 1
        } else {
            defaultCellsH
        }
        val maxCellsH = if (canResizeV) {
            if (metrics.maxResizeHeightDp > 0) computeCellCount(metrics.maxResizeHeightDp) else Int.MAX_VALUE
        } else {
            defaultCellsH
        }

        val result = LinkedHashSet<Int>()
        // Always include the widget's mapped default size first.
        result.add(defaultSize)

        val candidates = listOf(
            Triple(SIZE_2X2, 2, 2),
            Triple(SIZE_4X2, 4, 2),
            Triple(SIZE_4X4, 4, 4)
        )
        for ((code, w, h) in candidates) {
            val wOk = if (canResizeH) w in minCellsW..maxCellsW else mapWidthBucket(defaultCellsW) == w
            val hOk = if (canResizeV) h in minCellsH..maxCellsH else mapHeightBucket(defaultCellsH) == h
            if (wOk && hOk) {
                result.add(code)
            }
        }
        return result.sorted()
    }

    private fun mapWidthBucket(cellsW: Int): Int {
        return if (cellsW >= 3) 4 else 2
    }

    private fun mapHeightBucket(cellsH: Int): Int {
        return if (cellsH >= 3) 4 else 2
    }

    fun sizeLabel(size: Int): String {
        return when (size) {
            SIZE_2X2 -> "2×2"
            SIZE_4X2 -> "4×2"
            SIZE_4X4 -> "4×4"
            else -> "4×2"
        }
    }

    fun formatWidgetName(baseLabel: String, size: Int, showSizeSuffix: Boolean): String {
        val clean = baseLabel.trim().ifEmpty { "小部件" }
        return if (showSizeSuffix) {
            "$clean (${sizeLabel(size)})"
        } else {
            clean
        }
    }

    data class AndroidResourceRef(
        val packageName: String,
        val resId: Int?,
        val resType: String? = null,
        val resName: String? = null
    )

    data class WidgetFingerprintEntry(
        val type: Int,
        val groupId: Int,
        val groupIcon: String,
        val name: String,
        val desc: String,
        val preview: String,
        val size: Int,
        val packageName: String,
        val componentName: String,
        val minWidth: Int,
        val minHeight: Int,
        val resizable: Boolean,
        val cardCfgType: Int
    )

    fun computeFingerprint(entries: List<WidgetFingerprintEntry>): String {
        val sb = StringBuilder(entries.size * 80)
        for (entry in entries) {
            sb.append(entry.type).append('|')
                .append(entry.groupId).append('|')
                .append(entry.groupIcon).append('|')
                .append(entry.name).append('|')
                .append(entry.desc).append('|')
                .append(entry.preview).append('|')
                .append(entry.size).append('|')
                .append(entry.packageName).append('|')
                .append(entry.componentName).append('|')
                .append(entry.minWidth).append('|')
                .append(entry.minHeight).append('|')
                .append(if (entry.resizable) '1' else '0').append('|')
                .append(entry.cardCfgType).append(';')
        }
        return sb.toString()
    }

    private const val ANDROID_RESOURCE_PREFIX = "android.resource://"

    fun parseAndroidResourceUrl(url: String): AndroidResourceRef? {
        if (!url.startsWith(ANDROID_RESOURCE_PREFIX)) return null
        var rest = url.substring(ANDROID_RESOURCE_PREFIX.length)
        val qIdx = rest.indexOf('?')
        if (qIdx >= 0) rest = rest.substring(0, qIdx)
        val hIdx = rest.indexOf('#')
        if (hIdx >= 0) rest = rest.substring(0, hIdx)
        val slashIdx = rest.indexOf('/')
        if (slashIdx <= 0) return null
        val pkg = rest.substring(0, slashIdx)
        val path = rest.substring(slashIdx + 1).trim('/')
        if (pkg.isEmpty() || path.isEmpty()) return null
        val secondSlash = path.indexOf('/')
        return if (secondSlash < 0) {
            val resId = path.toIntOrNull() ?: return null
            if (resId < 0) return null
            AndroidResourceRef(packageName = pkg, resId = resId)
        } else {
            val type = path.substring(0, secondSlash)
            val name = path.substring(secondSlash + 1)
            if (type.isEmpty() || name.isEmpty() || name.indexOf('/') >= 0) return null
            AndroidResourceRef(packageName = pkg, resId = null, resType = type, resName = name)
        }
    }

    private fun sha256PositiveInt(input: String): Int {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        val value = ((digest[0].toInt() and 0x7F) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        return value
    }
}
