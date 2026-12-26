package com.shelfenhance.coloros.xposed.assistant

import android.app.AlertDialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.shelfenhance.coloros.config.RemoteConfigReader
import com.shelfenhance.coloros.core.WidgetHeightMath
import com.shelfenhance.coloros.xposed.WidgetHeightStore
import com.shelfenhance.coloros.xposed.symbols.AssistantResolvedSymbols
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

/**
 * Handles custom widget height persistence, cleanup on deletion, measure/height overrides,
 * and the interactive height-adjustment dialog.
 */
internal object WidgetHeightHook {
    private const val TAG = "ShelfEnhance-Height"

    private const val MIN_HEIGHT_DP = WidgetHeightMath.MIN_HEIGHT_DP
    private const val MAX_HEIGHT_DP = WidgetHeightMath.MAX_HEIGHT_DP
    private const val STEP_HEIGHT_DP = 10
    private val HEIGHT_PRESETS_DP = intArrayOf(120, 180, 260, 360, 460)

    private val hostViewHeightFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val hostViewHeightFieldMissing = ConcurrentHashMap.newKeySet<Class<*>>()
    private val hostViewWidthFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val hostViewWidthFieldMissing = ConcurrentHashMap.newKeySet<Class<*>>()

    fun install(module: XposedInterface, symbols: AssistantResolvedSymbols) {
        hookDeleteWidgetId(module, symbols.operationWidgetHostClass)
        hookCardInfoHeight(module, symbols.cardInfoClass)
        hookHostViewMeasure(module, symbols.hostViewClass)
    }

    private fun hookDeleteWidgetId(module: XposedInterface, hostClass: Class<*>?) {
        val hooked = if (hostClass != null) {
            try {
                val method = hostClass.getDeclaredMethod("deleteAppWidgetId", Int::class.javaPrimitiveType)
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        val widgetId = chain.getArg(0) as? Int
                        if (widgetId != null) {
                            WidgetHeightStore.clearHeight(widgetId)
                        }
                        result
                    }
                module.log(Log.INFO, TAG, "hooked ${hostClass.name}.deleteAppWidgetId")
                true
            } catch (_: Throwable) {
                false
            }
        } else {
            false
        }
        if (hooked) return

        try {
            val resolvedName = hostClass?.name
            val method = AppWidgetHost::class.java.getDeclaredMethod("deleteAppWidgetId", Int::class.javaPrimitiveType)
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val name = chain.thisObject?.javaClass?.name.orEmpty()
                    if ((resolvedName != null && name == resolvedName) || name.contains("OperationWidgetHost")) {
                        val widgetId = chain.getArg(0) as? Int
                        if (widgetId != null) {
                            WidgetHeightStore.clearHeight(widgetId)
                        }
                    }
                    result
                }
            module.log(Log.INFO, TAG, "hooked AppWidgetHost.deleteAppWidgetId fallback")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "deleteAppWidgetId hook failed: ${t.message}")
        }
    }

    private fun hookCardInfoHeight(module: XposedInterface, cardInfoClass: Class<*>?) {
        if (cardInfoClass == null) {
            module.log(Log.WARN, TAG, "CardInfo class missing, skipping getHeight hook")
            return
        }
        try {
            val method = cardInfoClass.getDeclaredMethod("getHeight")
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val original = chain.proceed()
                    if (!RemoteConfigReader.read().enabled) return@intercept original
                    val cardInfo = chain.thisObject ?: return@intercept original
                    val category = ReflectionCache.invokeInt(cardInfo, "getCardCategory")
                    if (category != 5) return@intercept original
                    val widgetId = ReflectionCache.invokeInt(cardInfo, "getAppWidgetId")
                    if (widgetId <= 0) return@intercept original

                    val originalPx = (original as? Int) ?: 0
                    if (originalPx > 0) {
                        WidgetHeightStore.recordDefaultHeightPx(widgetId, originalPx)
                    }
                    val customDp = WidgetHeightStore.getHeightDp(widgetId) ?: return@intercept original
                    WidgetHeightStore.dpToPx(customDp)
                }
            module.log(Log.INFO, TAG, "hooked CardInfo.getHeight()")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "CardInfo.getHeight hook failed: ${t.message}")
        }
    }

    private fun hookHostViewMeasure(module: XposedInterface, hostViewClass: Class<*>?) {
        if (hostViewClass == null) {
            module.log(Log.WARN, TAG, "OperationWidgetHostView class missing, skipping onMeasure hook")
            return
        }
        try {
            val heightField = findHostViewHeightField(hostViewClass)
            val method = hostViewClass.getDeclaredMethod(
                "onMeasure",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val view = chain.thisObject as? AppWidgetHostView ?: return@intercept chain.proceed()
                    val widgetId = view.appWidgetId
                    if (widgetId <= 0) return@intercept chain.proceed()
                    if (!RemoteConfigReader.read().enabled) return@intercept chain.proceed()

                    val customDp = WidgetHeightStore.getHeightDp(widgetId) ?: return@intercept chain.proceed()
                    val customPx = WidgetHeightStore.dpToPx(customDp)
                    if (heightField != null) {
                        try {
                            val current = heightField.getInt(view)
                            if (current > 0 && current != customPx) {
                                WidgetHeightStore.recordDefaultHeightPx(widgetId, current)
                            }
                            heightField.setInt(view, customPx)
                        } catch (_: Throwable) {
                        }
                    }
                    val widthSpec = chain.getArg(0) ?: return@intercept chain.proceed()
                    val heightSpec = View.MeasureSpec.makeMeasureSpec(customPx, View.MeasureSpec.EXACTLY)
                    chain.proceed(arrayOf(widthSpec, heightSpec))
                }
            module.log(Log.INFO, TAG, "hooked OperationWidgetHostView.onMeasure (heightField=$heightField)")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "OperationWidgetHostView.onMeasure hook failed: ${t.message}")
        }
    }

    fun showHeightDialog(
        module: XposedInterface,
        containerView: View,
        cardInfo: Any,
        widgetId: Int,
        symbols: AssistantResolvedSymbols
    ) {
        val activity = ReflectionCache.findActivity(containerView.context) ?: run {
            module.log(Log.WARN, TAG, "cannot show height dialog, no Activity context")
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return

        val zh = ReflectionCache.isChineseLocale(activity)
        val titleTextStr = if (zh) "调整小部件高度" else "Adjust widget height"
        val applyStr = if (zh) "应用" else "Apply"
        val resetStr = if (zh) "恢复默认" else "Reset"
        val cancelStr = if (zh) "取消" else "Cancel"
        val formatHeight: (Int) -> String = { dpVal ->
            if (zh) "当前高度：$dpVal dp" else "Height: $dpVal dp"
        }

        WidgetHeightStore.init(activity)
        val currentHeightPx = ReflectionCache.invokeInt(cardInfo, "getHeight").takeIf { it > 0 }
            ?: findHostView(containerView, symbols)?.height?.takeIf { it > 0 }
            ?: WidgetHeightStore.dpToPx(180)
        val initialDp = (WidgetHeightStore.getHeightDp(widgetId)
            ?: WidgetHeightStore.pxToDp(currentHeightPx))
            .coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
        val snappedInitialDp = snapToStep(initialDp)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padH = ReflectionCache.dp(activity, 20)
            val padV = ReflectionCache.dp(activity, 12)
            setPadding(padH, padV, padH, padV)
        }

        val valueText = TextView(activity).apply {
            text = formatHeight(snappedInitialDp)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(valueText)

        var selectedDp = snappedInitialDp
        val seekBar = SeekBar(activity).apply {
            max = (MAX_HEIGHT_DP - MIN_HEIGHT_DP) / STEP_HEIGHT_DP
            progress = (snappedInitialDp - MIN_HEIGHT_DP) / STEP_HEIGHT_DP
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedDp = MIN_HEIGHT_DP + progress * STEP_HEIGHT_DP
                    valueText.text = formatHeight(selectedDp)
                }

                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        val seekLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = ReflectionCache.dp(activity, 12)
            bottomMargin = ReflectionCache.dp(activity, 10)
        }
        root.addView(seekBar, seekLp)

        val presetsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (preset in HEIGHT_PRESETS_DP) {
            val btn = Button(activity).apply {
                text = "$preset"
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                val p = ReflectionCache.dp(activity, 4)
                setPadding(p, p, p, p)
                minimumWidth = 0
                minWidth = 0
                setOnClickListener {
                    selectedDp = preset
                    seekBar.progress = (preset - MIN_HEIGHT_DP) / STEP_HEIGHT_DP
                    valueText.text = formatHeight(preset)
                }
            }
            val btnLp = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = ReflectionCache.dp(activity, 2)
                marginEnd = ReflectionCache.dp(activity, 2)
            }
            presetsRow.addView(btn, btnLp)
        }
        root.addView(presetsRow)

        val theme = if (ReflectionCache.isNightMode(activity)) {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        }

        AlertDialog.Builder(activity, theme)
            .setTitle(titleTextStr)
            .setView(root)
            .setPositiveButton(applyStr) { _, _ ->
                WidgetHeightStore.setHeightDp(widgetId, selectedDp)
                applyWidgetHeight(
                    module,
                    containerView,
                    cardInfo,
                    widgetId,
                    WidgetHeightStore.dpToPx(selectedDp),
                    symbols
                )
            }
            .setNeutralButton(resetStr) { _, _ ->
                val defaultPx = WidgetHeightStore.getDefaultHeightPx(widgetId)
                WidgetHeightStore.clearHeight(widgetId)
                if (defaultPx != null && defaultPx > 0) {
                    applyWidgetHeight(module, containerView, cardInfo, widgetId, defaultPx, symbols)
                } else {
                    requestLayoutUpTree(containerView)
                }
            }
            .setNegativeButton(cancelStr, null)
            .show()
    }

    private fun applyWidgetHeight(
        module: XposedInterface,
        containerView: View,
        cardInfo: Any,
        widgetId: Int,
        newHeightPx: Int,
        symbols: AssistantResolvedSymbols
    ) {
        try {
            val setHeight = ReflectionCache.findOneIntMethod(cardInfo.javaClass, "setHeight")
            setHeight?.invoke(cardInfo, newHeightPx)
        } catch (_: Throwable) {
        }

        val hostView = findHostView(containerView, symbols)
        val widthPx = if (hostView != null) {
            val widthField = findHostViewWidthField(hostView.javaClass)
            val fw = try {
                widthField?.getInt(hostView) ?: 0
            } catch (_: Throwable) {
                0
            }
            fw.takeIf { it > 0 } ?: hostView.width
        } else {
            ReflectionCache.invokeInt(cardInfo, "getWidth")
        }.takeIf { it > 0 } ?: WidgetHeightStore.dpToPx(320)

        if (hostView != null) {
            val heightField = findHostViewHeightField(hostView.javaClass)
            try {
                heightField?.setInt(hostView, newHeightPx)
            } catch (_: Throwable) {
            }
            hostView.requestLayout()
            hostView.invalidate()
        }

        try {
            val awm = AppWidgetManager.getInstance(containerView.context)
            val widthDp = WidgetHeightStore.pxToDp(widthPx)
            val heightDp = WidgetHeightStore.pxToDp(newHeightPx)
            val opts = Bundle(awm.getAppWidgetOptions(widgetId) ?: Bundle()).apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    putParcelableArrayList(
                        AppWidgetManager.OPTION_APPWIDGET_SIZES,
                        arrayListOf(SizeF(widthDp.toFloat(), heightDp.toFloat()))
                    )
                }
            }
            awm.updateAppWidgetOptions(widgetId, opts)
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "updateAppWidgetOptions failed: ${t.message}")
        }

        requestLayoutUpTree(containerView)
    }

    private fun findHostView(root: View?, symbols: AssistantResolvedSymbols): AppWidgetHostView? {
        if (root == null) return null
        val hostViewClass = symbols.hostViewClass
        if (root is AppWidgetHostView && (hostViewClass == null || hostViewClass.isInstance(root))) {
            return root
        }
        val engineView = ReflectionCache.findEngineContentView(root, symbols.engineContentViewMethodName)
        if (engineView is AppWidgetHostView) {
            return engineView
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findHostView(root.getChildAt(i), symbols)
                if (found != null) return found
            }
        }
        return null
    }

    private fun findHostViewHeightField(hostViewClass: Class<*>): Field? {
        hostViewHeightFieldCache[hostViewClass]?.let { return it }
        if (hostViewHeightFieldMissing.contains(hostViewClass)) return null
        for (name in listOf("u", "f39231u")) {
            try {
                val f = hostViewClass.getDeclaredField(name)
                if (f.type == Int::class.javaPrimitiveType) {
                    f.isAccessible = true
                    hostViewHeightFieldCache.putIfAbsent(hostViewClass, f)
                    return f
                }
            } catch (_: NoSuchFieldException) {
            }
        }
        hostViewHeightFieldMissing.add(hostViewClass)
        return null
    }

    private fun findHostViewWidthField(hostViewClass: Class<*>): Field? {
        hostViewWidthFieldCache[hostViewClass]?.let { return it }
        if (hostViewWidthFieldMissing.contains(hostViewClass)) return null
        for (name in listOf("t", "f39230t")) {
            try {
                val f = hostViewClass.getDeclaredField(name)
                if (f.type == Int::class.javaPrimitiveType) {
                    f.isAccessible = true
                    hostViewWidthFieldCache.putIfAbsent(hostViewClass, f)
                    return f
                }
            } catch (_: NoSuchFieldException) {
            }
        }
        hostViewWidthFieldMissing.add(hostViewClass)
        return null
    }

    private fun requestLayoutUpTree(view: View) {
        var current: View? = view
        var depth = 0
        while (current != null && depth < 6) {
            current.requestLayout()
            current.invalidate()
            current = current.parent as? View
            depth++
        }
    }

    private fun snapToStep(dpVal: Int): Int {
        val clamped = dpVal.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
        val steps = (clamped - MIN_HEIGHT_DP + STEP_HEIGHT_DP / 2) / STEP_HEIGHT_DP
        return (MIN_HEIGHT_DP + steps * STEP_HEIGHT_DP).coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
    }
}
