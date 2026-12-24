package com.bayride.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object BayRideColors {
    val BgTop = Color(0xFF0A0F1C)
    val BgBottom = Color(0xFF000000)
    val CardBg = Color(0xFF171F2E)
    val SheetBg = Color(0xFF101522)
    val Cyan = Color(0xFF00D4FF)
    val Orange = Color(0xFFFF9F24)
    val Pink = Color(0xFFFF4F8B)
    val Green = Color(0xFF38D97A)
    val Red = Color(0xFFFF4557)
    val Purple = Color(0xFFB81FEB)
    val TextPrimary = Color.White
    val TextSecondary = Color(0xFF94A3B8)
    val HairlineBorder = Color.White.copy(alpha = 0.10f)

    val BackgroundBrush: Brush
        get() = Brush.verticalGradient(colors = listOf(BgTop, BgBottom))
}

private val BayRideDarkColorScheme = darkColorScheme(
    primary = BayRideColors.Cyan,
    onPrimary = Color(0xFF001F29),
    secondary = BayRideColors.Orange,
    onSecondary = Color(0xFF2B1600),
    tertiary = BayRideColors.Pink,
    background = BayRideColors.BgBottom,
    onBackground = BayRideColors.TextPrimary,
    surface = BayRideColors.BgTop,
    onSurface = BayRideColors.TextPrimary,
    surfaceVariant = BayRideColors.CardBg,
    onSurfaceVariant = BayRideColors.TextSecondary,
    outline = Color.White.copy(alpha = 0.14f),
    error = BayRideColors.Red,
    onError = Color.White
)

@Composable
fun BayRideTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BayRideDarkColorScheme,
        content = content
    )
}
