package io.github.oplusassistantwidgets.xposed

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

object WidgetHeightStore {
    private const val PREFS_NAME = "oplus_native_widget_heights"
    private const val KEY_PREFIX = "w_"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var density: Float = 0f

    private val heightCacheDp = ConcurrentHashMap<Int, Int>()
    private val defaultHeightCachePx = ConcurrentHashMap<Int, Int>()

    fun init(context: Context) {
        val appCtx = context.applicationContext ?: context
        density = appCtx.resources.displayMetrics.density
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            for ((key, value) in sp.all) {
                if (key.startsWith(KEY_PREFIX) && value is Int && value > 0) {
                    val id = key.removePrefix(KEY_PREFIX).toIntOrNull() ?: continue
                    heightCacheDp[id] = value
                }
            }
        }
    }

    fun getHeightDp(appWidgetId: Int): Int? {
        if (appWidgetId <= 0) return null
        return heightCacheDp[appWidgetId]
    }

    fun setHeightDp(appWidgetId: Int, heightDp: Int) {
        if (appWidgetId <= 0) return
        val clamped = heightDp.coerceIn(80, 640)
        heightCacheDp[appWidgetId] = clamped
        prefs?.edit()?.putInt("$KEY_PREFIX$appWidgetId", clamped)?.apply()
    }

    fun clearHeight(appWidgetId: Int) {
        if (appWidgetId <= 0) return
        heightCacheDp.remove(appWidgetId)
        defaultHeightCachePx.remove(appWidgetId)
        prefs?.edit()?.remove("$KEY_PREFIX$appWidgetId")?.apply()
    }

    fun recordDefaultHeightPx(appWidgetId: Int, heightPx: Int) {
        if (appWidgetId <= 0 || heightPx <= 0) return
        defaultHeightCachePx.putIfAbsent(appWidgetId, heightPx)
    }

    fun getDefaultHeightPx(appWidgetId: Int): Int? {
        if (appWidgetId <= 0) return null
        return defaultHeightCachePx[appWidgetId]
    }

    fun currentDensity(): Float {
        val d = density
        return if (d > 0f) d else Resources.getSystem().displayMetrics.density.coerceAtLeast(1f)
    }

    fun dpToPx(dp: Int): Int {
        return (dp * currentDensity()).roundToInt().coerceAtLeast(1)
    }

    fun pxToDp(px: Int): Int {
        if (px <= 0) return 0
        return (px / currentDensity()).roundToInt().coerceAtLeast(1)
    }
}
