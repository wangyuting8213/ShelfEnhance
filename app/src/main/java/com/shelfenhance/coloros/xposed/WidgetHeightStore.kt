package com.shelfenhance.coloros.xposed

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import com.shelfenhance.coloros.core.WidgetHeightMath
import java.util.concurrent.ConcurrentHashMap

object WidgetHeightStore {
    private const val PREFS_NAME = "oplus_native_widget_heights"
    private const val KEY_PREFIX = "w_"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var appContext: Context? = null

    private val heightCacheDp = ConcurrentHashMap<Int, Int>()
    private val defaultHeightCachePx = ConcurrentHashMap<Int, Int>()

    fun init(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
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
        val clamped = WidgetHeightMath.clampHeightDp(heightDp)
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
        val ctxDensity = try {
            appContext?.resources?.displayMetrics?.density ?: 0f
        } catch (_: Throwable) {
            0f
        }
        if (ctxDensity > 0f) return ctxDensity
        return Resources.getSystem().displayMetrics.density.coerceAtLeast(1f)
    }

    fun dpToPx(dp: Int): Int {
        return WidgetHeightMath.dpToPx(dp, currentDensity())
    }

    fun pxToDp(px: Int): Int {
        return WidgetHeightMath.pxToDp(px, currentDensity())
    }
}
