package com.arcane.localstream.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object ObsidianTokens {
    val Primary = Color(0xFFCCFF80)
    val OnPrimary = Color(0xFF213600)
    val PrimaryContainer = Color(0xFFA3E635)
    val Secondary = Color(0xFF7BD0FF)
    val OnSecondary = Color(0xFF00354A)
    val Tertiary = Color(0xFFFEE7FF)
    val Error = Color(0xFFFFB4AB)
    val OnError = Color(0xFF690005)
    val Surface = Color(0xFF111317)
    val SurfaceContainerLowest = Color(0xFF0C0E12)
    val SurfaceContainerLow = Color(0xFF1A1C20)
    val SurfaceContainer = Color(0xFF1E2024)
    val SurfaceContainerHigh = Color(0xFF282A2E)
    val SurfaceContainerHighest = Color(0xFF333539)
    val OnSurface = Color(0xFFE2E2E8)
    val OnSurfaceVariant = Color(0xFFC2CAB0)
    val Outline = Color(0xFF8C947C)
    val OutlineVariant = Color(0xFF424936)
}

private val ObsidianColorScheme = darkColorScheme(
    primary = ObsidianTokens.Primary,
    onPrimary = ObsidianTokens.OnPrimary,
    primaryContainer = ObsidianTokens.PrimaryContainer,
    secondary = ObsidianTokens.Secondary,
    onSecondary = ObsidianTokens.OnSecondary,
    tertiary = ObsidianTokens.Tertiary,
    error = ObsidianTokens.Error,
    onError = ObsidianTokens.OnError,
    background = ObsidianTokens.Surface,
    onBackground = ObsidianTokens.OnSurface,
    surface = ObsidianTokens.Surface,
    onSurface = ObsidianTokens.OnSurface,
    surfaceVariant = ObsidianTokens.OutlineVariant,
    onSurfaceVariant = ObsidianTokens.OnSurfaceVariant,
    outline = ObsidianTokens.Outline
)

private val ObsidianShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp)
)

private val ObsidianTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun PrecisionObsidianTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        typography = ObsidianTypography,
        shapes = ObsidianShapes,
        content = content
    )
}
