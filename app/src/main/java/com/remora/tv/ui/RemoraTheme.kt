package com.remora.tv.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.animation.OvershootInterpolator

data class Palette(
    val isDark: Boolean,
    val bg: Int,
    val surface: Int,
    val surfaceHigh: Int,
    val ink: Int,
    val inkMuted: Int,
    val accent: Int,
    val onAccent: Int,
    val danger: Int,
    val okGreen: Int,
    val border: Int
)

object RemoraTheme {

    const val PREF_LIGHT = "theme_light"
    const val PREF_DYNAMIC = "theme_dynamic"

    fun palette(context: Context): Palette {
        val prefs = context.getSharedPreferences("webos", Context.MODE_PRIVATE)
        val isLight = prefs.getBoolean(PREF_LIGHT, false)
        val useDynamic = prefs.getBoolean(PREF_DYNAMIC, true) && Build.VERSION.SDK_INT >= 31

        val accent = if (useDynamic && Build.VERSION.SDK_INT >= 31) {
            context.getColor(
                if (isLight) android.R.color.system_accent1_600 else android.R.color.system_accent1_200
            )
        } else {
            if (isLight) 0xFFD92B3A.toInt() else 0xFFFF4D5A.toInt()
        }

        val onAccent = if (isLight) Color.WHITE else 0xFF0A0A0D.toInt()

        return if (isLight) {
            Palette(
                isDark = false,
                bg = 0xFFF7F8FA.toInt(),
                surface = 0xFFE9ECF2.toInt(),
                surfaceHigh = Color.WHITE,
                ink = 0xFF111116.toInt(),
                inkMuted = 0xFF5D606B.toInt(),
                accent = accent,
                onAccent = onAccent,
                danger = 0xFFD32F2F.toInt(),
                okGreen = 0xFF2E7D32.toInt(),
                border = 0x1A000000
            )
        } else {
            Palette(
                isDark = true,
                bg = Color.BLACK,
                surface = 0xFF121217.toInt(),
                surfaceHigh = 0xFF1D1D25.toInt(),
                ink = Color.WHITE,
                inkMuted = 0xFF8E909C.toInt(),
                accent = accent,
                onAccent = onAccent,
                danger = 0xFFFF5252.toInt(),
                okGreen = 0xFF4CAF50.toInt(),
                border = 0x1FFFFFFF
            )
        }
    }

    fun applySystemBars(activity: Activity, p: Palette) {
        activity.window.decorView.setBackgroundColor(p.bg)
        @Suppress("DEPRECATION")
        run {
            activity.window.statusBarColor = p.bg
            activity.window.navigationBarColor = p.bg
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(if (p.isDark) 0 else mask, mask)
            activity.findViewById<View>(android.R.id.content)?.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
    }

    fun rippleSurface(fill: Int, radiusPx: Float, rippleColor: Int, strokePx: Int = 0, strokeColor: Int = 0): Drawable {
        val shape = GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), shape, shape)
    }

    fun circleSurface(fill: Int, rippleColor: Int, strokePx: Int = 0, strokeColor: Int = 0): Drawable {
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), shape, shape)
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun dpf(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density

    fun View.enableExpressivePress(scaleTo: Float = 0.94f) {
        val interp = OvershootInterpolator(1.6f)
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(scaleTo).scaleY(scaleTo).setDuration(35).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(90).setInterpolator(interp).start()
                }
            }
            false
        }
    }

    fun haptic(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}
