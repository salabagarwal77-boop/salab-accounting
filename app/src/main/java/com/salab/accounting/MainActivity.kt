package com.salab.accounting

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.salab.accounting.data.AppDatabase
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.AppStrings
import com.salab.accounting.ui.MainScreen
import com.salab.accounting.ui.theme.SalabAccountingTheme
import com.salab.accounting.ui.theme.applySalabThemeTokens

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = AppDatabase.get(this)
        val initialGeneral = AppPrefs.getGeneralSettings(this)
        AppPrefs.getTransactionSettings(this)
        AppPrefs.getInvoicePrintSettings(this)
        AppPrefs.getTaxGstSettings(this)
        AppPrefs.getItemSettings(this)
        AppPrefs.getPartySettings(this)
        val initialTheme = initialGeneral.appTheme
        applySalabThemeTokens(initialTheme)
        AppStrings.setLanguage(initialGeneral.appLanguage)

        fun applyBars(isDark: Boolean) {
            val style = if (isDark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    Color.TRANSPARENT,
                    Color.argb(0x80, 0x1B, 0x1B, 0x1B)
                )
            }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }
        applyBars(initialTheme == "Dark")

        setContent {
            var activeTheme by remember { mutableStateOf(initialTheme) }
            LaunchedEffect(activeTheme) {
                applyBars(activeTheme == "Dark")
            }
            SalabAccountingTheme(themeName = activeTheme) {
                MainScreen(
                    db = db,
                    onThemeChanged = { newTheme ->
                        applySalabThemeTokens(newTheme)
                        activeTheme = newTheme
                    }
                )
            }
        }
    }
}
