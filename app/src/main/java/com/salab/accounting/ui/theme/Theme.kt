package com.salab.accounting.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BrandBlue = Color(0xFF1565C0)
val BrandBlueLight = Color(0xFFE3F2FD)
val BgLight = Color(0xFFF4F6FA)
val CardWhite = Color(0xFFFFFFFF)
val TextDark = Color(0xFF0F172A)
val TextMuted = Color(0xFF64748B)
val SuccessGreen = Color(0xFF15803D)
val WarningOrange = Color(0xFFEA580C)
val SaleRed = Color(0xFFE53935)

val APP_THEME_OPTIONS = listOf("Trending", "Classic Blue", "Emerald", "Slate", "Crimson")

private fun colorSchemeFor(themeName: String) = when (themeName) {
    "Emerald" -> lightColorScheme(
        primary = Color(0xFF0F766E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCCFBF1),
        background = Color(0xFFF2FBF9),
        surface = CardWhite,
        onSurface = TextDark
    )
    "Slate" -> lightColorScheme(
        primary = Color(0xFF1E293B),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE2E8F0),
        background = Color(0xFFF1F5F9),
        surface = CardWhite,
        onSurface = TextDark
    )
    "Crimson" -> lightColorScheme(
        primary = Color(0xFFB91C1C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFEE2E2),
        background = Color(0xFFFEF2F2),
        surface = CardWhite,
        onSurface = TextDark
    )
    "Classic Blue" -> lightColorScheme(
        primary = Color(0xFF0D47A1),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        background = Color(0xFFF4F6FA),
        surface = CardWhite,
        onSurface = TextDark
    )
    else -> lightColorScheme(
        primary = BrandBlue,
        onPrimary = Color.White,
        primaryContainer = BrandBlueLight,
        background = BgLight,
        surface = CardWhite,
        onSurface = TextDark
    )
}

@Composable
fun SalabAccountingTheme(
    themeName: String = "Trending",
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(themeName),
        content = content
    )
}
