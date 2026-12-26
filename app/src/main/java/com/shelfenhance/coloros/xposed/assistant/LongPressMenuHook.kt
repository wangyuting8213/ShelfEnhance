package com.shelfenhance.coloros.xposed.assistant

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.view.View
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.config.RemoteConfigReader
import com.shelfenhance.coloros.xposed.symbols.AssistantResolvedSymbols
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor

/**
 * Injects "Adjust height" and "Reconfigure" items into the Shelf long-press menu
 * and guards `OperationWidgetConfigureActivity.onActivityResult` against deleting
 * an existing widget when reconfiguration is canceled.
 */
internal object LongPressMenuHook {
    private const val TAG = "ShelfEnhance-Menu"

    fun install(module: XposedInterface, symbols: AssistantResolvedSymbols) {
        hookLongPressPopupMenu(module, symbols)
        hookConfigureActivityResult(module, symbols.configureActivityClass)
    }

    private fun hookLongPressPopupMenu(module: XposedInterface, symbols: AssistantResolvedSymbols) {
        val targetClass = symbols.popupMenuTargetClass
        val containerField = symbols.popupContainerField
        val menuMethod = symbols.popupMenuMethod
        val popupItemClass = symbols.popupItemClass
        val popupItemCtor = symbols.popupItemCtor
        val ellipsizeClass = symbols.popupEllipsizeClass

        if (
            targetClass == null ||
            containerField == null ||
            menuMethod == null ||
            popupItemClass == null ||
            popupItemCtor == null ||
            ellipsizeClass == null
        ) {
            module.log(
                Log.WARN,
                TAG,
                "popup menu symbols incomplete (target=$targetClass, item=$popupItemClass, ctor=$popupItemCtor)"
            )
            return
        }

        try {
            module.hook(menuMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val res = chain.proceed()
                    if (!RemoteConfigReader.read().enabled) return@intercept res
                    val thisObj = chain.thisObject ?: return@intercept res
                    val containerView = (containerField.get(thisObj) as? View) ?: return@intercept res
                    val cardInfo = ReflectionCache.findCardParamInfo(
                        containerView,
                        symbols.cardParamInfoMethodName
                    ) ?: return@intercept res

                    val category = ReflectionCache.invokeInt(cardInfo, "getCardCategory")
                    val widgetId = ReflectionCache.invokeInt(cardInfo, "getAppWidgetId")
                    val mainArea = ReflectionCache.invokeInt(cardInfo, "getMainPageArea")
                    if (category != 5 || widgetId <= 0 || mainArea != 0) return@intercept res

                    @Suppress("UNCHECKED_CAST")
                    val originalList = res as? List<Any?>
                    val items = if (originalList != null) ArrayList(originalList) else ArrayList()

                    val template = items.firstOrNull { it != null && popupItemClass.isInstance(it) }
                    val groupId = extractTemplateGroupId(template)
                    val ellipsize = extractTemplateEllipsize(template, ellipsizeClass) ?: return@intercept res

                    val ctx = containerView.context
                    val zh = ReflectionCache.isChineseLocale(ctx)
                    val editIcon = findDrawableByName(ctx, "popup_edit")
                    val resizeItem = createPopupItem(
                        module = module,
                        ctor = popupItemCtor,
                        icon = editIcon,
                        title = if (zh) "调整高度" else "Adjust height",
                        groupId = groupId,
                        ellipsize = ellipsize,
                        funType = "xposed_resize",
                        listener = View.OnClickListener {
                            WidgetHeightHook.showHeightDialog(module, containerView, cardInfo, widgetId, symbols)
                        }
                    )

                    val awm = AppWidgetManager.getInstance(ctx)
                    val providerInfo = try {
                        awm?.getAppWidgetInfo(widgetId)
                    } catch (_: Throwable) {
                        null
                    }
                    val configureActivityClass = symbols.configureActivityClass
                    val reconfigureItem = if (providerInfo?.configure != null && configureActivityClass != null) {
                        createPopupItem(
                            module = module,
                            ctor = popupItemCtor,
                            icon = editIcon,
                            title = if (zh) "重新配置" else "Reconfigure",
                            groupId = groupId,
                            ellipsize = ellipsize,
                            funType = "xposed_reconfigure",
                            listener = View.OnClickListener {
                                launchReconfigure(module, ctx, configureActivityClass, awm, cardInfo, widgetId)
                            }
                        )
                    } else {
                        null
                    }

                    // Insert custom items right before the last item (typically "移除" / "Remove").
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

    private fun hookConfigureActivityResult(module: XposedInterface, activityClass: Class<*>?) {
        if (activityClass == null) {
            module.log(Log.WARN, TAG, "OperationWidgetConfigureActivity missing, skipping result guard")
            return
        }
        try {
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

    private fun launchReconfigure(
        module: XposedInterface,
        ctx: Context,
        activityClass: Class<*>,
        awm: AppWidgetManager?,
        cardInfo: Any,
        widgetId: Int
    ) {
        try {
            val options = try {
                awm?.getAppWidgetOptions(widgetId) ?: Bundle()
            } catch (_: Throwable) {
                Bundle()
            }
            val intent = Intent(ctx, activityClass).apply {
                putExtra("extra_app_widget_id", widgetId)
                putExtra("extra_options", options)
                putExtra("extra_card_type", ReflectionCache.invokeInt(cardInfo, "getType"))
                putExtra("extra_card_id", ReflectionCache.invokeInt(cardInfo, "getCardId"))
                putExtra("extra_host_id", ReflectionCache.invokeInt(cardInfo, "getHostId"))
                putExtra(ModuleConfig.EXTRA_RECONFIGURE, true)
                if (ReflectionCache.findActivity(ctx) == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            ctx.startActivity(intent)
        } catch (t: Throwable) {
            module.log(Log.WARN, TAG, "launchReconfigure failed: ${t.message}")
        }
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
}
