package com.shelfenhance.coloros.core

import kotlin.math.roundToInt

/**
 * Pure Kotlin height clamping and density conversion utilities for custom widget heights.
 */
object WidgetHeightMath {
    const val MIN_HEIGHT_DP = 80
    const val MAX_HEIGHT_DP = 640

    fun clampHeightDp(heightDp: Int): Int {
        return heightDp.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
    }

    fun dpToPx(dp: Int, density: Float): Int {
        val safeDensity = if (density > 0f) density else 1f
        return (dp * safeDensity).roundToInt().coerceAtLeast(1)
    }

    fun pxToDp(px: Int, density: Float): Int {
        if (px <= 0) return 0
        val safeDensity = if (density > 0f) density else 1f
        return (px / safeDensity).roundToInt().coerceAtLeast(1)
    }
}
