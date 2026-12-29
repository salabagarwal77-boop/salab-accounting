package com.salab.accounting.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Default palette constants (used for the default "Trending" theme)
private val DefaultPrimary = Color(0xFF1E40AF)      // Deep royal indigo-blue
private val DefaultPrimaryLight = Color(0xFFEFF4FF) // Whisper indigo tint
private val DefaultBgLight = Color(0xFFF3F6FB)      // Soft cool off-white canvas
private val DefaultBorderSubtle = Color(0xFFE2E8F0)
private val DefaultSurfaceTonal = Color(0xFFF8FAFC)

// Reactive snapshot-backed theme tokens so all existing BrandBlue*/BgLight/SurfaceTonal/BorderSubtle
// usages automatically update live when the user switches App Theme.
private val activeBrandPrimary = mutableStateOf(DefaultPrimary)
private val activeBrandPrimaryLight = mutableStateOf(DefaultPrimaryLight)
private val activeBgLight = mutableStateOf(DefaultBgLight)
private val activeBorderSubtle = mutableStateOf(DefaultBorderSubtle)
private val activeSurfaceTonal = mutableStateOf(DefaultSurfaceTonal)

val BrandBlue: Color get() = activeBrandPrimary.value
val BrandBlueLight: Color get() = activeBrandPrimaryLight.value
val BgLight: Color get() = activeBgLight.value
val CardWhite = Color(0xFFFFFFFF)
val TextDark = Color(0xFF0F172A)         // Crisp slate-900 ink
val TextMuted = Color(0xFF64748B)        // Balanced slate-500 secondary text
val SuccessGreen = Color(0xFF059669)     // Refined emerald-600
val WarningOrange = Color(0xFFD97706)    // Warm amber-600
val SaleRed = Color(0xFFDC2626)          // Refined crimson-600 (less harsh than neon red)

// Extended design-system tokens for crisp hairline cards & tonal badges
val BorderSubtle: Color get() = activeBorderSubtle.value
val SurfaceTonal: Color get() = activeSurfaceTonal.value
val SuccessLight = Color(0xFFECFDF5)
val WarningLight = Color(0xFFFFFBEB)
val SaleRedLight = Color(0xFFFEF2F2)

val APP_THEME_OPTIONS = listOf("Trending", "Classic Blue", "Emerald", "Slate", "Crimson")

// Keep color unspecified in Typography so Button / OutlinedButton / TextButton / Chip
// contentColor (LocalContentColor) is never overridden by bodyLarge's merged TextDark color.
private val SalabTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.15.sp
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp
    )
)

private val SalabShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private fun colorSchemeFor(themeName: String) = when (themeName) {
    "Emerald" -> lightColorScheme(
        primary = Color(0xFF0F766E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCCFBF1),
        onPrimaryContainer = Color(0xFF134E4A),
        secondary = Color(0xFF0284C7),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0F2FE),
        onSecondaryContainer = Color(0xFF0C4A6E),
        background = Color(0xFFF2F9F7),
        surface = CardWhite,
        surfaceVariant = Color(0xFFEEF5F3),
        onBackground = TextDark,
        onSurface = TextDark,
        onSurfaceVariant = TextMuted,
        outline = Color(0xFFCBD5E1),
        outlineVariant = Color(0xFFD9E6E2),
        error = SaleRed,
        onError = Color.White,
        errorContainer = SaleRedLight,
        onErrorContainer = Color(0xFF991B1B)
    )
    "Slate" -> lightColorScheme(
        primary = Color(0xFF1E293B),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE2E8F0),
        onPrimaryContainer = Color(0xFF0F172A),
        secondary = Color(0xFF334155),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF1F5F9),
        onSecondaryContainer = Color(0xFF1E293B),
        background = Color(0xFFF1F5F9),
        surface = CardWhite,
        surfaceVariant = Color(0xFFF8FAFC),
        onBackground = TextDark,
        onSurface = TextDark,
        onSurfaceVariant = TextMuted,
        outline = Color(0xFFCBD5E1),
        outlineVariant = BorderSubtle,
        error = SaleRed,
        onError = Color.White,
        errorContainer = SaleRedLight,
        onErrorContainer = Color(0xFF991B1B)
    )
    "Crimson" -> lightColorScheme(
        primary = Color(0xFFB91C1C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFEE2E2),
        onPrimaryContainer = Color(0xFF7F1D1D),
        secondary = Color(0xFF334155),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF1F5F9),
        onSecondaryContainer = Color(0xFF1E293B),
        background = Color(0xFFFBF6F6),
        surface = CardWhite,
        surfaceVariant = Color(0xFFF9F2F2),
        onBackground = TextDark,
        onSurface = TextDark,
        onSurfaceVariant = TextMuted,
        outline = Color(0xFFD1D5DB),
        outlineVariant = Color(0xFFEBDADA),
        error = SaleRed,
        onError = Color.White,
        errorContainer = SaleRedLight,
        onErrorContainer = Color(0xFF991B1B)
    )
    "Classic Blue" -> lightColorScheme(
        primary = Color(0xFF0D47A1),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        onPrimaryContainer = Color(0xFF1E3A8A),
        secondary = Color(0xFF0369A1),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0F2FE),
        onSecondaryContainer = Color(0xFF0C4A6E),
        background = Color(0xFFF3F6FB),
        surface = CardWhite,
        surfaceVariant = SurfaceTonal,
        onBackground = TextDark,
        onSurface = TextDark,
        onSurfaceVariant = TextMuted,
        outline = Color(0xFFCBD5E1),
        outlineVariant = BorderSubtle,
        error = SaleRed,
        onError = Color.White,
        errorContainer = SaleRedLight,
        onErrorContainer = Color(0xFF991B1B)
    )
    else -> lightColorScheme(
        primary = DefaultPrimary,
        onPrimary = Color.White,
        primaryContainer = DefaultPrimaryLight,
        onPrimaryContainer = Color(0xFF1E3A8A),
        secondary = Color(0xFF0284C7),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0F2FE),
        onSecondaryContainer = Color(0xFF0C4A6E),
        background = DefaultBgLight,
        surface = CardWhite,
        surfaceVariant = DefaultSurfaceTonal,
        onBackground = TextDark,
        onSurface = TextDark,
        onSurfaceVariant = TextMuted,
        outline = Color(0xFFCBD5E1),
        outlineVariant = DefaultBorderSubtle,
        error = SaleRed,
        onError = Color.White,
        errorContainer = SaleRedLight,
        onErrorContainer = Color(0xFF991B1B)
    )
}

fun applySalabThemeTokens(themeName: String) {
    val scheme = colorSchemeFor(themeName)
    activeBrandPrimary.value = scheme.primary
    activeBrandPrimaryLight.value = scheme.primaryContainer
    activeBgLight.value = scheme.background
    activeSurfaceTonal.value = scheme.surfaceVariant
    activeBorderSubtle.value = scheme.outlineVariant
}

@Composable
fun SalabAccountingTheme(
    themeName: String = "Trending",
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(themeName),
        typography = SalabTypography,
        shapes = SalabShapes,
        content = content
    )
}
