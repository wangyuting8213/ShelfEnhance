package com.shelfenhance.coloros.xposed.assistant

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Process
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.shelfenhance.coloros.config.RemoteConfigReader
import com.shelfenhance.coloros.core.WidgetSpecMapper
import com.shelfenhance.coloros.xposed.symbols.AssistantResolvedSymbols
import io.github.libxposed.api.XposedInterface

/**
 * Renders native AppWidget previews in the ColorOS card store with three tiers:
 * previewLayout (non-interactive overlay) -> previewImage (centered) -> DayNight fallback card.
 */
internal object CardStorePreviewHook {
    private const val TAG = "ShelfEnhance-Preview"
    private const val OVERLAY_TAG = "oplus_native_widget_preview_overlay"

    @Volatile
    private var cachedProviders: Map<String, AppWidgetProviderInfo> = emptyMap()

    @Volatile
    private var cachedProvidersTimeMs: Long = 0L

    fun install(module: XposedInterface, symbols: AssistantResolvedSymbols) {
        val viewClass = symbols.cardStoreViewClass
        val storeCardInfoClass = symbols.storeCardInfoClass
        if (viewClass == null || storeCardInfoClass == null) {
            module.log(Log.WARN, TAG, "CardStoreCardView or StoreCardInfo missing, skipping preview hook")
            return
        }
        try {
            val bindMethod = viewClass.declaredMethods.firstOrNull { m ->
                m.parameterCount == 1 && m.parameterTypes[0] == storeCardInfoClass
            } ?: run {
                module.log(Log.WARN, TAG, "CardStoreCardView bind(StoreCardInfo) not found")
                return
            }

            module.hook(bindMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val cardView = chain.thisObject as? ViewGroup
                    val infoObj = chain.getArg(0)
                    if (cardView != null && infoObj != null) {
                        handleCardStoreBind(module, cardView, infoObj)
                    }
                    result
                }
            module.log(Log.INFO, TAG, "hooked CardStoreCardView.${bindMethod.name}(StoreCardInfo)")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "CardStoreCardView hook failed: ${t.message}")
        }
    }

    private fun handleCardStoreBind(module: XposedInterface, cardView: ViewGroup, storeCardInfo: Any) {
        val imageLayout = resolveImageLayout(cardView) ?: return
        val dynamicImageView = resolveDynamicImageView(cardView, imageLayout)

        removeOverlay(imageLayout)
        if (dynamicImageView != null) {
            dynamicImageView.visibility = View.VISIBLE
            dynamicImageView.scaleType = ImageView.ScaleType.FIT_XY
            dynamicImageView.setPadding(0, 0, 0, 0)
        }

        if (!RemoteConfigReader.read().enabled) return

        val type = ReflectionCache.invokeInt(storeCardInfo, "getType")
        if (!WidgetSpecMapper.isSyntheticType(type)) return

        val pkg = ReflectionCache.invokeString(storeCardInfo, "getPackageName")
        val cls = ReflectionCache.invokeString(storeCardInfo, "getComponentName")
        val name = ReflectionCache.invokeString(storeCardInfo, "getName")
        val sizeOfObj = ReflectionCache.invokeAny(storeCardInfo, "getSizeOf")
        val sizeLabel = sizeEnumToLabel(sizeOfObj?.toString().orEmpty())

        val ctx = cardView.context
        val providerInfo = findProviderInfo(ctx, pkg, cls)
        val isNight = ReflectionCache.isNightMode(ctx)

        if (providerInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && providerInfo.previewLayout != 0) {
            val previewOverlay = createPreviewLayoutOverlay(module, ctx, providerInfo, isNight)
            if (previewOverlay != null) {
                dynamicImageView?.visibility = View.INVISIBLE
                imageLayout.addView(
                    previewOverlay,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                return
            }
        }

        if (providerInfo != null && providerInfo.previewImage > 0 && dynamicImageView != null) {
            val pad = ReflectionCache.dp(ctx, 8)
            dynamicImageView.scaleType = ImageView.ScaleType.FIT_CENTER
            dynamicImageView.setPadding(pad, pad, pad, pad)
            if (imageLayout.background == null) {
                imageLayout.background = roundedCardBackground(ctx, isNight)
            }
            return
        }

        val fallbackOverlay = createFallbackOverlay(ctx, providerInfo, pkg, name, sizeLabel, isNight)
        dynamicImageView?.visibility = View.INVISIBLE
        imageLayout.addView(
            fallbackOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun createPreviewLayoutOverlay(
        module: XposedInterface,
        ctx: Context,
        info: AppWidgetProviderInfo,
        isNight: Boolean
    ): View? {
        return try {
            val container = NonInteractiveFrameLayout(ctx).apply {
                tag = OVERLAY_TAG
                background = roundedCardBackground(ctx, isNight)
                clipToOutline = true
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                isClickable = false
                isFocusable = false
                val pad = ReflectionCache.dp(ctx, 6)
                setPadding(pad, pad, pad, pad)
            }
            val remoteViews = RemoteViews(info.provider.packageName, info.previewLayout)
            val applied = remoteViews.apply(ctx, container)
            disableInteractionRecursively(applied)
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            container.addView(applied, lp)
            container
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "previewLayout inflate failed for ${info.provider}: ${t.message}")
            null
        }
    }

    private fun createFallbackOverlay(
        ctx: Context,
        info: AppWidgetProviderInfo?,
        pkg: String,
        displayName: String,
        sizeLabel: String,
        isNight: Boolean
    ): View {
        val container = NonInteractiveFrameLayout(ctx).apply {
            tag = OVERLAY_TAG
            background = roundedCardBackground(ctx, isNight)
            clipToOutline = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            isClickable = false
            isFocusable = false
        }

        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = ReflectionCache.dp(ctx, 10)
            setPadding(pad, pad, pad, pad)
        }

        val iconView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val iconDrawable = loadWidgetOrAppIcon(ctx, info, pkg)
            if (iconDrawable != null) {
                setImageDrawable(iconDrawable)
            }
        }
        val iconSize = ReflectionCache.dp(ctx, 40)
        column.addView(iconView, LinearLayout.LayoutParams(iconSize, iconSize))

        val titleView = TextView(ctx).apply {
            text = displayName.ifEmpty { pkg }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (isNight) Color.parseColor("#ECEEF2") else Color.parseColor("#1B1D22"))
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val titleLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = ReflectionCache.dp(ctx, 6)
        }
        column.addView(titleView, titleLp)

        val badgeView = TextView(ctx).apply {
            text = sizeLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(if (isNight) Color.parseColor("#A7C4FF") else Color.parseColor("#1A5FD9"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = ReflectionCache.dp(ctx, 8).toFloat()
                setColor(if (isNight) Color.parseColor("#2A3548") else Color.parseColor("#E6EEFF"))
            }
            setPadding(
                ReflectionCache.dp(ctx, 7),
                ReflectionCache.dp(ctx, 2),
                ReflectionCache.dp(ctx, 7),
                ReflectionCache.dp(ctx, 2)
            )
        }
        val badgeLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = ReflectionCache.dp(ctx, 5)
        }
        column.addView(badgeView, badgeLp)

        container.addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )
        return container
    }

    private fun disableInteractionRecursively(view: View) {
        view.isClickable = false
        view.isLongClickable = false
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                disableInteractionRecursively(view.getChildAt(i))
            }
        }
    }

    private class NonInteractiveFrameLayout(context: Context) : FrameLayout(context) {
        override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = true
        override fun onTouchEvent(event: MotionEvent?): Boolean = false
    }

    private fun roundedCardBackground(ctx: Context, isNight: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ReflectionCache.dp(ctx, 16).toFloat()
            setColor(if (isNight) Color.parseColor("#23262E") else Color.parseColor("#F4F6FA"))
            setStroke(
                ReflectionCache.dp(ctx, 1),
                if (isNight) Color.parseColor("#333844") else Color.parseColor("#E2E6EE")
            )
        }
    }

    private fun loadWidgetOrAppIcon(
        ctx: Context,
        info: AppWidgetProviderInfo?,
        pkg: String
    ): Drawable? {
        if (info != null) {
            try {
                val d = info.loadIcon(ctx, ctx.resources.displayMetrics.densityDpi)
                if (d != null) return d
            } catch (_: Throwable) {
            }
        }
        return try {
            ctx.packageManager.getApplicationIcon(pkg)
        } catch (_: Throwable) {
            null
        }
    }

    private fun findProviderInfo(ctx: Context, pkg: String, cls: String): AppWidgetProviderInfo? {
        if (pkg.isEmpty() || cls.isEmpty()) return null
        val key = "$pkg:$cls"
        val now = System.currentTimeMillis()
        val current = cachedProviders
        if (now - cachedProvidersTimeMs < 10_000L && current.containsKey(key)) {
            return current[key]
        }
        val awm = AppWidgetManager.getInstance(ctx) ?: return null
        val map = try {
            val list = awm.getInstalledProvidersForProfile(Process.myUserHandle()) ?: emptyList()
            val tmp = HashMap<String, AppWidgetProviderInfo>(list.size)
            for (info in list) {
                val provider = info.provider ?: continue
                tmp["${provider.packageName}:${provider.className}"] = info
            }
            tmp
        } catch (_: Throwable) {
            return null
        }
        cachedProviders = map
        cachedProvidersTimeMs = now
        return map[key]
    }

    private fun resolveImageLayout(cardView: ViewGroup): FrameLayout? {
        ReflectionCache.invokeAny(cardView, "getImageLayout")?.let {
            if (it is FrameLayout) return it
        }
        for (i in 0 until cardView.childCount) {
            val child = cardView.getChildAt(i)
            if (child is FrameLayout) return child
        }
        return null
    }

    private fun resolveDynamicImageView(cardView: ViewGroup, imageLayout: FrameLayout): ImageView? {
        for (name in listOf("k", "f40042k")) {
            try {
                val field = cardView.javaClass.getDeclaredField(name)
                field.isAccessible = true
                val obj = field.get(cardView)
                if (obj is ImageView) return obj
            } catch (_: Throwable) {
            }
        }
        for (i in 0 until imageLayout.childCount) {
            val child = imageLayout.getChildAt(i)
            if (child is ImageView) return child
        }
        return null
    }

    private fun removeOverlay(parent: ViewGroup) {
        for (i in parent.childCount - 1 downTo 0) {
            val child = parent.getChildAt(i)
            if (child.tag == OVERLAY_TAG) {
                parent.removeViewAt(i)
            }
        }
    }

    private fun sizeEnumToLabel(enumName: String): String {
        return when {
            enumName.contains("TWO_PLUS_TWO") -> "2×2"
            enumName.contains("FOUR_PLUS_FOUR") -> "4×4"
            enumName.contains("TWO_PLUS_FOUR") -> "4×2"
            else -> "4×2"
        }
    }
}
