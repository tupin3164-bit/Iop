package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.AccentTheme

@Immutable
data class GlassTokens(
    val backdropTop: Color = ObsidianVoid,
    val backdropBottom: Color = ObsidianBase,
    val cardFill: Color = ObsidianGlass,
    val cardBorder: Color = ObsidianGlassStroke,
    val glowPrimary: Color = AuroraPrimary,
    val glowSecondary: Color = AuroraSecondary,
    val codeBackground: Color = Color(0xFF060913)
)

val LocalGlassTokens = staticCompositionLocalOf { GlassTokens() }

val UniversalShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private fun buildColorScheme(
    primary: Color,
    secondary: Color,
    tertiary: Color
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = Color(0xFF04101D),
    primaryContainer = primary.copy(alpha = 0.18f),
    onPrimaryContainer = InkPrimary,
    secondary = secondary,
    onSecondary = Color(0xFF090518),
    secondaryContainer = secondary.copy(alpha = 0.2f),
    onSecondaryContainer = InkPrimary,
    tertiary = tertiary,
    onTertiary = Color(0xFF04101D),
    tertiaryContainer = tertiary.copy(alpha = 0.2f),
    onTertiaryContainer = InkPrimary,
    background = ObsidianVoid,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianBase,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF1A233B),
    outline = ObsidianBorderSubtle,
    outlineVariant = Color(0x1FFFFFFF),
    error = StatusRose,
    onError = Color(0xFF28050D),
    errorContainer = StatusRose.copy(alpha = 0.16f),
    onErrorContainer = Color(0xFFFFD8DF)
)

@Composable
fun UniversalAiAgentTheme(
    accentTheme: AccentTheme = AccentTheme.AURORA,
    content: @Composable () -> Unit
) {
    val (primary, secondary, tertiary) = when (accentTheme) {
        AccentTheme.AURORA -> Triple(AuroraPrimary, AuroraSecondary, AuroraTertiary)
        AccentTheme.CYBER_CYAN -> Triple(CyberPrimary, CyberSecondary, CyberTertiary)
        AccentTheme.NEBULA_VIOLET -> Triple(NebulaPrimary, NebulaSecondary, NebulaTertiary)
        AccentTheme.OBSIDIAN_EMERALD -> Triple(EmeraldPrimary, EmeraldSecondary, EmeraldTertiary)
    }

    val colorScheme = buildColorScheme(primary, secondary, tertiary)
    val glassTokens = GlassTokens(
        cardBorder = primary.copy(alpha = 0.28f),
        glowPrimary = primary,
        glowSecondary = secondary
    )

    CompositionLocalProvider(LocalGlassTokens provides glassTokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = UniversalTypography,
            shapes = UniversalShapes,
            content = content
        )
    }
}
