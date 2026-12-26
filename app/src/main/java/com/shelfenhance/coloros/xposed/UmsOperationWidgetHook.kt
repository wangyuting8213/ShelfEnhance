package com.shelfenhance.coloros.xposed

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.config.ModuleSettings
import com.shelfenhance.coloros.config.RemoteConfigReader
import com.shelfenhance.coloros.core.ResyncCoalescer
import com.shelfenhance.coloros.core.WidgetFilterPolicy
import com.shelfenhance.coloros.core.WidgetSpecMapper
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

object UmsOperationWidgetHook {
    private const val TAG = "OplusAssistantWidgets-UMS"

    private const val REPO_CLASS =
        "com.oplus.ums.card.configuration.widget.repository.OperationWidgetConfigRepository"
    private const val PO_CLASS =
        "com.oplus.ums.card.configuration.widget.data.OperationWidgetConfigPO"
    private const val WRAPPER_CLASS =
        "com.oplus.ums.card.configuration.widget.data.i"
    private const val CONVERTER_CLASS =
        "com.oplus.ums.card.configuration.data.convert.m"
    private const val FEATURE_OPTION_CLASS =
        "com.oplus.ums.card.common.variable.FeatureOption"
    private const val WIDGET_MANAGER_COMPAT_CLASS =
        "com.oplus.ums.card.configuration.widget.AppWidgetManagerCompat"

    private val syncLock = ReentrantLock()
    private val suppressEmit = ThreadLocal<Boolean>()
    private val receiverRegistered = AtomicBoolean(false)
    private val prefListenerRegistered = AtomicBoolean(false)
    private val latestRepoRef = AtomicReference<WeakReference<Any>?>(null)
    private val reloadExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "OplusWidgetReload").apply { isDaemon = true }
    }

    @Volatile
    private var resyncCoalescer: ResyncCoalescer? = null

    private val poFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val poFieldMissing = ConcurrentHashMap.newKeySet<Class<*>>()
    private val noArgMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Method>()
    private val missingNoArgMethods = ConcurrentHashMap.newKeySet<Pair<Class<*>, String>>()

    @Volatile
    private var officialOnlyCache: List<Any>? = null

    @Volatile
    private var lastEmittedFingerprint: String? = null

    @Volatile
    private var hasEmittedOnce: Boolean = false

    @Volatile
    private var hadSyntheticInLastEmit: Boolean = false

    // Retained strongly via RemoteConfigReader.registerChangeListener.
    @Volatile
    private var prefChangeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun install(module: XposedInterface, cl: ClassLoader, processName: String) {
        module.log(Log.INFO, TAG, "install start in $processName")
        hookFeatureOption(module, cl)
        hookAppWidgetManagerCompat(module, cl)
        hookRepository(module, cl)
    }

    private fun hookFeatureOption(module: XposedInterface, cl: ClassLoader) {
        try {
            val clazz = Class.forName(FEATURE_OPTION_CLASS, false, cl)
            val method = clazz.getDeclaredMethod("d")
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && RemoteConfigReader.read().enabled) {
                        true
                    } else {
                        chain.proceed()
                    }
                }
            module.log(Log.INFO, TAG, "hooked FeatureOption.d()")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "FeatureOption.d() hook skipped: ${t.message}")
        }
    }

    private fun hookAppWidgetManagerCompat(module: XposedInterface, cl: ClassLoader) {
        try {
            val clazz = Class.forName(WIDGET_MANAGER_COMPAT_CLASS, false, cl)
            val method = clazz.declaredMethods.firstOrNull { m ->
                m.parameterCount == 2 &&
                    m.parameterTypes[0] == String::class.java &&
                    m.parameterTypes[1] == UserHandle::class.java &&
                    ArrayList::class.java.isAssignableFrom(m.returnType)
            } ?: run {
                module.log(Log.WARN, TAG, "AppWidgetManagerCompat.g() not found")
                return
            }

            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val settings = RemoteConfigReader.read()
                    if (!settings.enabled || !settings.includeHidden) {
                        return@intercept chain.proceed()
                    }
                    val thisObj = chain.thisObject ?: return@intercept chain.proceed()
                    val context = resolveCompatContext(thisObj) ?: return@intercept chain.proceed()
                    val awm = AppWidgetManager.getInstance(context) ?: return@intercept chain.proceed()
                    val pkg = chain.getArg(0) as? String
                    val user = (chain.getArg(1) as? UserHandle) ?: Process.myUserHandle()
                    val providers = try {
                        if (pkg == null) {
                            awm.getInstalledProvidersForProfile(user)
                        } else {
                            awm.getInstalledProvidersForPackage(pkg, user)
                        }
                    } catch (t: Throwable) {
                        module.log(Log.WARN, TAG, "AppWidgetManagerCompat fallback query error: ${t.message}")
                        return@intercept chain.proceed()
                    }
                    ArrayList(providers)
                }
            module.log(Log.INFO, TAG, "hooked AppWidgetManagerCompat.${method.name}()")
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "AppWidgetManagerCompat hook skipped: ${t.message}")
        }
    }

    private fun resolveCompatContext(compatInstance: Any): Context? {
        for (field in compatInstance.javaClass.declaredFields) {
            try {
                field.isAccessible = true
                val raw = field.get(compatInstance) ?: continue
                if (raw is Context) return raw
                val unwrapped = unwrapLazy(raw)
                if (unwrapped is Context) return unwrapped
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun hookRepository(module: XposedInterface, cl: ClassLoader) {
        val repoClass = try {
            Class.forName(REPO_CLASS, false, cl)
        } catch (t: Throwable) {
            module.log(Log.INFO, TAG, "repo class not found in process: ${t.message}")
            return
        }

        val poClass = Class.forName(PO_CLASS, false, cl)
        val wrapperClass = Class.forName(WRAPPER_CLASS, false, cl)
        val converterClass = Class.forName(CONVERTER_CLASS, false, cl)

        val poConstructor = findPoConstructor(poClass)
        val wrapperConstructor = findWrapperConstructor(wrapperClass, poClass)
        val convertToRawMethod = findConvertToRawMethod(converterClass, poClass)
        val emitMethod = findEmitMethod(repoClass)
        val syncMethod = findSyncMethod(repoClass)
        val cacheField = findMatchedCacheField(repoClass, wrapperClass)
        val contextField = findContextLazyField(repoClass)

        if (poConstructor == null || wrapperConstructor == null || convertToRawMethod == null ||
            emitMethod == null || syncMethod == null || cacheField == null
        ) {
            module.log(
                Log.ERROR,
                TAG,
                "missing reflection target: poCtor=$poConstructor, wrapCtor=$wrapperConstructor, " +
                    "conv=$convertToRawMethod, emit=$emitMethod, sync=$syncMethod, cache=$cacheField"
            )
            return
        }

        val emitInvoker = module.getInvoker(emitMethod).setType(XposedInterface.Invoker.Type.ORIGIN)
        val syncInvoker = module.getInvoker(syncMethod).setType(XposedInterface.Invoker.Type.Chain.FULL)
        resyncCoalescer = ResyncCoalescer(reloadExecutor, ResyncCoalescer.DEFAULT_DELAY_MS) { reason ->
            val repo = latestRepoRef.get()?.get()
            if (repo == null) {
                module.log(Log.INFO, TAG, "$reason fired, but repo ref is null")
                return@ResyncCoalescer
            }
            try {
                syncInvoker.invoke(null, repo, true, 1)
            } catch (t: Throwable) {
                module.log(Log.ERROR, TAG, "$reason invoke error: ${t.message}", t)
            }
        }

        module.hook(emitMethod)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                if (suppressEmit.get() == true) {
                    null
                } else {
                    chain.proceed()
                }
            }

        module.hook(syncMethod)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val repo = chain.getArg(0) ?: return@intercept chain.proceed()
                latestRepoRef.set(WeakReference(repo))

                val context = resolveRepoContext(repo, contextField)
                if (context != null) {
                    registerReloadReceiverOnce(module, context)
                }
                registerPrefListenerOnce(module)

                syncLock.lock()
                try {
                    suppressEmit.set(true)
                    try {
                        @Suppress("UNCHECKED_CAST")
                        val cache = cacheField.get(repo) as? CopyOnWriteArrayList<Any>
                        val savedOfficial = officialOnlyCache
                        if (cache != null && savedOfficial != null) {
                            cache.clear()
                            cache.addAll(savedOfficial)
                        }
                    } catch (t: Throwable) {
                        module.log(Log.WARN, TAG, "before sync error: ${t.message}")
                    }

                    val proceedResult = chain.proceed()

                    try {
                        val z10 = (chain.getArg(1) as? Boolean) ?: false
                        val i8 = (chain.getArg(2) as? Int) ?: 0
                        val z16 = (i8 and 1) != 0
                        val z17 = (i8 and 2) == 0 && z10

                        @Suppress("UNCHECKED_CAST")
                        val cache = cacheField.get(repo) as? CopyOnWriteArrayList<Any>
                        if (cache != null) {
                            val officialNow = ArrayList(cache)
                            officialOnlyCache = officialNow
                            suppressEmit.set(false)

                            val settings = RemoteConfigReader.read()
                            val postContext = resolveRepoContext(repo, contextField)

                            val syntheticItems = if (settings.enabled && postContext != null) {
                                buildSyntheticItems(
                                    module = module,
                                    context = postContext,
                                    officialItems = officialNow,
                                    settings = settings,
                                    poConstructor = poConstructor,
                                    wrapperConstructor = wrapperConstructor,
                                    poClass = poClass
                                )
                            } else {
                                emptyList()
                            }

                            val merged = ArrayList<Any>(officialNow.size + syntheticItems.size)
                            merged.addAll(officialNow)
                            merged.addAll(syntheticItems)

                            cache.clear()
                            cache.addAll(merged)

                            val fingerprint = computeFingerprint(merged)
                            val shouldEmit = !hasEmittedOnce ||
                                (z17 && z16) ||
                                fingerprint != lastEmittedFingerprint ||
                                (hadSyntheticInLastEmit && syntheticItems.isEmpty())

                            if (shouldEmit) {
                                val rawList = ArrayList<Any>(merged.size)
                                for (item in merged) {
                                    val po = extractPo(item, poClass) ?: continue
                                    val raw = convertToRawMethod.invoke(null, po)
                                    if (raw != null) {
                                        rawList.add(raw)
                                    }
                                }
                                lastEmittedFingerprint = fingerprint
                                hasEmittedOnce = true
                                hadSyntheticInLastEmit = syntheticItems.isNotEmpty()
                                emitInvoker.invoke(repo, rawList, z16)
                                module.log(
                                    Log.INFO,
                                    TAG,
                                    "emitted ${rawList.size} widgets (official=${officialNow.size}, " +
                                        "synthetic=${syntheticItems.size}, notifyMain=$z16)"
                                )
                            } else {
                                module.log(
                                    Log.INFO,
                                    TAG,
                                    "skipped emit (fingerprint unchanged, total=${merged.size})"
                                )
                            }
                        }
                    } catch (t: Throwable) {
                        module.log(Log.ERROR, TAG, "after sync error: ${t.message}", t)
                    }

                    proceedResult
                } finally {
                    suppressEmit.set(false)
                    if (syncLock.isHeldByCurrentThread) {
                        syncLock.unlock()
                    }
                }
            }

        module.log(
            Log.INFO,
            TAG,
            "hooked OperationWidgetConfigRepository.${syncMethod.name} & ${emitMethod.name}"
        )
    }

    private fun triggerAsyncResync(
        module: XposedInterface,
        reason: String
    ) {
        if (latestRepoRef.get()?.get() == null) {
            module.log(Log.INFO, TAG, "$reason received, but repo ref is null")
            return
        }
        val coalescer = resyncCoalescer ?: return
        module.log(Log.INFO, TAG, "$reason received, scheduling coalesced re-sync")
        coalescer.schedule(reason)
    }

    private fun registerPrefListenerOnce(
        module: XposedInterface
    ) {
        if (!prefListenerRegistered.compareAndSet(false, true)) return
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            triggerAsyncResync(module, "RemotePreferences changed ($key)")
        }
        prefChangeListener = listener
        RemoteConfigReader.registerChangeListener(listener)
        module.log(Log.INFO, TAG, "registered RemotePreferences change listener")
    }

    private fun registerReloadReceiverOnce(
        module: XposedInterface,
        context: Context
    ) {
        if (!receiverRegistered.compareAndSet(false, true)) return
        try {
            val appCtx = context.applicationContext ?: context
            val filter = IntentFilter(ModuleConfig.ACTION_RELOAD_WIDGETS)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != ModuleConfig.ACTION_RELOAD_WIDGETS) return
                    triggerAsyncResync(module, "reload broadcast")
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appCtx.registerReceiver(receiver, filter)
            }
            module.log(Log.INFO, TAG, "registered reload BroadcastReceiver")
        } catch (t: Throwable) {
            receiverRegistered.set(false)
            module.log(Log.WARN, TAG, "registerReloadReceiver failed: ${t.message}")
        }
    }

    private fun buildSyntheticItems(
        module: XposedInterface,
        context: Context,
        officialItems: List<Any>,
        settings: ModuleSettings,
        poConstructor: Constructor<*>,
        wrapperConstructor: Constructor<*>,
        poClass: Class<*>
    ): List<Any> {
        val awm = AppWidgetManager.getInstance(context) ?: return emptyList()
        val pm = context.packageManager
        val currentProfile = Process.myUserHandle()
        val providers = try {
            awm.getInstalledProvidersForProfile(currentProfile) ?: emptyList()
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "getInstalledProvidersForProfile failed: ${t.message}")
            return emptyList()
        }

        val officialKeys = HashSet<String>()
        val usedTypes = HashSet<Int>()
        for (item in officialItems) {
            val po = extractPo(item, poClass) ?: continue
            val pkg = invokeStringGetter(po, "getPackageName")
            val cls = invokeStringGetter(po, "getComponentName")
            val type = invokeIntGetter(po, "getType")
            if (pkg.isNotEmpty() && cls.isNotEmpty()) {
                officialKeys.add("$pkg:$cls")
            }
            if (type != 0) {
                usedTypes.add(type)
            }
        }

        val appLabelCache = HashMap<String, String>()
        val appInfoCache = HashMap<String, ApplicationInfo?>()
        val results = ArrayList<Any>()
        var widgetIdx = 0

        val sortedProviders = providers.sortedWith(
            compareBy({ it.provider.packageName }, { it.provider.className })
        )

        for (info in sortedProviders) {
            val provider = info.provider ?: continue
            val pkg = provider.packageName
            val cls = provider.className

            if (WidgetFilterPolicy.isInternalPackage(pkg)) {
                continue
            }
            if (settings.excludedPackages.contains(pkg)) {
                continue
            }
            if (officialKeys.contains("$pkg:$cls")) {
                continue
            }

            // Skip widgets flagged HIDE_FROM_PICKER unless user enabled includeHidden.
            val isHidden = (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0
            if (isHidden && !settings.includeHidden) {
                continue
            }

            val appInfo = appInfoCache.getOrPut(pkg) {
                try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (_: Throwable) {
                    null
                }
            }
            val isSystem = appInfo != null && (
                (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                )
            if (!WidgetFilterPolicy.shouldInject(
                    packageName = pkg,
                    isSystem = isSystem,
                    isHidden = isHidden,
                    includeSystem = settings.includeSystem,
                    includeHidden = settings.includeHidden,
                    excludedPackages = settings.excludedPackages
                )
            ) {
                continue
            }

            val density = context.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
            val targetCellW = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.targetCellWidth else 0
            val targetCellH = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.targetCellHeight else 0
            val minResizeW = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.minResizeWidth else 0
            val minResizeH = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.minResizeHeight else 0
            val maxResizeW = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.maxResizeWidth else 0
            val maxResizeH = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.maxResizeHeight else 0

            val metrics = WidgetSpecMapper.WidgetMetrics(
                minWidthDp = pxToDp(info.minWidth, density),
                minHeightDp = pxToDp(info.minHeight, density),
                minResizeWidthDp = pxToDp(minResizeW, density),
                minResizeHeightDp = pxToDp(minResizeH, density),
                maxResizeWidthDp = pxToDp(maxResizeW, density),
                maxResizeHeightDp = pxToDp(maxResizeH, density),
                resizeMode = info.resizeMode,
                targetCellWidth = targetCellW,
                targetCellHeight = targetCellH
            )

            val sizes = WidgetSpecMapper.computeSizesForWidget(metrics, settings.multiSize)
                .filter { WidgetSpecMapper.isSupportedSize(it) }
            if (sizes.isEmpty()) continue

            val appLabel = appLabelCache.getOrPut(pkg) {
                try {
                    if (appInfo != null) pm.getApplicationLabel(appInfo).toString() else pkg
                } catch (_: Throwable) {
                    pkg
                }
            }
            val baseLabel = try {
                val loaded = info.loadLabel(pm)?.trim().orEmpty()
                if (loaded.isNotEmpty()) loaded else appLabel
            } catch (_: Throwable) {
                appLabel
            }

            val groupId = WidgetSpecMapper.stableGroupId(pkg)
            val groupIcon = if (appInfo != null && appInfo.icon > 0) {
                "@${appInfo.icon}"
            } else if (info.icon > 0) {
                "@${info.icon}"
            } else {
                "@0"
            }
            val preview = when {
                info.previewImage > 0 -> "@${info.previewImage}"
                info.icon > 0 -> "@${info.icon}"
                else -> ""
            }
            val desc = if (info.descriptionRes > 0) "@${info.descriptionRes}" else ""
            val resizable = (info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL) != 0

            sizes.forEachIndexed { sizeOrder, size ->
                val type = WidgetSpecMapper.stableTypeId(pkg, cls, size, usedTypes)
                val name = WidgetSpecMapper.formatWidgetName(baseLabel, size, settings.showSizeSuffix)
                val po = instantiatePo(
                    module = module,
                    ctor = poConstructor,
                    groupId = groupId,
                    groupTitle = appLabel,
                    groupIcon = groupIcon,
                    groupOrder = 999,
                    type = type,
                    name = name,
                    desc = desc,
                    preview = preview,
                    previewSw480 = preview,
                    size = size,
                    orderInGroup = widgetIdx * 10 + sizeOrder,
                    packageName = pkg,
                    componentName = cls,
                    category = 5,
                    resizable = resizable,
                    operatingIcon = 1,
                    displayArea = 1,
                    minWidth = info.minWidth,
                    minHeight = info.minHeight,
                    extras = "{\"native_widget\":true}",
                    cardCfgType = 101,
                    priority = 10
                ) ?: return@forEachIndexed
                val wrapper = wrapperConstructor.newInstance(po, info)
                results.add(wrapper)
            }
            widgetIdx++
        }
        return results
    }

    private fun pxToDp(px: Int, density: Float): Int {
        if (px <= 0) return 0
        return (px / density + 0.5f).toInt()
    }

    private fun instantiatePo(
        module: XposedInterface,
        ctor: Constructor<*>,
        groupId: Int,
        groupTitle: String,
        groupIcon: String,
        groupOrder: Int,
        type: Int,
        name: String,
        desc: String,
        preview: String,
        previewSw480: String,
        size: Int,
        orderInGroup: Int,
        packageName: String,
        componentName: String,
        category: Int,
        resizable: Boolean,
        operatingIcon: Int,
        displayArea: Int,
        minWidth: Int,
        minHeight: Int,
        extras: String,
        cardCfgType: Int,
        priority: Int
    ): Any? {
        return try {
            ctor.newInstance(
                groupId,        // 0: groupId: Int
                groupTitle,     // 1: groupTitle: String
                groupIcon,      // 2: groupIcon: String
                groupOrder,     // 3: groupOrder: Int
                type,           // 4: type: Int
                name,           // 5: name: String
                desc,           // 6: desc: String
                preview,        // 7: preview: String
                previewSw480,   // 8: previewSw480: String
                size,           // 9: size: Int (strictly 1, 2, or 3)
                orderInGroup,   // 10: orderInGroup: Int
                packageName,    // 11: packageName: String
                componentName,  // 12: componentName: String
                category,       // 13: category: Int (5 = OperationWidget)
                resizable,      // 14: resizable: Boolean
                operatingIcon,  // 15: operatingIcon: Int
                displayArea,    // 16: displayArea: Int (1 = assistant screen only)
                minWidth,       // 17: minWidth: Int
                minHeight,      // 18: minHeight: Int
                "",             // 19: loadingIcon: String
                "",             // 20: loadingBgIcon: String
                0,              // 21: reservedFlag: Int
                0,              // 22: defaultSubscribed: Int
                1,              // 23: protocol: Int
                "",             // 24: serviceId: String
                "",             // 25: skeletonPicPath: String
                "",             // 26: skeletonDarkPicPath: String
                "",             // 27: loadFailPicPath: String
                "",             // 28: loadFailDp: String
                0,              // 29: showTitle: Int
                extras,         // 30: extras: String
                cardCfgType,    // 31: cardCfgType: Int (101)
                "",             // 32: preShowPkgName: String
                "",             // 33: preShowPkgMinVersion: String
                priority,       // 34: priority: Int (10)
                null            // 35: cardMaintain: CardMaintainVo?
            )
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "instantiatePo failed for $packageName/$componentName: ${t.message}")
            null
        }
    }

    private fun computeFingerprint(items: List<Any>): String {
        val entries = ArrayList<WidgetSpecMapper.WidgetFingerprintEntry>(items.size)
        for (item in items) {
            val po = extractPo(item, null) ?: continue
            entries.add(
                WidgetSpecMapper.WidgetFingerprintEntry(
                    type = invokeIntGetter(po, "getType"),
                    groupId = invokeIntGetter(po, "getGroupId"),
                    groupIcon = invokeStringGetter(po, "getGroupIcon"),
                    name = invokeStringGetter(po, "getName"),
                    desc = invokeStringGetter(po, "getDesc"),
                    preview = invokeStringGetter(po, "getPreview"),
                    size = invokeIntGetter(po, "getSize"),
                    packageName = invokeStringGetter(po, "getPackageName"),
                    componentName = invokeStringGetter(po, "getComponentName"),
                    minWidth = invokeIntGetter(po, "getMinWidth"),
                    minHeight = invokeIntGetter(po, "getMinHeight"),
                    resizable = invokeBooleanGetter(po, "getResizable", "isResizable"),
                    cardCfgType = invokeIntGetter(po, "getCardCfgType")
                )
            )
        }
        return WidgetSpecMapper.computeFingerprint(entries)
    }

    private fun findPoConstructor(poClass: Class<*>): Constructor<*>? {
        return poClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 36 &&
                p[0] == Int::class.javaPrimitiveType &&
                p[1] == String::class.java &&
                p[4] == Int::class.javaPrimitiveType &&
                p[9] == Int::class.javaPrimitiveType &&
                p[11] == String::class.java &&
                p[12] == String::class.java &&
                p[13] == Int::class.javaPrimitiveType &&
                p[14] == Boolean::class.javaPrimitiveType &&
                p[16] == Int::class.javaPrimitiveType &&
                p[31] == Int::class.javaPrimitiveType &&
                p[34] == Int::class.javaPrimitiveType
        }?.apply { isAccessible = true }
    }

    private fun findWrapperConstructor(wrapperClass: Class<*>, poClass: Class<*>): Constructor<*>? {
        return wrapperClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 2 && p[0] == poClass && p[1] == AppWidgetProviderInfo::class.java
        }?.apply { isAccessible = true }
    }

    private fun findConvertToRawMethod(converterClass: Class<*>, poClass: Class<*>): Method? {
        return converterClass.declaredMethods.firstOrNull { m ->
            Modifier.isStatic(m.modifiers) &&
                m.parameterCount == 1 &&
                m.parameterTypes[0] == poClass
        }?.apply { isAccessible = true }
    }

    private fun findEmitMethod(repoClass: Class<*>): Method? {
        return repoClass.declaredMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.parameterCount == 2 &&
                List::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                m.returnType == Void.TYPE
        }?.apply { isAccessible = true }
    }

    private fun findSyncMethod(repoClass: Class<*>): Method? {
        return repoClass.declaredMethods.firstOrNull { m ->
            Modifier.isStatic(m.modifiers) &&
                m.parameterCount == 3 &&
                m.parameterTypes[0] == repoClass &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                m.parameterTypes[2] == Int::class.javaPrimitiveType
        }?.apply { isAccessible = true }
    }

    private fun findMatchedCacheField(repoClass: Class<*>, wrapperClass: Class<*>): Field? {
        val byName = try {
            repoClass.getDeclaredField("h").apply { isAccessible = true }
        } catch (_: NoSuchFieldException) {
            null
        }
        if (byName != null && CopyOnWriteArrayList::class.java.isAssignableFrom(byName.type)) {
            return byName
        }
        val f26938h = try {
            repoClass.getDeclaredField("f26938h").apply { isAccessible = true }
        } catch (_: NoSuchFieldException) {
            null
        }
        if (f26938h != null && CopyOnWriteArrayList::class.java.isAssignableFrom(f26938h.type)) {
            return f26938h
        }
        // Fallback: match generic type parameter containing wrapper class name.
        return repoClass.declaredFields.firstOrNull { f ->
            CopyOnWriteArrayList::class.java.isAssignableFrom(f.type) &&
                f.genericType.toString().contains(wrapperClass.name)
        }?.apply { isAccessible = true }
    }

    private fun findContextLazyField(repoClass: Class<*>): Field? {
        for (name in listOf("f26931a", "a")) {
            try {
                return repoClass.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
            }
        }
        return null
    }

    private fun resolveRepoContext(repo: Any, contextField: Field?): Context? {
        if (contextField != null) {
            try {
                val raw = contextField.get(repo)
                val unwrapped = unwrapLazy(raw)
                if (unwrapped is Context) return unwrapped
            } catch (_: Throwable) {
            }
        }
        for (field in repo.javaClass.declaredFields) {
            if (CopyOnWriteArrayList::class.java.isAssignableFrom(field.type)) continue
            try {
                field.isAccessible = true
                val raw = field.get(repo) ?: continue
                if (raw is Context) return raw
                val unwrapped = unwrapLazy(raw)
                if (unwrapped is Context) return unwrapped
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun unwrapLazy(obj: Any?): Any? {
        if (obj == null) return null
        return try {
            val getter = obj.javaClass.methods.firstOrNull { m ->
                m.name == "getValue" && m.parameterCount == 0
            }
            if (getter != null) getter.invoke(obj) else obj
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractPo(wrapper: Any, poClass: Class<*>?): Any? {
        val wrapperClass = wrapper.javaClass
        poFieldCache[wrapperClass]?.let { cached ->
            return try {
                cached.get(wrapper)
            } catch (_: Throwable) {
                null
            }
        }
        if (poFieldMissing.contains(wrapperClass)) return null

        val found = wrapperClass.declaredFields.firstOrNull { field ->
            if (poClass == null) {
                field.type.name == PO_CLASS
            } else {
                field.type == poClass
            }
        }?.apply { isAccessible = true }

        if (found != null) {
            poFieldCache.putIfAbsent(wrapperClass, found)
            return try {
                found.get(wrapper)
            } catch (_: Throwable) {
                null
            }
        }
        poFieldMissing.add(wrapperClass)
        return null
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

    private fun invokeStringGetter(target: Any, methodName: String): String {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return ""
        return try {
            (method.invoke(target) as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun invokeIntGetter(target: Any, methodName: String): Int {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return 0
        return try {
            (method.invoke(target) as? Int) ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun invokeBooleanGetter(target: Any, vararg methodNames: String): Boolean {
        val clazz = target.javaClass
        for (name in methodNames) {
            val method = findNoArgMethod(clazz, name) ?: continue
            return try {
                (method.invoke(target) as? Boolean) ?: false
            } catch (_: Throwable) {
                false
            }
        }
        return false
    }
}
