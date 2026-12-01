package com.smhsignalpro.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Black / navy / electric-blue palette from the web engine. */
object Smh {
    val bg = Color(0xFF04060B)
    val panel = Color(0xFF0A1120)
    val panel2 = Color(0xFF0F1A30)
    val line = Color(0xFF1A2945)
    val ink = Color(0xFFE9F1FF)
    val mute = Color(0xFF8EA4C4)
    val dim = Color(0xFF6C7F9E)
    val blue = Color(0xFF2F7BFF)
    val blue2 = Color(0xFF5EA2FF)
    val up = Color(0xFF2EE59D)
    val down = Color(0xFFFF6B7A)
    val amber = Color(0xFFFFC857)
    val cyan = Color(0xFF22D3EE)
    val violet = Color(0xFFA78BFA)
    val orange = Color(0xFFFF9F43)

    fun dir(d: String?): Color = when (d) { "UP" -> up; "DOWN" -> down; else -> mute }
    fun sign(x: Double): Color = if (x > 0) up else if (x < 0) down else mute
}

private val scheme = darkColorScheme(
    primary = Smh.blue,
    onPrimary = Color.White,
    secondary = Smh.blue2,
    background = Smh.bg,
    onBackground = Smh.ink,
    surface = Smh.panel,
    onSurface = Smh.ink,
    surfaceVariant = Smh.panel2,
    onSurfaceVariant = Smh.mute,
    outline = Smh.line,
    error = Smh.down,
)

private val type = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 64.sp, letterSpacing = (-1.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp),
)

@Composable
fun SmhTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
