package com.shelfenhance.coloros.xposed

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.text.TextUtils
import android.util.Log
import android.util.LruCache
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.SeekBar
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.config.RemoteConfigReader
import com.shelfenhance.coloros.core.WidgetSpecMapper
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object AssistantScreenHook {
    private const val TAG = "OplusAssistantWidgets-AS"

    private const val OVERLAY_TAG = "oplus_native_widget_preview_overlay"
    private const val CARD_INFO_CLASS = "com.oplus.assistantscreen.cardcontainer.model.CardInfo"
    private const val STORE_CARD_INFO_CLASS = "com.oplus.assistantscreen.cardcontainer.model.StoreCardInfo"
    private const val HOST_VIEW_CLASS =
        "com.oplus.assistantscreen.cardcontainer.engine.widget.OperationWidgetHostView"
    private const val CARD_STORE_VIEW_CLASS =
        "com.oplus.assistantscreen.cardcontainer.ui.CardStoreCardView"
    private const val CONFIGURE_ACTIVITY_CLASS =
        "com.oplus.assistantscreen.operationwidget.OperationWidgetConfigureActivity"
    private const val EXTEND_EFFECTS_C_CLASS =
        "com.oplus.assistantscreen.cardcontainer.ui.extendEffects.c"
    private const val CONTAINER_Y_CLASS = "com.oplus.assistantscreen.cardcontainer.ui.y"
    private const val POPUP_ITEM_CLASS = "nu0.d"
    private const val POPUP_ELLIPSIZE_CLASS =
        "com.oplus.mainpage.interfaces.ui.popup.PopupTextEllipsize"
    private const val OPERATION_WIDGET_HOST_CLASS = "ya0.a"
    private const val GLIDE_REQUEST_MANAGER_CLASS = "com.bumptech.glide.RequestManager"
    private const val COLOROS_APP_ICON_HELPER_CLASS = "com.coloros.common.utils.h4"
    private const val ANDROID_RESOURCE_PREFIX = "android.resource://"

    private sealed class GlideResourceAction {
        data class AppIcon(val pkg: String) : GlideResourceAction()
        data object XmlUri : GlideResourceAction()
        data object Passthrough : GlideResourceAction()
    }

    private val glideResourceActionCache = LruCache<String, GlideResourceAction>(512)
    private val noArgMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Method>()
    private val missingNoArgMethods = ConcurrentHashMap.newKeySet<Pair<Class<*>, String>>()
    private val oneIntMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Method>()
    private val missingOneIntMethods = ConcurrentHashMap.newKeySet<Pair<Class<*>, String>>()
    private val hostViewHeightFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val hostViewHeightFieldMissing = ConcurrentHashMap.newKeySet<Class<*>>()
    private val hostViewWidthFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val hostViewWidthFieldMissing = ConcurrentHashMap.newKeySet<Class<*>>()

    private const val MIN_HEIGHT_DP = 80
    private const val MAX_HEIGHT_DP = 640
    private const val STEP_HEIGHT_DP = 10
    private val HEIGHT_PRESETS_DP = intArrayOf(120, 180, 260, 360, 460)

    @Volatile
    private var cachedProviders: Map<String, AppWidgetProviderInfo> = emptyMap()

    @Volatile
    private var cachedProvidersTimeMs: Long = 0L

    fun install(module: XposedInterface, cl: ClassLoader, processName: String) {
        module.log(Log.INFO, TAG, "install start in $processName")
        hookApplicationInit(module)
        hookDeleteWidgetId(module, cl)
        hookCardInfoHeight(module, cl)
        hookHostViewMeasure(module, cl)
        hookCardStorePreview(module, cl)
        hookLongPressPopupMenu(module, cl)
        hookConfigureActivityResult(module, cl)
        hookGlideAndroidResourceIcons(module, cl)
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

    private fun hookDeleteWidgetId(module: XposedInterface, cl: ClassLoader) {
        val hooked = try {
            val hostClass = Class.forName(OPERATION_WIDGET_HOST_CLASS, false, cl)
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
            module.log(Log.INFO, TAG, "hooked $OPERATION_WIDGET_HOST_CLASS.deleteAppWidgetId")
            true
        } catch (_: Throwable) {
            false
        }
        if (hooked) return

        try {
            val method = AppWidgetHost::class.java.getDeclaredMethod("deleteAppWidgetId", Int::class.javaPrimitiveType)
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val name = chain.thisObject?.javaClass?.name.orEmpty()
                    if (name == OPERATION_WIDGET_HOST_CLASS || name.contains("OperationWidgetHost")) {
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

    private fun hookCardInfoHeight(module: XposedInterface, cl: ClassLoader) {
        try {
            val cardInfoClass = Class.forName(CARD_INFO_CLASS, false, cl)
            val method = cardInfoClass.getDeclaredMethod("getHeight")
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val original = chain.proceed()
                    if (!RemoteConfigReader.read().enabled) return@intercept original
                    val cardInfo = chain.thisObject ?: return@intercept original
                    val category = invokeInt(cardInfo, "getCardCategory")
                    if (category != 5) return@intercept original
                    val widgetId = invokeInt(cardInfo, "getAppWidgetId")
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

    private fun hookHostViewMeasure(module: XposedInterface, cl: ClassLoader) {
        try {
            val hostViewClass = Class.forName(HOST_VIEW_CLASS, false, cl)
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

    private fun hookCardStorePreview(module: XposedInterface, cl: ClassLoader) {
        try {
            val viewClass = Class.forName(CARD_STORE_VIEW_CLASS, false, cl)
            val storeCardInfoClass = Class.forName(STORE_CARD_INFO_CLASS, false, cl)
            val bindMethod = viewClass.declaredMethods.firstOrNull { m ->
                m.parameterCount == 1 && m.parameterTypes[0] == storeCardInfoClass
            } ?: run {
                module.log(Log.WARN, TAG, "CardStoreCardView.n(StoreCardInfo) not found")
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

        // Always clean up recycled overlays and restore ImageView state first.
        removeOverlay(imageLayout)
        if (dynamicImageView != null) {
            dynamicImageView.visibility = View.VISIBLE
            dynamicImageView.scaleType = ImageView.ScaleType.FIT_XY
            dynamicImageView.setPadding(0, 0, 0, 0)
        }

        if (!RemoteConfigReader.read().enabled) return

        val type = invokeInt(storeCardInfo, "getType")
        if (!WidgetSpecMapper.isSyntheticType(type)) return

        val pkg = invokeString(storeCardInfo, "getPackageName")
        val cls = invokeString(storeCardInfo, "getComponentName")
        val name = invokeString(storeCardInfo, "getName")
        val sizeOfObj = invokeAny(storeCardInfo, "getSizeOf")
        val sizeLabel = sizeEnumToLabel(sizeOfObj?.toString().orEmpty())

        val ctx = cardView.context
        val providerInfo = findProviderInfo(ctx, pkg, cls)
        val isNight = isNightMode(ctx)

        // Priority 1: API 31+ previewLayout rendered via RemoteViews (non-interactive overlay).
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

        // Priority 2: Widget previewImage bitmap/drawable — show centered without distortion.
        if (providerInfo != null && providerInfo.previewImage > 0 && dynamicImageView != null) {
            val pad = dp(ctx, 8)
            dynamicImageView.scaleType = ImageView.ScaleType.FIT_CENTER
            dynamicImageView.setPadding(pad, pad, pad, pad)
            if (imageLayout.background == null) {
                imageLayout.background = roundedCardBackground(ctx, isNight)
            }
            return
        }

        // Priority 3: Clean DayNight fallback card with icon, title, and size badge.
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
                val pad = dp(ctx, 6)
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
            val pad = dp(ctx, 10)
            setPadding(pad, pad, pad, pad)
        }

        val iconView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val iconDrawable = loadWidgetOrAppIcon(ctx, info, pkg)
            if (iconDrawable != null) {
                setImageDrawable(iconDrawable)
            }
        }
        val iconSize = dp(ctx, 40)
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
            topMargin = dp(ctx, 6)
        }
        column.addView(titleView, titleLp)

        val badgeView = TextView(ctx).apply {
            text = sizeLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(if (isNight) Color.parseColor("#A7C4FF") else Color.parseColor("#1A5FD9"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 8).toFloat()
                setColor(if (isNight) Color.parseColor("#2A3548") else Color.parseColor("#E6EEFF"))
            }
            setPadding(dp(ctx, 7), dp(ctx, 2), dp(ctx, 7), dp(ctx, 2))
        }
        val badgeLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(ctx, 5)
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
            cornerRadius = dp(ctx, 16).toFloat()
            setColor(if (isNight) Color.parseColor("#23262E") else Color.parseColor("#F4F6FA"))
            setStroke(
                dp(ctx, 1),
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
        try {
            val method = cardView.javaClass.getMethod("getImageLayout")
            val result = method.invoke(cardView)
            if (result is FrameLayout) return result
        } catch (_: Throwable) {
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

    private fun hookLongPressPopupMenu(module: XposedInterface, cl: ClassLoader) {
        try {
            val outerClass = Class.forName(EXTEND_EFFECTS_C_CLASS, false, cl)
            val containerYClass = Class.forName(CONTAINER_Y_CLASS, false, cl)
            val popupItemClass = Class.forName(POPUP_ITEM_CLASS, false, cl)
            val ellipsizeClass = Class.forName(POPUP_ELLIPSIZE_CLASS, false, cl)

            val popupItemCtor = findPopupItemConstructor(popupItemClass, ellipsizeClass) ?: run {
                module.log(Log.WARN, TAG, "nu0.d constructor not found")
                return
            }

            var targetClass: Class<*>? = null
            var containerField: Field? = null
            var menuMethod: Method? = null

            for (inner in outerClass.declaredClasses) {
                val yField = inner.declaredFields.firstOrNull { f ->
                    f.type == containerYClass
                } ?: continue
                val listMethod = inner.declaredMethods.firstOrNull { m ->
                    m.parameterCount == 0 && List::class.java.isAssignableFrom(m.returnType)
                } ?: continue
                targetClass = inner
                containerField = yField.apply { isAccessible = true }
                menuMethod = listMethod.apply { isAccessible = true }
                break
            }

            if (targetClass == null || containerField == null || menuMethod == null) {
                module.log(Log.WARN, TAG, "extendEffects.c popup inner class/method not found")
                return
            }

            val yFieldFinal = containerField
            module.hook(menuMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val res = chain.proceed()
                    if (!RemoteConfigReader.read().enabled) return@intercept res
                    val thisObj = chain.thisObject ?: return@intercept res
                    val containerView = (yFieldFinal.get(thisObj) as? View) ?: return@intercept res
                    val cardInfo = invokeAny(
                        containerView,
                        "getCardParamInfo\$card_container_impl_domesticRelease"
                    ) ?: return@intercept res

                    val category = invokeInt(cardInfo, "getCardCategory")
                    val widgetId = invokeInt(cardInfo, "getAppWidgetId")
                    val mainArea = invokeInt(cardInfo, "getMainPageArea")
                    if (category != 5 || widgetId <= 0 || mainArea != 0) return@intercept res

                    @Suppress("UNCHECKED_CAST")
                    val originalList = res as? List<Any?>
                    val items = if (originalList != null) ArrayList(originalList) else ArrayList()

                    val template = items.firstOrNull { it != null && popupItemClass.isInstance(it) }
                    val groupId = extractTemplateGroupId(template)
                    val ellipsize = extractTemplateEllipsize(template, ellipsizeClass) ?: return@intercept res

                    val ctx = containerView.context
                    val editIcon = findDrawableByName(ctx, "popup_edit")
                    val resizeItem = createPopupItem(
                        module = module,
                        ctor = popupItemCtor,
                        icon = editIcon,
                        title = "调整高度",
                        groupId = groupId,
                        ellipsize = ellipsize,
                        funType = "xposed_resize",
                        listener = View.OnClickListener {
                            showHeightDialog(module, containerView, cardInfo, widgetId)
                        }
                    )

                    val awm = AppWidgetManager.getInstance(ctx)
                    val providerInfo = try {
                        awm?.getAppWidgetInfo(widgetId)
                    } catch (_: Throwable) {
                        null
                    }
                    val reconfigureItem = if (providerInfo?.configure != null) {
                        createPopupItem(
                            module = module,
                            ctor = popupItemCtor,
                            icon = editIcon,
                            title = "重新配置",
                            groupId = groupId,
                            ellipsize = ellipsize,
                            funType = "xposed_reconfigure",
                            listener = View.OnClickListener {
                                launchReconfigure(module, ctx, cl, awm, cardInfo, widgetId)
                            }
                        )
                    } else {
                        null
                    }

                    // Insert custom items right before the last item (typically "移除").
                    val insertIndex = if (items.isNotEmpty()) items.size - 1 else 0
                    var cursor = insertIndex
                    if (reconfigureItem != null) {
                        items.add(cursor++, reconfigureItem)
                    }
                    if (resizeItem != null) {
                        items.add(cursor, resizeItem)
                    }
                    items
                }

            module.log(Log.INFO, TAG, "hooked ${targetClass.name}.${menuMethod.name}()")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "popup menu hook failed: ${t.message}")
        }
    }

    private fun findPopupItemConstructor(
        popupItemClass: Class<*>,
        ellipsizeClass: Class<*>
    ): Constructor<*>? {
        return popupItemClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 9 &&
                p[0] == Drawable::class.java &&
                p[1] == String::class.java &&
                p[2] == Int::class.javaPrimitiveType &&
                p[3] == ellipsizeClass &&
                p[4] == Int::class.javaPrimitiveType &&
                p[8] == View.OnClickListener::class.java
        }?.apply { isAccessible = true }
    }

    private fun extractTemplateGroupId(template: Any?): Int {
        if (template == null) return 0
        for (name in listOf("c", "f69194c")) {
            try {
                val f = template.javaClass.getDeclaredField(name)
                if (f.type == Int::class.javaPrimitiveType) {
                    f.isAccessible = true
                    return f.getInt(template)
                }
            } catch (_: Throwable) {
            }
        }
        return 0
    }

    private fun extractTemplateEllipsize(template: Any?, ellipsizeClass: Class<*>): Any? {
        if (template != null) {
            val field = template.javaClass.declaredFields.firstOrNull { it.type == ellipsizeClass }
            if (field != null) {
                try {
                    field.isAccessible = true
                    val v = field.get(template)
                    if (v != null) return v
                } catch (_: Throwable) {
                }
            }
        }
        val constants = ellipsizeClass.enumConstants ?: return null
        return constants.firstOrNull { it.toString().equals("END", ignoreCase = true) }
            ?: constants.firstOrNull()
    }

    private fun createPopupItem(
        module: XposedInterface,
        ctor: Constructor<*>,
        icon: Drawable?,
        title: String,
        groupId: Int,
        ellipsize: Any,
        funType: String,
        listener: View.OnClickListener
    ): Any? {
        return try {
            ctor.newInstance(icon, title, groupId, ellipsize, -1, null, null, funType, listener)
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "createPopupItem failed: ${t.message}")
            null
        }
    }

    private fun findDrawableByName(ctx: Context, name: String): Drawable? {
        return try {
            val id = ctx.resources.getIdentifier(name, "drawable", ctx.packageName)
            if (id != 0) ctx.resources.getDrawable(id, ctx.theme) else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun showHeightDialog(
        module: XposedInterface,
        containerView: View,
        cardInfo: Any,
        widgetId: Int
    ) {
        val activity = findActivity(containerView.context) ?: run {
            module.log(Log.WARN, TAG, "cannot show height dialog, no Activity context")
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return

        WidgetHeightStore.init(activity)
        val currentHeightPx = invokeInt(cardInfo, "getHeight").takeIf { it > 0 }
            ?: findHostView(containerView)?.height?.takeIf { it > 0 }
            ?: WidgetHeightStore.dpToPx(180)
        val initialDp = (WidgetHeightStore.getHeightDp(widgetId)
            ?: WidgetHeightStore.pxToDp(currentHeightPx))
            .coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
        val snappedInitialDp = snapToStep(initialDp)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(activity, 20)
            val padV = dp(activity, 12)
            setPadding(padH, padV, padH, padV)
        }

        val valueText = TextView(activity).apply {
            text = "当前高度：${snappedInitialDp} dp"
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
                    valueText.text = "当前高度：${selectedDp} dp"
                }

                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        val seekLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(activity, 12)
            bottomMargin = dp(activity, 10)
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
                setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4))
                minimumWidth = 0
                minWidth = 0
                setOnClickListener {
                    selectedDp = preset
                    seekBar.progress = (preset - MIN_HEIGHT_DP) / STEP_HEIGHT_DP
                    valueText.text = "当前高度：${preset} dp"
                }
            }
            val btnLp = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = dp(activity, 2)
                marginEnd = dp(activity, 2)
            }
            presetsRow.addView(btn, btnLp)
        }
        root.addView(presetsRow)

        val theme = if (isNightMode(activity)) {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        }

        AlertDialog.Builder(activity, theme)
            .setTitle("调整小部件高度")
            .setView(root)
            .setPositiveButton("应用") { _, _ ->
                WidgetHeightStore.setHeightDp(widgetId, selectedDp)
                applyWidgetHeight(module, containerView, cardInfo, widgetId, WidgetHeightStore.dpToPx(selectedDp))
            }
            .setNeutralButton("恢复默认") { _, _ ->
                val defaultPx = WidgetHeightStore.getDefaultHeightPx(widgetId)
                WidgetHeightStore.clearHeight(widgetId)
                if (defaultPx != null && defaultPx > 0) {
                    applyWidgetHeight(module, containerView, cardInfo, widgetId, defaultPx)
                } else {
                    requestLayoutUpTree(containerView)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyWidgetHeight(
        module: XposedInterface,
        containerView: View,
        cardInfo: Any,
        widgetId: Int,
        newHeightPx: Int
    ) {
        try {
            val setHeight = findOneIntMethod(cardInfo.javaClass, "setHeight")
            setHeight?.invoke(cardInfo, newHeightPx)
        } catch (_: Throwable) {
        }

        val hostView = findHostView(containerView)
        val widthPx = if (hostView != null) {
            val widthField = findHostViewWidthField(hostView.javaClass)
            val fw = try {
                widthField?.getInt(hostView) ?: 0
            } catch (_: Throwable) {
                0
            }
            fw.takeIf { it > 0 } ?: hostView.width
        } else {
            invokeInt(cardInfo, "getWidth")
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

    private fun requestLayoutUpTree(view: View) {
        var current: View? = view
        var depth = 0
        while (current != null && depth < 6) {
            current.requestLayout()
            current.invalidate()
            val parent = current.parent
            current = parent as? View
            depth++
        }
    }

    private fun findHostView(root: View?): AppWidgetHostView? {
        if (root == null) return null
        if (root is AppWidgetHostView && root.javaClass.name == HOST_VIEW_CLASS) {
            return root
        }
        val engineView = invokeAny(root, "getEngineContentView\$card_container_impl_domesticRelease")
        if (engineView is AppWidgetHostView) {
            return engineView
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findHostView(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun launchReconfigure(
        module: XposedInterface,
        ctx: Context,
        cl: ClassLoader,
        awm: AppWidgetManager?,
        cardInfo: Any,
        widgetId: Int
    ) {
        try {
            val activityClass = Class.forName(CONFIGURE_ACTIVITY_CLASS, false, cl)
            val options = try {
                awm?.getAppWidgetOptions(widgetId) ?: Bundle()
            } catch (_: Throwable) {
                Bundle()
            }
            val intent = Intent(ctx, activityClass).apply {
                putExtra("extra_app_widget_id", widgetId)
                putExtra("extra_options", options)
                putExtra("extra_card_type", invokeInt(cardInfo, "getType"))
                putExtra("extra_card_id", invokeInt(cardInfo, "getCardId"))
                putExtra("extra_host_id", invokeInt(cardInfo, "getHostId"))
                putExtra(ModuleConfig.EXTRA_RECONFIGURE, true)
                if (findActivity(ctx) == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            ctx.startActivity(intent)
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "launchReconfigure failed: ${t.message}")
        }
    }

    private fun hookConfigureActivityResult(module: XposedInterface, cl: ClassLoader) {
        try {
            val activityClass = Class.forName(CONFIGURE_ACTIVITY_CLASS, false, cl)
            val method = activityClass.getDeclaredMethod(
                "onActivityResult",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Intent::class.java
            )
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val activity = chain.thisObject as? Activity
                    val requestCode = chain.getArg(0) as? Int
                    val resultCode = chain.getArg(1) as? Int
                    val isReconfigure = activity?.intent
                        ?.getBooleanExtra(ModuleConfig.EXTRA_RECONFIGURE, false) == true
                    if (activity != null && requestCode == 1001 && resultCode != Activity.RESULT_OK && isReconfigure) {
                        module.log(Log.INFO, TAG, "reconfigure canceled, skipping rollback")
                        activity.finish()
                        null
                    } else {
                        chain.proceed()
                    }
                }
            module.log(Log.INFO, TAG, "hooked OperationWidgetConfigureActivity.onActivityResult")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "OperationWidgetConfigureActivity hook failed: ${t.message}")
        }
    }

    private fun hookGlideAndroidResourceIcons(module: XposedInterface, cl: ClassLoader) {
        try {
            val rmClass = Class.forName(GLIDE_REQUEST_MANAGER_CLASS, false, cl)
            val loadStringMethod = findGlideLoadMethod(rmClass, String::class.java) ?: run {
                module.log(Log.WARN, TAG, "Glide RequestManager.load(String) not found")
                return
            }
            val loadObjectMethod = findGlideLoadMethod(rmClass, Any::class.java)
            val loadUriMethod = findGlideLoadMethod(rmClass, Uri::class.java)
            val loadDrawableMethod = findGlideLoadMethod(rmClass, Drawable::class.java)
            val contextField = try {
                rmClass.getDeclaredField("context").apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                module.log(Log.WARN, TAG, "Glide RequestManager.context field not found")
                return
            }
            val appIconFactoryMethod = findColorOsAppIconFactory(cl)

            module.hook(loadStringMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val url = chain.getArg(0) as? String
                    if (url == null || !url.startsWith(ANDROID_RESOURCE_PREFIX)) {
                        return@intercept chain.proceed()
                    }
                    if (!RemoteConfigReader.read().enabled) {
                        return@intercept chain.proceed()
                    }
                    val requestManager = chain.thisObject ?: return@intercept chain.proceed()
                    val context = try {
                        contextField.get(requestManager) as? Context
                    } catch (_: Throwable) {
                        null
                    } ?: return@intercept chain.proceed()

                    try {
                        val ref = WidgetSpecMapper.parseAndroidResourceUrl(url)
                        val action = resolveGlideResourceAction(context, url, ref)
                        when (action) {
                            is GlideResourceAction.AppIcon -> {
                                if (appIconFactoryMethod != null && loadObjectMethod != null) {
                                    val model = try {
                                        appIconFactoryMethod.invoke(null, context, 0, action.pkg, null)
                                    } catch (_: Throwable) {
                                        null
                                    }
                                    if (model != null) {
                                        return@intercept loadObjectMethod.invoke(requestManager, model)
                                    }
                                }
                                if (ref != null && ref.resId != null && ref.resId > 0 && loadUriMethod != null) {
                                    return@intercept loadUriMethod.invoke(requestManager, Uri.parse(url))
                                }
                                if (loadDrawableMethod != null) {
                                    val drawable = try {
                                        context.packageManager.getApplicationIcon(action.pkg)
                                    } catch (_: Throwable) {
                                        null
                                    }
                                    if (drawable != null) {
                                        return@intercept loadDrawableMethod.invoke(requestManager, drawable)
                                    }
                                }
                                chain.proceed()
                            }

                            GlideResourceAction.XmlUri -> {
                                if (loadUriMethod != null) {
                                    loadUriMethod.invoke(requestManager, Uri.parse(url))
                                } else {
                                    chain.proceed()
                                }
                            }

                            GlideResourceAction.Passthrough -> chain.proceed()
                        }
                    } catch (t: Throwable) {
                        module.log(Log.WARN, TAG, "Glide android.resource intercept failed for $url: ${t.message}")
                        chain.proceed()
                    }
                }
            module.log(
                Log.INFO,
                TAG,
                "hooked Glide RequestManager.load(String) (colorosAppIconFactory=${appIconFactoryMethod != null})"
            )
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "Glide RequestManager.load(String) hook failed: ${t.message}")
        }
    }

    private fun findGlideLoadMethod(rmClass: Class<*>, paramType: Class<*>): Method? {
        return rmClass.declaredMethods.firstOrNull { m ->
            m.name == "load" &&
                m.parameterCount == 1 &&
                m.parameterTypes[0] == paramType &&
                !m.isBridge &&
                !m.isSynthetic
        }?.apply { isAccessible = true }
    }

    private fun findColorOsAppIconFactory(cl: ClassLoader): Method? {
        return try {
            val helperClass = Class.forName(COLOROS_APP_ICON_HELPER_CLASS, false, cl)
            helperClass.declaredMethods.firstOrNull { m ->
                if (!Modifier.isStatic(m.modifiers) || m.parameterCount != 4) return@firstOrNull false
                val p = m.parameterTypes
                val paramsMatch = p[0] == Context::class.java &&
                    p[1] == Int::class.javaPrimitiveType &&
                    p[2] == String::class.java &&
                    p[3] == String::class.java
                if (!paramsMatch) return@firstOrNull false
                val ret = m.returnType
                if (ret.isPrimitive || ret == Any::class.java) return@firstOrNull false
                ret.declaredConstructors.any { ctor ->
                    val cp = ctor.parameterTypes
                    cp.size == 4 &&
                        cp[0] == String::class.java &&
                        cp[1] == String::class.java &&
                        cp[2] == Int::class.javaPrimitiveType &&
                        cp[3] == Long::class.javaPrimitiveType
                }
            }?.apply { isAccessible = true }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveGlideResourceAction(
        context: Context,
        url: String,
        ref: WidgetSpecMapper.AndroidResourceRef?
    ): GlideResourceAction {
        synchronized(glideResourceActionCache) {
            glideResourceActionCache.get(url)?.let { return it }
        }
        if (ref == null) {
            val action = GlideResourceAction.Passthrough
            synchronized(glideResourceActionCache) {
                glideResourceActionCache.put(url, action)
            }
            return action
        }

        val pm = context.packageManager
        val appInfo = try {
            pm.getApplicationInfo(ref.packageName, 0)
        } catch (_: Throwable) {
            // Do not cache transient/missing-package lookups.
            return GlideResourceAction.Passthrough
        }

        val action = if (ref.resId == 0 || (ref.resId != null && ref.resId == appInfo.icon)) {
            GlideResourceAction.AppIcon(ref.packageName)
        } else {
            val isXml = try {
                val res = pm.getResourcesForApplication(appInfo)
                val effectiveResId = ref.resId
                    ?: res.getIdentifier(ref.resName, ref.resType, ref.packageName)
                if (effectiveResId != 0) {
                    val tv = TypedValue()
                    res.getValue(effectiveResId, tv, true)
                    tv.string?.toString()?.endsWith(".xml", ignoreCase = true) == true
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }
            if (isXml) GlideResourceAction.XmlUri else GlideResourceAction.Passthrough
        }

        synchronized(glideResourceActionCache) {
            glideResourceActionCache.put(url, action)
        }
        return action
    }

    private fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        var depth = 0
        while (ctx is ContextWrapper && depth < 12) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
            depth++
        }
        return ctx as? Activity
    }

    private fun snapToStep(dpVal: Int): Int {
        val clamped = dpVal.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
        val steps = (clamped - MIN_HEIGHT_DP + STEP_HEIGHT_DP / 2) / STEP_HEIGHT_DP
        return (MIN_HEIGHT_DP + steps * STEP_HEIGHT_DP).coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
    }

    private fun isNightMode(ctx: Context): Boolean {
        return (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun dp(ctx: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            ctx.resources.displayMetrics
        ).toInt()
    }

    private fun findNoArgMethod(clazz: Class<*>, methodName: String): Method? {
        val key = clazz to methodName
        noArgMethodCache[key]?.let { return it }
        if (missingNoArgMethods.contains(key)) return null
        val found = try {
            clazz.getMethod(methodName)
        } catch (_: NoSuchMethodException) {
            null
        }
        if (found != null) {
            noArgMethodCache.putIfAbsent(key, found)
        } else {
            missingNoArgMethods.add(key)
        }
        return found
    }

    private fun findOneIntMethod(clazz: Class<*>, methodName: String): Method? {
        val key = clazz to methodName
        oneIntMethodCache[key]?.let { return it }
        if (missingOneIntMethods.contains(key)) return null
        val found = try {
            clazz.getMethod(methodName, Int::class.javaPrimitiveType)
        } catch (_: NoSuchMethodException) {
            null
        }
        if (found != null) {
            oneIntMethodCache.putIfAbsent(key, found)
        } else {
            missingOneIntMethods.add(key)
        }
        return found
    }

    private fun invokeInt(target: Any, methodName: String): Int {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return 0
        return try {
            (method.invoke(target) as? Int) ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun invokeString(target: Any, methodName: String): String {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return ""
        return try {
            (method.invoke(target) as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun invokeAny(target: Any, methodName: String): Any? {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return null
        return try {
            method.invoke(target)
        } catch (_: Throwable) {
            null
        }
    }
}
