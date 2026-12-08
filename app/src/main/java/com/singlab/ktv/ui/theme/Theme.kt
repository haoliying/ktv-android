package com.singlab.ktv.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColors = darkColorScheme(
    primary = Primary,
    onPrimary = Color.White,
    primaryContainer = PrimaryDark,
    onPrimaryContainer = Color.White,
    secondary = Accent,
    onSecondary = Color(0xFF04222B),
    secondaryContainer = AccentDark,
    onSecondaryContainer = Color.White,
    tertiary = Gold,
    onTertiary = Color(0xFF2A1E00),
    background = BackgroundDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceMuted,
    surfaceTint = Primary,
    error = ErrorRed,
    onError = Color.White,
    outline = OnSurfaceMuted,
    outlineVariant = SurfaceElevated
)

private val LightColors = lightColorScheme(
    primary = Primary,
    onPrimary = Color.White,
    primaryContainer = PrimaryLight,
    onPrimaryContainer = Color(0xFF3D0020),
    secondary = AccentDark,
    onSecondary = Color.White,
    background = Color(0xFFFAF8FC),
    onBackground = Color(0xFF1A1622),
    surface = Color.White,
    onSurface = Color(0xFF1A1622),
    surfaceVariant = Color(0xFFF0EDF5),
    onSurfaceVariant = Color(0xFF6B6578),
    error = ErrorRed
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp)
)

@Composable
fun KtvTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    // KTV 是舞台场景，默认强制深色更有氛围；保留参数便于未来切换。
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
