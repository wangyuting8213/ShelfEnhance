package com.shelfenhance.coloros.xposed.symbols

import android.appwidget.AppWidgetHost
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import io.github.libxposed.api.XposedInterface
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

data class AssistantResolvedSymbols(
    val cardInfoClass: Class<*>?,
    val storeCardInfoClass: Class<*>?,
    val hostViewClass: Class<*>?,
    val cardStoreViewClass: Class<*>?,
    val configureActivityClass: Class<*>?,
    val operationWidgetHostClass: Class<*>?,
    val containerClass: Class<*>?,
    val cardParamInfoMethodName: String?,
    val engineContentViewMethodName: String?,
    val popupItemClass: Class<*>?,
    val popupEllipsizeClass: Class<*>?,
    val popupItemCtor: Constructor<*>?,
    val popupMenuTargetClass: Class<*>?,
    val popupContainerField: Field?,
    val popupMenuMethod: Method?,
    val colorOsAppIconFactoryMethod: Method?
)

/**
 * Three-tier symbol resolver for `com.coloros.assistantscreen`:
 * 1. Version-keyed cache under `no_backup/`
 * 2. Fast-path structural validation against known ColorOS 17 names (zero DexKit .so load)
 * 3. Lazy DexKit 2.3.1 fallback for future ColorOS OTA / OxygenOS builds
 *
 * Kotlin internal method names (`getCardParamInfo$*`, `getEngineContentView$*`) are always
 * matched by prefix and return type rather than a flavor-specific suffix.
 */
object AssistantSymbolResolver {
    private const val TAG = "ShelfEnhance-AsSym"

    private const val CARD_INFO_CLASS = "com.oplus.assistantscreen.cardcontainer.model.CardInfo"
    private const val STORE_CARD_INFO_CLASS = "com.oplus.assistantscreen.cardcontainer.model.StoreCardInfo"
    private const val HOST_VIEW_CLASS =
        "com.oplus.assistantscreen.cardcontainer.engine.widget.OperationWidgetHostView"
    private const val CARD_STORE_VIEW_CLASS =
        "com.oplus.assistantscreen.cardcontainer.ui.CardStoreCardView"
    private const val CONFIGURE_ACTIVITY_CLASS =
        "com.oplus.assistantscreen.operationwidget.OperationWidgetConfigureActivity"
    private const val POPUP_ELLIPSIZE_CLASS =
        "com.oplus.mainpage.interfaces.ui.popup.PopupTextEllipsize"

    private const val DEFAULT_OPERATION_WIDGET_HOST_CLASS = "ya0.a"
    private const val DEFAULT_CONTAINER_CLASS = "com.oplus.assistantscreen.cardcontainer.ui.y"
    private const val DEFAULT_EXTEND_EFFECTS_CLASS =
        "com.oplus.assistantscreen.cardcontainer.ui.extendEffects.c"
    private const val DEFAULT_POPUP_ITEM_CLASS = "nu0.d"
    private const val DEFAULT_COLOROS_APP_ICON_HELPER_CLASS = "com.coloros.common.utils.h4"

    private const val KEY_WIDGET_HOST_CLASS = "operation_widget_host_class"
    private const val KEY_CONTAINER_CLASS = "container_class"
    private const val KEY_CARD_PARAM_METHOD = "card_param_method"
    private const val KEY_ENGINE_VIEW_METHOD = "engine_view_method"
    private const val KEY_POPUP_ITEM_CLASS = "popup_item_class"
    private const val KEY_POPUP_MENU_CLASS = "popup_menu_class"
    private const val KEY_APP_ICON_HELPER_CLASS = "app_icon_helper_class"

    private data class PopupMenuTarget(
        val targetClass: Class<*>,
        val containerField: Field,
        val menuMethod: Method
    )

    fun resolve(
        module: XposedInterface,
        cl: ClassLoader,
        appInfo: ApplicationInfo?
    ): AssistantResolvedSymbols {
        val cache = TargetSymbolCache("assistant", appInfo)
        val cached = cache.load()
        val updated = LinkedHashMap<String, String>(cached)

        val cardInfoClass = loadClassOrNull(cl, CARD_INFO_CLASS)
        val storeCardInfoClass = loadClassOrNull(cl, STORE_CARD_INFO_CLASS)
        val hostViewClass = loadClassOrNull(cl, HOST_VIEW_CLASS)
        val cardStoreViewClass = loadClassOrNull(cl, CARD_STORE_VIEW_CLASS)
        val configureActivityClass = loadClassOrNull(cl, CONFIGURE_ACTIVITY_CLASS)
        val popupEllipsizeClass = loadClassOrNull(cl, POPUP_ELLIPSIZE_CLASS)

        var operationWidgetHostClass = resolveFirstValidClass(
            cl,
            listOfNotNull(cached[KEY_WIDGET_HOST_CLASS], DEFAULT_OPERATION_WIDGET_HOST_CLASS)
        ) { isOperationWidgetHostClass(it) }

        var containerClass = resolveFirstValidClass(
            cl,
            listOfNotNull(cached[KEY_CONTAINER_CLASS], DEFAULT_CONTAINER_CLASS)
        ) { findCardParamInfoMethodName(it, cardInfoClass) != null }

        var popupItemClass = if (popupEllipsizeClass != null) {
            resolveFirstValidClass(
                cl,
                listOfNotNull(cached[KEY_POPUP_ITEM_CLASS], DEFAULT_POPUP_ITEM_CLASS)
            ) { findPopupItemConstructor(it, popupEllipsizeClass) != null }
        } else {
            null
        }

        var popupMenuTarget = if (containerClass != null) {
            cached[KEY_POPUP_MENU_CLASS]
                ?.let { loadClassOrNull(cl, it) }
                ?.let { matchPopupMenuTarget(it, containerClass!!) }
                ?: findPopupMenuTargetInOuter(cl, DEFAULT_EXTEND_EFFECTS_CLASS, containerClass!!)
        } else {
            null
        }

        var colorOsAppIconHelperClass = resolveFirstValidClass(
            cl,
            listOfNotNull(cached[KEY_APP_ICON_HELPER_CLASS], DEFAULT_COLOROS_APP_ICON_HELPER_CLASS)
        ) { findColorOsAppIconFactory(it) != null }

        val needsDexKit = operationWidgetHostClass == null ||
            containerClass == null ||
            (popupEllipsizeClass != null && popupItemClass == null) ||
            (containerClass != null && popupMenuTarget == null) ||
            colorOsAppIconHelperClass == null

        if (needsDexKit) {
            module.log(
                Log.INFO,
                TAG,
                "Fast-path incomplete (host=${operationWidgetHostClass != null}, container=${containerClass != null}, " +
                    "popupItem=${popupItemClass != null}, popupMenu=${popupMenuTarget != null}, " +
                    "iconHelper=${colorOsAppIconHelperClass != null}), running DexKit fallback"
            )
            DexKitHelper.withBridge(module, TAG, cache.apkPath) { bridge ->
                if (operationWidgetHostClass == null) {
                    val found = bridge.findClass {
                        matcher {
                            superClass(AppWidgetHost::class.java.name)
                            addMethod {
                                name("deleteAppWidgetId")
                                paramTypes("int")
                            }
                        }
                    }
                    operationWidgetHostClass = found.asSequence()
                        .mapNotNull { loadClassOrNull(cl, it.name) }
                        .firstOrNull { isOperationWidgetHostClass(it) }
                }

                if (containerClass == null) {
                    val found = bridge.findClass {
                        searchPackages("com.oplus.assistantscreen")
                        matcher {
                            addMethod {
                                name("getCardParamInfo", StringMatchType.StartsWith)
                                paramTypes()
                            }
                        }
                    }
                    containerClass = found.asSequence()
                        .mapNotNull { loadClassOrNull(cl, it.name) }
                        .firstOrNull { findCardParamInfoMethodName(it, cardInfoClass) != null }
                }

                if (popupEllipsizeClass != null && popupItemClass == null) {
                    val found = bridge.findClass {
                        matcher {
                            addMethod {
                                name("<init>")
                                paramTypes(
                                    Drawable::class.java.name,
                                    String::class.java.name,
                                    "int",
                                    POPUP_ELLIPSIZE_CLASS,
                                    "int",
                                    null,
                                    null,
                                    null,
                                    View.OnClickListener::class.java.name
                                )
                            }
                        }
                    }
                    popupItemClass = found.asSequence()
                        .mapNotNull { loadClassOrNull(cl, it.name) }
                        .firstOrNull { findPopupItemConstructor(it, popupEllipsizeClass) != null }
                }

                val resolvedContainer = containerClass
                if (resolvedContainer != null && popupMenuTarget == null) {
                    val found = bridge.findClass {
                        searchPackages("com.oplus.assistantscreen")
                        matcher {
                            addFieldForType(resolvedContainer.name)
                            addMethod {
                                paramTypes()
                                returnType(List::class.java.name)
                            }
                        }
                    }
                    popupMenuTarget = found.asSequence()
                        .mapNotNull { loadClassOrNull(cl, it.name) }
                        .mapNotNull { matchPopupMenuTarget(it, resolvedContainer) }
                        .firstOrNull()
                }

                if (colorOsAppIconHelperClass == null) {
                    val found = bridge.findMethod {
                        searchPackages("com.coloros", "com.oplus")
                        matcher {
                            modifiers(Modifier.STATIC)
                            paramTypes(
                                Context::class.java.name,
                                "int",
                                String::class.java.name,
                                String::class.java.name
                            )
                        }
                    }
                    colorOsAppIconHelperClass = found.asSequence()
                        .map { it.className }
                        .distinct()
                        .mapNotNull { loadClassOrNull(cl, it) }
                        .firstOrNull { findColorOsAppIconFactory(it) != null }
                }
            }
        }

        val cardParamInfoMethodName = containerClass?.let {
            cached[KEY_CARD_PARAM_METHOD]
                ?.takeIf { name -> isValidNoArgMethod(it, name, cardInfoClass) }
                ?: findCardParamInfoMethodName(it, cardInfoClass)
        }
        val engineContentViewMethodName = containerClass?.let {
            cached[KEY_ENGINE_VIEW_METHOD]
                ?.takeIf { name -> isValidNoArgMethod(it, name, View::class.java) }
                ?: findEngineContentViewMethodName(it)
        }
        val popupItemCtor = if (popupItemClass != null && popupEllipsizeClass != null) {
            findPopupItemConstructor(popupItemClass!!, popupEllipsizeClass)
        } else {
            null
        }
        val colorOsAppIconFactoryMethod = colorOsAppIconHelperClass?.let { findColorOsAppIconFactory(it) }

        operationWidgetHostClass?.let { updated[KEY_WIDGET_HOST_CLASS] = it.name }
        containerClass?.let { updated[KEY_CONTAINER_CLASS] = it.name }
        cardParamInfoMethodName?.let { updated[KEY_CARD_PARAM_METHOD] = it }
        engineContentViewMethodName?.let { updated[KEY_ENGINE_VIEW_METHOD] = it }
        popupItemClass?.let { updated[KEY_POPUP_ITEM_CLASS] = it.name }
        popupMenuTarget?.targetClass?.let { updated[KEY_POPUP_MENU_CLASS] = it.name }
        colorOsAppIconHelperClass?.let { updated[KEY_APP_ICON_HELPER_CLASS] = it.name }
        if (updated.isNotEmpty() && updated != cached) {
            cache.save(updated)
        }

        module.log(
            Log.INFO,
            TAG,
            "resolved assistant symbols: host=${operationWidgetHostClass?.name}, " +
                "container=${containerClass?.name}, cardParam=$cardParamInfoMethodName, " +
                "engineView=$engineContentViewMethodName, popupItem=${popupItemClass?.name}, " +
                "popupMenu=${popupMenuTarget?.targetClass?.name}, iconHelper=${colorOsAppIconHelperClass?.name}"
        )

        return AssistantResolvedSymbols(
            cardInfoClass = cardInfoClass,
            storeCardInfoClass = storeCardInfoClass,
            hostViewClass = hostViewClass,
            cardStoreViewClass = cardStoreViewClass,
            configureActivityClass = configureActivityClass,
            operationWidgetHostClass = operationWidgetHostClass,
            containerClass = containerClass,
            cardParamInfoMethodName = cardParamInfoMethodName,
            engineContentViewMethodName = engineContentViewMethodName,
            popupItemClass = popupItemClass,
            popupEllipsizeClass = popupEllipsizeClass,
            popupItemCtor = popupItemCtor,
            popupMenuTargetClass = popupMenuTarget?.targetClass,
            popupContainerField = popupMenuTarget?.containerField,
            popupMenuMethod = popupMenuTarget?.menuMethod,
            colorOsAppIconFactoryMethod = colorOsAppIconFactoryMethod
        )
    }

    private fun isOperationWidgetHostClass(clazz: Class<*>): Boolean {
        if (!AppWidgetHost::class.java.isAssignableFrom(clazz)) return false
        return try {
            clazz.getDeclaredMethod("deleteAppWidgetId", Int::class.javaPrimitiveType)
            true
        } catch (_: NoSuchMethodException) {
            false
        }
    }

    private fun findCardParamInfoMethodName(clazz: Class<*>, cardInfoClass: Class<*>?): String? {
        return clazz.methods.firstOrNull { m ->
            m.parameterCount == 0 &&
                (m.name == "getCardParamInfo" || m.name.startsWith("getCardParamInfo\$")) &&
                (if (cardInfoClass != null) cardInfoClass.isAssignableFrom(m.returnType) else m.returnType != Void.TYPE)
        }?.name
    }

    private fun findEngineContentViewMethodName(clazz: Class<*>): String? {
        return clazz.methods.firstOrNull { m ->
            m.parameterCount == 0 &&
                (m.name == "getEngineContentView" || m.name.startsWith("getEngineContentView\$")) &&
                View::class.java.isAssignableFrom(m.returnType)
        }?.name
    }

    private fun isValidNoArgMethod(clazz: Class<*>, name: String, expectedReturn: Class<*>?): Boolean {
        return try {
            val m = clazz.getMethod(name)
            m.parameterCount == 0 &&
                (if (expectedReturn != null) expectedReturn.isAssignableFrom(m.returnType) else m.returnType != Void.TYPE)
        } catch (_: NoSuchMethodException) {
            false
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

    private fun findPopupMenuTargetInOuter(
        cl: ClassLoader,
        outerName: String,
        containerClass: Class<*>
    ): PopupMenuTarget? {
        val outerClass = loadClassOrNull(cl, outerName) ?: return null
        for (inner in outerClass.declaredClasses) {
            matchPopupMenuTarget(inner, containerClass)?.let { return it }
        }
        return null
    }

    private fun matchPopupMenuTarget(
        candidate: Class<*>,
        containerClass: Class<*>
    ): PopupMenuTarget? {
        val containerField = candidate.declaredFields.firstOrNull { f ->
            f.type == containerClass
        } ?: return null
        val menuMethod = candidate.declaredMethods.firstOrNull { m ->
            m.parameterCount == 0 && List::class.java.isAssignableFrom(m.returnType)
        } ?: return null
        return PopupMenuTarget(
            targetClass = candidate,
            containerField = containerField.apply { isAccessible = true },
            menuMethod = menuMethod.apply { isAccessible = true }
        )
    }

    private fun findColorOsAppIconFactory(helperClass: Class<*>): Method? {
        return helperClass.declaredMethods.firstOrNull { m ->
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
    }

    private fun resolveFirstValidClass(
        cl: ClassLoader,
        names: List<String>,
        validator: (Class<*>) -> Boolean
    ): Class<*>? {
        for (name in names.distinct()) {
            val clazz = loadClassOrNull(cl, name) ?: continue
            if (validator(clazz)) return clazz
        }
        return null
    }

    private fun loadClassOrNull(cl: ClassLoader, className: String): Class<*>? {
        return try {
            Class.forName(className, false, cl)
        } catch (_: Throwable) {
            null
        }
    }
}
