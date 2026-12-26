package com.shelfenhance.coloros.xposed.assistant

import android.content.Context
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import com.shelfenhance.coloros.config.RemoteConfigReader
import com.shelfenhance.coloros.core.WidgetSpecMapper
import com.shelfenhance.coloros.xposed.symbols.AssistantResolvedSymbols
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * Fixes missing gray placeholder icons for `android.resource://` adaptive-icon XMLs
 * in Glide's `RequestManager.load(String)` pipeline inside the card store.
 */
internal object GlideIconHook {
    private const val TAG = "ShelfEnhance-Glide"
    private const val GLIDE_REQUEST_MANAGER_CLASS = "com.bumptech.glide.RequestManager"
    private const val ANDROID_RESOURCE_PREFIX = "android.resource://"

    private sealed class GlideResourceAction {
        data class AppIcon(val pkg: String) : GlideResourceAction()
        data object XmlUri : GlideResourceAction()
        data object Passthrough : GlideResourceAction()
    }

    private val actionCache = LruCache<String, GlideResourceAction>(512)

    fun install(module: XposedInterface, cl: ClassLoader, symbols: AssistantResolvedSymbols) {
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
            val appIconFactoryMethod = symbols.colorOsAppIconFactoryMethod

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
                        when (val action = resolveGlideResourceAction(context, url, ref)) {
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

    private fun resolveGlideResourceAction(
        context: Context,
        url: String,
        ref: WidgetSpecMapper.AndroidResourceRef?
    ): GlideResourceAction {
        synchronized(actionCache) {
            actionCache.get(url)?.let { return it }
        }
        if (ref == null) {
            val action = GlideResourceAction.Passthrough
            synchronized(actionCache) {
                actionCache.put(url, action)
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

        synchronized(actionCache) {
            actionCache.put(url, action)
        }
        return action
    }
}
