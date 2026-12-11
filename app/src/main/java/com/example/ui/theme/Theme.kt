package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.AppThemeMode

private val LightStudioScheme = lightColorScheme(
    primary = StudioCyan,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFFAFE),
    onPrimaryContainer = Color(0xFF083344),
    secondary = StudioNavy,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = StudioNavy,
    tertiary = StudioAmber,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    background = PaperLight,
    onBackground = InkPrimary,
    surface = PaperCard,
    onSurface = InkPrimary,
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = InkSecondary,
    outline = PaperBorder,
    error = StudioCrimson,
    onError = Color.White
)

private val DarkSlateScheme = darkColorScheme(
    primary = StudioCyanLight,
    onPrimary = Color(0xFF083344),
    primaryContainer = Color(0xFF155E75),
    onPrimaryContainer = Color(0xFFCFFAFE),
    secondary = Color(0xFF94A3B8),
    onSecondary = StudioNavy,
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFF1F5F9),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    background = Color(0xFF090E1A),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF334155),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

private val ClassicInkScheme = lightColorScheme(
    primary = ClassicInk,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E5E4),
    onPrimaryContainer = ClassicInk,
    secondary = ClassicTerracotta,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF78350F),
    tertiary = StudioCyan,
    onTertiary = Color.White,
    background = ClassicPaper,
    onBackground = ClassicInk,
    surface = Color(0xFFFFFFFF),
    onSurface = ClassicInk,
    surfaceVariant = Color(0xFFF5F0E8),
    onSurfaceVariant = Color(0xFF57534E),
    outline = Color(0xFFD6D3D1),
    error = StudioCrimson,
    onError = Color.White
)

private val BlueprintBlueScheme = lightColorScheme(
    primary = BlueprintPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF0F172A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF1E1B4B),
    tertiary = StudioCyan,
    onTertiary = Color.White,
    background = BlueprintSurface,
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2ECF9),
    onSurfaceVariant = Color(0xFF334155),
    outline = Color(0xFFBFDBFE),
    error = StudioCrimson,
    onError = Color.White
)

private val EmeraldStudioScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF0F172A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF0F172A),
    tertiary = StudioAmber,
    onTertiary = Color.White,
    background = EmeraldSurface,
    onBackground = Color(0xFF064E3B),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFDCFCE7),
    onSurfaceVariant = Color(0xFF334155),
    outline = Color(0xFFA7F3D0),
    error = StudioCrimson,
    onError = Color.White
)

val GopiPrintShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun GopiPrintTheme(
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    customAccent: Color = StudioCyan,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        AppThemeMode.LIGHT -> LightStudioScheme
        AppThemeMode.DARK -> DarkSlateScheme
        AppThemeMode.CLASSIC -> ClassicInkScheme
        AppThemeMode.BLUE -> BlueprintBlueScheme
        AppThemeMode.GREEN -> EmeraldStudioScheme
        AppThemeMode.CUSTOM -> LightStudioScheme.copy(
            primary = customAccent,
            primaryContainer = customAccent.copy(alpha = 0.16f),
            onPrimaryContainer = InkPrimary
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = GopiPrintTypography,
        shapes = GopiPrintShapes,
        content = content
    )
}
