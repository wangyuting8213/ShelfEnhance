package com.shelfenhance.coloros.xposed.symbols

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.ApplicationInfo
import android.os.UserHandle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.WildcardType
import java.util.concurrent.CopyOnWriteArrayList

data class UmsRepositorySymbols(
    val repoClass: Class<*>,
    val poClass: Class<*>,
    val wrapperClass: Class<*>,
    val converterClass: Class<*>,
    val poConstructor: Constructor<*>,
    val wrapperConstructor: Constructor<*>,
    val convertToRawMethod: Method,
    val emitMethod: Method,
    val syncMethod: Method,
    val cacheField: Field,
    val contextField: Field?
)

data class UmsResolvedSymbols(
    val featureOptionMethod: Method?,
    val widgetManagerCompatMethod: Method?,
    val repository: UmsRepositorySymbols?
)

/**
 * Three-tier symbol resolver for `com.oplus.pantanal.ums`:
 * 1. Version-keyed cache under `no_backup/`
 * 2. Structural fast-path using generic metadata & ColorOS 17 defaults (no DexKit .so load)
 * 3. Lazy DexKit 2.3.1 fallback when an OTA / OxygenOS build renames obfuscated classes
 */
object UmsSymbolResolver {
    private const val TAG = "ShelfEnhance-UmsSym"

    private const val REPO_CLASS =
        "com.oplus.ums.card.configuration.widget.repository.OperationWidgetConfigRepository"
    private const val PO_CLASS =
        "com.oplus.ums.card.configuration.widget.data.OperationWidgetConfigPO"
    private const val FEATURE_OPTION_CLASS =
        "com.oplus.ums.card.common.variable.FeatureOption"
    private const val WIDGET_MANAGER_COMPAT_CLASS =
        "com.oplus.ums.card.configuration.widget.AppWidgetManagerCompat"

    private const val DEFAULT_WRAPPER_CLASS =
        "com.oplus.ums.card.configuration.widget.data.i"
    private const val DEFAULT_CONVERTER_CLASS =
        "com.oplus.ums.card.configuration.data.convert.m"
    private const val DEFAULT_FEATURE_OPTION_METHOD = "d"

    private const val KEY_WRAPPER_CLASS = "wrapper_class"
    private const val KEY_CONVERTER_CLASS = "converter_class"
    private const val KEY_FEATURE_OPTION_METHOD = "feature_option_method"

    fun resolve(
        module: XposedInterface,
        cl: ClassLoader,
        appInfo: ApplicationInfo?
    ): UmsResolvedSymbols {
        val cache = TargetSymbolCache("ums", appInfo)
        val cached = cache.load()
        val updated = LinkedHashMap<String, String>(cached)

        val featureOptionMethod = resolveFeatureOptionMethod(cl, cached[KEY_FEATURE_OPTION_METHOD])
        if (featureOptionMethod != null) {
            updated[KEY_FEATURE_OPTION_METHOD] = featureOptionMethod.name
        }

        val widgetManagerCompatMethod = resolveWidgetManagerCompatMethod(cl)

        val repoClass = loadClassOrNull(cl, REPO_CLASS)
        val poClass = loadClassOrNull(cl, PO_CLASS)
        if (repoClass == null || poClass == null) {
            module.log(Log.INFO, TAG, "UMS repo/PO class not found in current process")
            saveIfChanged(cache, cached, updated)
            return UmsResolvedSymbols(featureOptionMethod, widgetManagerCompatMethod, null)
        }

        var wrapperClass = resolveWrapperFromRepoGenerics(repoClass, poClass, cl)
            ?: cached[KEY_WRAPPER_CLASS]?.let { loadClassOrNull(cl, it) }
                ?.takeIf { findWrapperConstructor(it, poClass) != null }
            ?: loadClassOrNull(cl, DEFAULT_WRAPPER_CLASS)
                ?.takeIf { findWrapperConstructor(it, poClass) != null }

        var converterClass = cached[KEY_CONVERTER_CLASS]?.let { loadClassOrNull(cl, it) }
            ?.takeIf { findConvertToRawMethod(it, poClass) != null }
            ?: loadClassOrNull(cl, DEFAULT_CONVERTER_CLASS)
                ?.takeIf { findConvertToRawMethod(it, poClass) != null }

        if (wrapperClass == null || converterClass == null) {
            module.log(
                Log.INFO,
                TAG,
                "Fast-path incomplete (wrapper=${wrapperClass != null}, converter=${converterClass != null}), running DexKit fallback"
            )
            DexKitHelper.withBridge(module, TAG, cache.apkPath) { bridge ->
                if (wrapperClass == null) {
                    val foundWrappers = bridge.findClass {
                        searchPackages("com.oplus.ums")
                        matcher {
                            addMethod {
                                name("<init>")
                                paramTypes(PO_CLASS, AppWidgetProviderInfo::class.java.name)
                            }
                        }
                    }
                    wrapperClass = foundWrappers.asSequence()
                        .mapNotNull { loadClassOrNull(cl, it.name) }
                        .firstOrNull { findWrapperConstructor(it, poClass) != null }
                }
                if (converterClass == null) {
                    val foundConverters = bridge.findMethod {
                        searchPackages("com.oplus.ums")
                        matcher {
                            modifiers(Modifier.STATIC)
                            paramTypes(PO_CLASS)
                        }
                    }
                    converterClass = foundConverters.asSequence()
                        .map { it.className }
                        .distinct()
                        .filter { it != REPO_CLASS && it != PO_CLASS }
                        .mapNotNull { loadClassOrNull(cl, it) }
                        .firstOrNull { findConvertToRawMethod(it, poClass) != null }
                }
            }
        }

        if (wrapperClass != null) {
            updated[KEY_WRAPPER_CLASS] = wrapperClass!!.name
        }
        if (converterClass != null) {
            updated[KEY_CONVERTER_CLASS] = converterClass!!.name
        }
        saveIfChanged(cache, cached, updated)

        val poConstructor = findPoConstructor(poClass)
        val wrapperConstructor = wrapperClass?.let { findWrapperConstructor(it, poClass) }
        val convertToRawMethod = converterClass?.let { findConvertToRawMethod(it, poClass) }
        val emitMethod = findEmitMethod(repoClass)
        val syncMethod = findSyncMethod(repoClass)
        val cacheField = wrapperClass?.let { findMatchedCacheField(repoClass, it) }
        val contextField = findContextLazyField(repoClass)

        val repository = if (
            wrapperClass != null &&
            converterClass != null &&
            poConstructor != null &&
            wrapperConstructor != null &&
            convertToRawMethod != null &&
            emitMethod != null &&
            syncMethod != null &&
            cacheField != null
        ) {
            module.log(
                Log.INFO,
                TAG,
                "resolved UMS symbols: wrapper=${wrapperClass!!.name}, converter=${converterClass!!.name}, cacheField=${cacheField.name}"
            )
            UmsRepositorySymbols(
                repoClass = repoClass,
                poClass = poClass,
                wrapperClass = wrapperClass!!,
                converterClass = converterClass!!,
                poConstructor = poConstructor,
                wrapperConstructor = wrapperConstructor,
                convertToRawMethod = convertToRawMethod,
                emitMethod = emitMethod,
                syncMethod = syncMethod,
                cacheField = cacheField,
                contextField = contextField
            )
        } else {
            module.log(
                Log.ERROR,
                TAG,
                "missing UMS symbol: wrapper=$wrapperClass, converter=$converterClass, " +
                    "poCtor=$poConstructor, wrapCtor=$wrapperConstructor, conv=$convertToRawMethod, " +
                    "emit=$emitMethod, sync=$syncMethod, cache=$cacheField"
            )
            null
        }

        return UmsResolvedSymbols(
            featureOptionMethod = featureOptionMethod,
            widgetManagerCompatMethod = widgetManagerCompatMethod,
            repository = repository
        )
    }

    private fun resolveFeatureOptionMethod(cl: ClassLoader, cachedName: String?): Method? {
        val clazz = loadClassOrNull(cl, FEATURE_OPTION_CLASS) ?: return null
        val candidates = listOfNotNull(cachedName, DEFAULT_FEATURE_OPTION_METHOD).distinct()
        for (name in candidates) {
            try {
                val m = clazz.getDeclaredMethod(name)
                if (m.returnType == Boolean::class.javaPrimitiveType) {
                    return m.apply { isAccessible = true }
                }
            } catch (_: NoSuchMethodException) {
            }
        }
        return null
    }

    private fun resolveWidgetManagerCompatMethod(cl: ClassLoader): Method? {
        val clazz = loadClassOrNull(cl, WIDGET_MANAGER_COMPAT_CLASS) ?: return null
        return clazz.declaredMethods.firstOrNull { m ->
            m.parameterCount == 2 &&
                m.parameterTypes[0] == String::class.java &&
                m.parameterTypes[1] == UserHandle::class.java &&
                ArrayList::class.java.isAssignableFrom(m.returnType)
        }?.apply { isAccessible = true }
    }

    private fun resolveWrapperFromRepoGenerics(
        repoClass: Class<*>,
        poClass: Class<*>,
        cl: ClassLoader
    ): Class<*>? {
        for (field in repoClass.declaredFields) {
            if (!CopyOnWriteArrayList::class.java.isAssignableFrom(field.type)) continue
            val generic = field.genericType as? ParameterizedType ?: continue
            val firstArg = generic.actualTypeArguments.firstOrNull() ?: continue
            val elementClass = when (firstArg) {
                is Class<*> -> firstArg
                is WildcardType -> (firstArg.upperBounds.firstOrNull() as? Class<*>)
                else -> loadClassOrNull(cl, firstArg.toString())
            } ?: continue
            if (findWrapperConstructor(elementClass, poClass) != null) {
                return elementClass
            }
        }
        return null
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
        for (name in listOf("h", "f26938h")) {
            val f = try {
                repoClass.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                null
            }
            if (f != null && CopyOnWriteArrayList::class.java.isAssignableFrom(f.type)) {
                return f
            }
        }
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

    private fun saveIfChanged(
        cache: TargetSymbolCache,
        previous: Map<String, String>,
        updated: Map<String, String>
    ) {
        if (updated.isNotEmpty() && updated != previous) {
            cache.save(updated)
        }
    }

    private fun loadClassOrNull(cl: ClassLoader, className: String): Class<*>? {
        return try {
            Class.forName(className, false, cl)
        } catch (_: Throwable) {
            null
        }
    }
}
