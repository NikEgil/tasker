package com.negil.tasker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF262116)
private val Paper = Color(0xFFF6F3EC)
private val PaperSurface = Color(0xFFFFFDF8)
private val PaperLine = Color(0xFFE5DFD2)
private val Indigo = Color(0xFF5B5BD6)

private val LightColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E8FF),
    onPrimaryContainer = Color(0xFF252452),
    secondary = Color(0xFFD98324),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE8C8),
    onSecondaryContainer = Color(0xFF4A2A00),
    tertiary = Color(0xFF2F8F83),
    onTertiary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = PaperSurface,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF0EBE0),
    onSurfaceVariant = Color(0xFF6D6453),
    outline = Color(0xFFB9AE9B),
    outlineVariant = PaperLine,
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9B9BF4),
    onPrimary = Color(0xFF1D1C3D),
    primaryContainer = Color(0xFF373665),
    onPrimaryContainer = Color(0xFFE4E3FF),
    secondary = Color(0xFFF0B05E),
    onSecondary = Color(0xFF3A2200),
    secondaryContainer = Color(0xFF563600),
    onSecondaryContainer = Color(0xFFFFE0B4),
    tertiary = Color(0xFF78D1C4),
    onTertiary = Color(0xFF003731),
    background = Color(0xFF171614),
    onBackground = Color(0xFFF2EEE4),
    surface = Color(0xFF211F1B),
    onSurface = Color(0xFFF2EEE4),
    surfaceVariant = Color(0xFF2A2722),
    onSurfaceVariant = Color(0xFFBDB3A1),
    outline = Color(0xFF5E574B),
    outlineVariant = Color(0xFF38332C),
    error = Color(0xFFFFB4AB),
)

private val TaskerTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 39.sp,
        letterSpacing = (-1.2).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.8).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 25.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
    ),
)

private val TaskerShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

object TaskerAccent {
    val urgent = Color(0xFFD96C3B)
    val later = Color(0xFF5B5BD6)
    val done = Color(0xFF3E8E5A)
    val urgentSoft = Color(0xFFFFE7DA)
    val laterSoft = Color(0xFFE8E7FF)
    val doneSoft = Color(0xFFDFF3E5)
}

@Composable
fun TaskerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = TaskerTypography,
        shapes = TaskerShapes,
        content = content,
    )
}
