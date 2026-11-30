package com.remora.tv.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.WindowInsetsController
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

object RemoraTheme {
    const val PREF_LIGHT = "theme_light"
    const val PREF_DYNAMIC = "theme_dynamic"
}

private val AmoledFallbackDark = darkColorScheme(
    primary = Color(0xFFFF4D5A),
    onPrimary = Color(0xFF140406),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF111116),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C24),
    onSurfaceVariant = Color(0xFF9A9CA8),
    surfaceContainer = Color(0xFF121217),
    surfaceContainerHigh = Color(0xFF1D1D25),
    error = Color(0xFFFF5252),
    onError = Color.White
)

private val ExpressiveShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RemoraTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("webos", Context.MODE_PRIVATE)
    val isLight = prefs.getBoolean(RemoraTheme.PREF_LIGHT, false)
    val useDynamic = prefs.getBoolean(RemoraTheme.PREF_DYNAMIC, true) && Build.VERSION.SDK_INT >= 31

    val colorScheme = when {
        useDynamic && isLight && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        useDynamic && !isLight && Build.VERSION.SDK_INT >= 31 -> dynamicDarkColorScheme(context).copy(
            background = Color.Black,
            surface = Color(0xFF0E0E12),
            surfaceContainer = Color(0xFF14141A),
            surfaceContainerHigh = Color(0xFF1E1E26)
        )
        isLight -> expressiveLightColorScheme()
        else -> AmoledFallbackDark
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            if (Build.VERSION.SDK_INT >= 30) {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (isLight) mask else 0, mask)
            }
        }
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = ExpressiveShapes,
        content = content
    )
}

fun Modifier.expressivePress(
    interactionSource: MutableInteractionSource,
    targetScale: Float = 0.93f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) targetScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "pressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
