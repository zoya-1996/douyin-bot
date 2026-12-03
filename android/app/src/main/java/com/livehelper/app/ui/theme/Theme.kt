package com.livehelper.app.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** 设计稿里的色板（android-design.html 的 CSS 变量）。 */
object Palette {
    val Ink = Color(0xFF242239)
    val Muted = Color(0xFF686678)
    val Purple = Color(0xFF6043BD)
    val PurplePressed = Color(0xFF4D329E)
    val Plum = Color(0xFF332958)
    val Fog = Color(0xFFF5F4F9)
    val Tint = Color(0xFFECE7FA)
    val Line = Color(0xFFDFDCE8)
    val Hairline = Color(0xFFEDEAF2)
    val Amber = Color(0xFFFFC08B)
    val Coral = Color(0xFFBA5938)
    val Error = Color(0xFFA04031)
    val FieldFill = Color(0xFFF6F5FA)
    val FocusRing = Color(0xFF9671E2)
    val NavSurface = Color(0xFFFBFAFD)
}

@Composable
fun LiveHelperTheme(content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = Palette.Purple,
        onPrimary = Color.White,
        background = Palette.Fog,
        onBackground = Palette.Ink,
        surface = Color.White,
        onSurface = Palette.Ink,
        outline = Palette.Line,
        error = Palette.Error,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides Palette.Ink) {
            ProvideTextStyle(TextStyle(color = Palette.Ink, fontSize = 14.sp), content)
        }
    }
}
