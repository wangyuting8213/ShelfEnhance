package io.github.oplusassistantwidgets.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

data class M3Colors(
    val isNight: Boolean,
    val surface: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    val outlineVariant: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val warningContainer: Int,
    val onWarningContainer: Int
)

object MaterialYouTheme {
    fun isNightMode(context: Context): Boolean {
        return (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun resolve(context: Context, dynamicColor: Boolean): M3Colors {
        val night = isNightMode(context)
        if (dynamicColor) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    return resolveApi34Dynamic(context, night)
                }
                return resolveApi31Dynamic(context, night)
            } catch (_: Throwable) {
            }
        }
        return baselineColors(night)
    }

    private fun resolveApi34Dynamic(context: Context, night: Boolean): M3Colors {
        return if (night) {
            M3Colors(
                isNight = true,
                surface = context.getColor(android.R.color.system_surface_dark),
                surfaceContainerLow = context.getColor(android.R.color.system_surface_container_low_dark),
                surfaceContainer = context.getColor(android.R.color.system_surface_container_dark),
                surfaceContainerHigh = context.getColor(android.R.color.system_surface_container_high_dark),
                primary = context.getColor(android.R.color.system_primary_dark),
                onPrimary = context.getColor(android.R.color.system_on_primary_dark),
                primaryContainer = context.getColor(android.R.color.system_primary_container_dark),
                onPrimaryContainer = context.getColor(android.R.color.system_on_primary_container_dark),
                secondaryContainer = context.getColor(android.R.color.system_secondary_container_dark),
                onSecondaryContainer = context.getColor(android.R.color.system_on_secondary_container_dark),
                tertiaryContainer = context.getColor(android.R.color.system_tertiary_container_dark),
                onTertiaryContainer = context.getColor(android.R.color.system_on_tertiary_container_dark),
                onSurface = context.getColor(android.R.color.system_on_surface_dark),
                onSurfaceVariant = context.getColor(android.R.color.system_on_surface_variant_dark),
                outline = context.getColor(android.R.color.system_outline_dark),
                outlineVariant = context.getColor(android.R.color.system_outline_variant_dark),
                errorContainer = context.getColor(android.R.color.system_error_container_dark),
                onErrorContainer = context.getColor(android.R.color.system_on_error_container_dark),
                warningContainer = Color.parseColor("#4D3800"),
                onWarningContainer = Color.parseColor("#FFDF8E")
            )
        } else {
            M3Colors(
                isNight = false,
                surface = context.getColor(android.R.color.system_surface_light),
                surfaceContainerLow = context.getColor(android.R.color.system_surface_container_low_light),
                surfaceContainer = context.getColor(android.R.color.system_surface_container_light),
                surfaceContainerHigh = context.getColor(android.R.color.system_surface_container_high_light),
                primary = context.getColor(android.R.color.system_primary_light),
                onPrimary = context.getColor(android.R.color.system_on_primary_light),
                primaryContainer = context.getColor(android.R.color.system_primary_container_light),
                onPrimaryContainer = context.getColor(android.R.color.system_on_primary_container_light),
                secondaryContainer = context.getColor(android.R.color.system_secondary_container_light),
                onSecondaryContainer = context.getColor(android.R.color.system_on_secondary_container_light),
                tertiaryContainer = context.getColor(android.R.color.system_tertiary_container_light),
                onTertiaryContainer = context.getColor(android.R.color.system_on_tertiary_container_light),
                onSurface = context.getColor(android.R.color.system_on_surface_light),
                onSurfaceVariant = context.getColor(android.R.color.system_on_surface_variant_light),
                outline = context.getColor(android.R.color.system_outline_light),
                outlineVariant = context.getColor(android.R.color.system_outline_variant_light),
                errorContainer = context.getColor(android.R.color.system_error_container_light),
                onErrorContainer = context.getColor(android.R.color.system_on_error_container_light),
                warningContainer = Color.parseColor("#FFEFBF"),
                onWarningContainer = Color.parseColor("#5F4100")
            )
        }
    }

    private fun resolveApi31Dynamic(context: Context, night: Boolean): M3Colors {
        return if (night) {
            M3Colors(
                isNight = true,
                surface = context.getColor(android.R.color.system_neutral1_900),
                surfaceContainerLow = context.getColor(android.R.color.system_neutral1_800),
                surfaceContainer = context.getColor(android.R.color.system_neutral1_800),
                surfaceContainerHigh = context.getColor(android.R.color.system_neutral1_700),
                primary = context.getColor(android.R.color.system_accent1_200),
                onPrimary = context.getColor(android.R.color.system_accent1_800),
                primaryContainer = context.getColor(android.R.color.system_accent1_700),
                onPrimaryContainer = context.getColor(android.R.color.system_accent1_100),
                secondaryContainer = context.getColor(android.R.color.system_accent2_700),
                onSecondaryContainer = context.getColor(android.R.color.system_accent2_100),
                tertiaryContainer = context.getColor(android.R.color.system_accent3_700),
                onTertiaryContainer = context.getColor(android.R.color.system_accent3_100),
                onSurface = context.getColor(android.R.color.system_neutral1_100),
                onSurfaceVariant = context.getColor(android.R.color.system_neutral2_200),
                outline = context.getColor(android.R.color.system_neutral2_400),
                outlineVariant = context.getColor(android.R.color.system_neutral2_700),
                errorContainer = Color.parseColor("#601410"),
                onErrorContainer = Color.parseColor("#FFDAD6"),
                warningContainer = Color.parseColor("#4D3800"),
                onWarningContainer = Color.parseColor("#FFDF8E")
            )
        } else {
            M3Colors(
                isNight = false,
                surface = context.getColor(android.R.color.system_neutral1_10),
                surfaceContainerLow = context.getColor(android.R.color.system_neutral1_0),
                surfaceContainer = context.getColor(android.R.color.system_neutral1_50),
                surfaceContainerHigh = context.getColor(android.R.color.system_neutral1_100),
                primary = context.getColor(android.R.color.system_accent1_600),
                onPrimary = context.getColor(android.R.color.system_accent1_0),
                primaryContainer = context.getColor(android.R.color.system_accent1_100),
                onPrimaryContainer = context.getColor(android.R.color.system_accent1_900),
                secondaryContainer = context.getColor(android.R.color.system_accent2_100),
                onSecondaryContainer = context.getColor(android.R.color.system_accent2_900),
                tertiaryContainer = context.getColor(android.R.color.system_accent3_100),
                onTertiaryContainer = context.getColor(android.R.color.system_accent3_900),
                onSurface = context.getColor(android.R.color.system_neutral1_900),
                onSurfaceVariant = context.getColor(android.R.color.system_neutral2_700),
                outline = context.getColor(android.R.color.system_neutral2_500),
                outlineVariant = context.getColor(android.R.color.system_neutral2_200),
                errorContainer = Color.parseColor("#FFDAD6"),
                onErrorContainer = Color.parseColor("#410002"),
                warningContainer = Color.parseColor("#FFEFBF"),
                onWarningContainer = Color.parseColor("#5F4100")
            )
        }
    }

    private fun baselineColors(night: Boolean): M3Colors {
        return if (night) {
            M3Colors(
                isNight = true,
                surface = Color.parseColor("#111318"),
                surfaceContainerLow = Color.parseColor("#191C22"),
                surfaceContainer = Color.parseColor("#1D2026"),
                surfaceContainerHigh = Color.parseColor("#282A31"),
                primary = Color.parseColor("#AAC7FF"),
                onPrimary = Color.parseColor("#0A305F"),
                primaryContainer = Color.parseColor("#274777"),
                onPrimaryContainer = Color.parseColor("#D6E3FF"),
                secondaryContainer = Color.parseColor("#3E4759"),
                onSecondaryContainer = Color.parseColor("#DAE2F9"),
                tertiaryContainer = Color.parseColor("#573E5C"),
                onTertiaryContainer = Color.parseColor("#FAD8FD"),
                onSurface = Color.parseColor("#E2E2E9"),
                onSurfaceVariant = Color.parseColor("#C4C6D0"),
                outline = Color.parseColor("#8E9099"),
                outlineVariant = Color.parseColor("#44474E"),
                errorContainer = Color.parseColor("#93000A"),
                onErrorContainer = Color.parseColor("#FFDAD6"),
                warningContainer = Color.parseColor("#4D3800"),
                onWarningContainer = Color.parseColor("#FFDF8E")
            )
        } else {
            M3Colors(
                isNight = false,
                surface = Color.parseColor("#F5F7FC"),
                surfaceContainerLow = Color.parseColor("#FFFFFF"),
                surfaceContainer = Color.parseColor("#EEF2F9"),
                surfaceContainerHigh = Color.parseColor("#E4E9F2"),
                primary = Color.parseColor("#1F5FD1"),
                onPrimary = Color.WHITE,
                primaryContainer = Color.parseColor("#D8E6FF"),
                onPrimaryContainer = Color.parseColor("#001B47"),
                secondaryContainer = Color.parseColor("#DCE4F4"),
                onSecondaryContainer = Color.parseColor("#162033"),
                tertiaryContainer = Color.parseColor("#F4DDF8"),
                onTertiaryContainer = Color.parseColor("#2B1230"),
                onSurface = Color.parseColor("#191C22"),
                onSurfaceVariant = Color.parseColor("#4D525E"),
                outline = Color.parseColor("#757A86"),
                outlineVariant = Color.parseColor("#DCE1EC"),
                errorContainer = Color.parseColor("#FFDAD6"),
                onErrorContainer = Color.parseColor("#410002"),
                warningContainer = Color.parseColor("#FFEFBF"),
                onWarningContainer = Color.parseColor("#5F4100")
            )
        }
    }

    fun applyEdgeToEdge(activity: Activity, colors: M3Colors) {
        val window = activity.window
        window.setDecorFitsSystemWindows(false)
        window.decorView.setBackgroundColor(colors.surface)
        window.insetsController?.let { controller ->
            val lightBarsMask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller.setSystemBarsAppearance(
                if (colors.isNight) 0 else lightBarsMask,
                lightBarsMask
            )
        }
    }

    fun roundRect(
        fillColor: Int,
        radiusPx: Int,
        strokeColor: Int? = null,
        strokeWidthPx: Int = 0
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fillColor)
            if (strokeColor != null && strokeWidthPx > 0) {
                setStroke(strokeWidthPx, strokeColor)
            }
        }
    }

    fun rippleRoundRect(
        fillColor: Int,
        rippleColor: Int,
        radiusPx: Int,
        strokeColor: Int? = null,
        strokeWidthPx: Int = 0
    ): Drawable {
        val content = roundRect(fillColor, radiusPx, strokeColor, strokeWidthPx)
        val mask = roundRect(Color.WHITE, radiusPx)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val alpha = (alphaFraction.coerceIn(0f, 1f) * 255).toInt()
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun createCard(ctx: Context, colors: M3Colors, radiusDp: Int = 20): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(
                fillColor = colors.surfaceContainerLow,
                radiusPx = dp(ctx, radiusDp),
                strokeColor = withAlpha(colors.outlineVariant, if (colors.isNight) 0.45f else 0.55f),
                strokeWidthPx = dp(ctx, 1).coerceAtLeast(1)
            )
        }
    }

    fun createIconBadge(
        ctx: Context,
        iconRes: Int,
        bgColor: Int,
        tintColor: Int,
        sizeDp: Int = 40,
        iconSizeDp: Int = 20
    ): LinearLayout {
        val badge = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            background = roundRect(bgColor, dp(ctx, sizeDp / 2))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        }
        val icon = ImageView(ctx).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(tintColor)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        badge.addView(icon, LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)))
        return badge
    }

    fun createM3Switch(ctx: Context, colors: M3Colors): Switch {
        val trackW = dp(ctx, 52)
        val trackH = dp(ctx, 30)
        val trackRadius = trackH / 2f
        val strokeW = dp(ctx, 2).coerceAtLeast(2)

        val checkedTrack = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = trackRadius
            setSize(trackW, trackH)
            setColor(colors.primary)
        }
        val uncheckedTrack = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = trackRadius
            setSize(trackW, trackH)
            setColor(colors.surfaceContainerHigh)
            setStroke(strokeW, colors.outline)
        }
        val trackDrawable = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), checkedTrack)
            addState(intArrayOf(), uncheckedTrack)
        }

        val checkedThumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(ctx, 22), dp(ctx, 22))
            setColor(colors.onPrimary)
        }
        val checkedThumbLayer = LayerDrawable(arrayOf<Drawable>(checkedThumb)).apply {
            setLayerInset(0, dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4))
        }

        val uncheckedThumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(ctx, 16), dp(ctx, 16))
            setColor(colors.outline)
        }
        val uncheckedThumbLayer = LayerDrawable(arrayOf<Drawable>(uncheckedThumb)).apply {
            setLayerInset(0, dp(ctx, 7), dp(ctx, 7), dp(ctx, 7), dp(ctx, 7))
        }

        val thumbDrawable = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), checkedThumbLayer)
            addState(intArrayOf(), uncheckedThumbLayer)
        }

        return Switch(ctx).apply {
            this.trackDrawable = trackDrawable
            this.thumbDrawable = thumbDrawable
            switchMinWidth = trackW
            splitTrack = false
            showText = false
            background = null
            setPadding(0, 0, 0, 0)
        }
    }

    fun createPillButton(
        ctx: Context,
        text: String,
        bgColor: Int,
        fgColor: Int,
        rippleColor: Int,
        iconRes: Int? = null,
        heightDp: Int = 46,
        strokeColor: Int? = null
    ): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = dp(ctx, heightDp)
            val padH = dp(ctx, 18)
            val padV = dp(ctx, 10)
            setPadding(padH, padV, padH, padV)
            background = rippleRoundRect(
                fillColor = bgColor,
                rippleColor = rippleColor,
                radiusPx = dp(ctx, heightDp / 2),
                strokeColor = strokeColor,
                strokeWidthPx = if (strokeColor != null) dp(ctx, 1).coerceAtLeast(1) else 0
            )
            if (iconRes != null) {
                val iv = ImageView(ctx).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(fgColor)
                }
                addView(iv, LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)).apply {
                    marginEnd = dp(ctx, 8)
                })
            }
            addView(TextView(ctx).apply {
                this.text = text
                setTextColor(fgColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                paint.isFakeBoldText = true
                maxLines = 1
            })
        }
    }

    fun createDivider(ctx: Context, colors: M3Colors, insetStartDp: Int = 0, insetEndDp: Int = 0): View {
        return View(ctx).apply {
            setBackgroundColor(withAlpha(colors.outlineVariant, if (colors.isNight) 0.55f else 0.7f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 1).coerceAtLeast(1)
            ).apply {
                marginStart = dp(ctx, insetStartDp)
                marginEnd = dp(ctx, insetEndDp)
            }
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
