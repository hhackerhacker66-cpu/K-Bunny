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

// 1. Classic — Crisp Mobile Print Studio (clean white cards, cool light canvas, royal blue accents)
private val ClassicMobileScheme = lightColorScheme(
    primary = Color(0xFF1D63DC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF1FF),
    onPrimaryContainer = Color(0xFF103780),
    secondary = StudioNavy,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9EEF7),
    onSecondaryContainer = StudioNavy,
    tertiary = StudioEmerald,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF064E3B),
    background = Color(0xFFF4F7FC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEEF3FA),
    onSurfaceVariant = Color(0xFF526077),
    outline = Color(0xFFE1E8F2),
    error = StudioCrimson,
    onError = Color.White
)

// 2. Dark Premium — Deep Obsidian & Luminous Cyan/Gold Accents
private val DarkPremiumScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF052236),
    primaryContainer = Color(0xFF12344D),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFFFBBF24),
    onSecondary = Color(0xFF3D2600),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFF8FAFC),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF033022),
    tertiaryContainer = Color(0xFF064E3B),
    onTertiaryContainer = Color(0xFFD1FAE5),
    background = Color(0xFF090E1A),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF131C31),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1D2842),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF2E3D5E),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

// 3. Colorful — Vibrant Indigo, Coral & Emerald Studio Palette
private val ColorfulStudioScheme = lightColorScheme(
    primary = Color(0xFF6D28D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF3B0764),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFFEA580C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEDD5),
    onTertiaryContainer = Color(0xFF7C2D12),
    background = Color(0xFFF7F4FF),
    onBackground = Color(0xFF1E1B4B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1E1B4B),
    surfaceVariant = Color(0xFFF1ECFF),
    onSurfaceVariant = Color(0xFF4C1D95),
    outline = Color(0xFFDDD6FE),
    error = Color(0xFFE11D48),
    onError = Color.White
)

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
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun GopiPrintTheme(
    themeMode: AppThemeMode = AppThemeMode.CLASSIC,
    customAccent: Color = StudioCyan,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        AppThemeMode.CLASSIC -> ClassicMobileScheme
        AppThemeMode.DARK -> DarkPremiumScheme
        AppThemeMode.COLORFUL -> ColorfulStudioScheme
        AppThemeMode.LIGHT -> LightStudioScheme
        AppThemeMode.BLUE -> BlueprintBlueScheme
        AppThemeMode.GREEN -> EmeraldStudioScheme
        AppThemeMode.CUSTOM -> ClassicMobileScheme.copy(
            primary = customAccent,
            primaryContainer = customAccent.copy(alpha = 0.14f),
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
