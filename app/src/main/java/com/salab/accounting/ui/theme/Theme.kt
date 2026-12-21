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

private val SalabColors = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = BrandBlueLight,
    background = BgLight,
    surface = CardWhite,
    onSurface = TextDark
)

@Composable
fun SalabAccountingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SalabColors,
        content = content
    )
}
