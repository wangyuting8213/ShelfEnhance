package com.shelfenhance.coloros.xposed.assistant

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.util.TypedValue
import android.view.View
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared reflection caches and lightweight Android UI utilities used by the
 * modularized AssistantScreen hooks.
 */
internal object ReflectionCache {
    private val noArgMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Method>()
    private val missingNoArgMethods = ConcurrentHashMap.newKeySet<Pair<Class<*>, String>>()
    private val oneIntMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Method>()
    private val missingOneIntMethods = ConcurrentHashMap.newKeySet<Pair<Class<*>, String>>()
    private val prefixMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Method>()
    private val missingPrefixMethods = ConcurrentHashMap.newKeySet<Pair<Class<*>, String>>()

    fun findNoArgMethod(clazz: Class<*>, methodName: String): Method? {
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

    fun findOneIntMethod(clazz: Class<*>, methodName: String): Method? {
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

    fun findNoArgMethodByPrefix(clazz: Class<*>, prefix: String): Method? {
        val key = clazz to prefix
        prefixMethodCache[key]?.let { return it }
        if (missingPrefixMethods.contains(key)) return null
        val found = clazz.methods.firstOrNull { m ->
            m.parameterCount == 0 && (m.name == prefix || m.name.startsWith("$prefix\$"))
        }
        if (found != null) {
            prefixMethodCache.putIfAbsent(key, found)
        } else {
            missingPrefixMethods.add(key)
        }
        return found
    }

    fun invokeInt(target: Any, methodName: String): Int {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return 0
        return try {
            (method.invoke(target) as? Int) ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    fun invokeString(target: Any, methodName: String): String {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return ""
        return try {
            (method.invoke(target) as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun invokeAny(target: Any, methodName: String): Any? {
        val method = findNoArgMethod(target.javaClass, methodName) ?: return null
        return try {
            method.invoke(target)
        } catch (_: Throwable) {
            null
        }
    }

    fun findCardParamInfo(containerView: View, resolvedMethodName: String?): Any? {
        if (!resolvedMethodName.isNullOrEmpty()) {
            invokeAny(containerView, resolvedMethodName)?.let { return it }
        }
        val method = findNoArgMethodByPrefix(containerView.javaClass, "getCardParamInfo") ?: return null
        return try {
            method.invoke(containerView)
        } catch (_: Throwable) {
            null
        }
    }

    fun findEngineContentView(view: View, resolvedMethodName: String?): Any? {
        if (!resolvedMethodName.isNullOrEmpty()) {
            invokeAny(view, resolvedMethodName)?.let { return it }
        }
        val method = findNoArgMethodByPrefix(view.javaClass, "getEngineContentView") ?: return null
        return try {
            method.invoke(view)
        } catch (_: Throwable) {
            null
        }
    }

    fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        var depth = 0
        while (ctx is ContextWrapper && depth < 12) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
            depth++
        }
        return ctx as? Activity
    }

    fun isNightMode(ctx: Context): Boolean {
        return (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun isChineseLocale(ctx: Context): Boolean {
        return try {
            val locales = ctx.resources.configuration.locales
            if (locales.isEmpty) return true
            locales[0].language.equals("zh", ignoreCase = true)
        } catch (_: Throwable) {
            true
        }
    }

    fun dp(ctx: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            ctx.resources.displayMetrics
        ).toInt()
    }
}
