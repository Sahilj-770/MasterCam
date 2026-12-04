package com.pixelmaster.camera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object PixelColors {
    val Background = Color(0xFF0F1115)
    val Surface = Color(0xFF171A20)
    val SurfaceElevated = Color(0xFF1F242C)
    val SurfaceVariant = Color(0xFF272C36)
    val Outline = Color(0xFF343A46)
    val Primary = Color(0xFFA8C7FA)
    val OnPrimary = Color(0xFF062E6F)
    val TextPrimary = Color(0xFFE3E5E9)
    val TextSecondary = Color(0xFFA0A7B4)
    val ProAmber = Color(0xFFF6C84C)
    val GlassBg = Color(0x88101217)
    val GlassBgStrong = Color(0xCC111319)
    val GlassBorder = Color(0x28FFFFFF)

    val SupportedFg = Color(0xFF81C995)
    val SupportedBg = Color(0xFF152C20)
    val UnsupportedFg = Color(0xFFF28B82)
    val UnsupportedBg = Color(0xFF341A1C)
    val UnknownFg = Color(0xFF9AA0A6)
    val UnknownBg = Color(0xFF252930)
    val RuntimeTestFg = Color(0xFFFDD663)
    val RuntimeTestBg = Color(0xFF302612)
}

private val PixelDarkScheme = darkColorScheme(
    primary = PixelColors.Primary,
    onPrimary = PixelColors.OnPrimary,
    background = PixelColors.Background,
    onBackground = PixelColors.TextPrimary,
    surface = PixelColors.Surface,
    onSurface = PixelColors.TextPrimary,
    surfaceVariant = PixelColors.SurfaceElevated,
    onSurfaceVariant = PixelColors.TextSecondary,
    inverseSurface = PixelColors.SurfaceElevated,
    inverseOnSurface = PixelColors.TextPrimary,
    outline = PixelColors.Outline
)

private val PixelTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.2).sp,
        color = PixelColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium,
        color = PixelColors.TextPrimary
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        color = PixelColors.Primary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = PixelColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = PixelColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = PixelColors.TextPrimary
    )
)

@Composable
fun PixelMasterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PixelDarkScheme,
        typography = PixelTypography,
        content = content
    )
}
