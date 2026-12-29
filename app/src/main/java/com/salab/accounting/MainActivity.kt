package com.salab.accounting

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.salab.accounting.data.AppDatabase
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.MainScreen
import com.salab.accounting.ui.theme.SalabAccountingTheme
import com.salab.accounting.ui.theme.applySalabThemeTokens

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                Color.TRANSPARENT,
                Color.argb(0x80, 0x1B, 0x1B, 0x1B)
            ),
            navigationBarStyle = SystemBarStyle.light(
                Color.TRANSPARENT,
                Color.argb(0x80, 0x1B, 0x1B, 0x1B)
            )
        )
        val db = AppDatabase.get(this)
        AppPrefs.getGeneralSettings(this)
        AppPrefs.getTransactionSettings(this)
        AppPrefs.getInvoicePrintSettings(this)
        AppPrefs.getTaxGstSettings(this)
        AppPrefs.getItemSettings(this)
        AppPrefs.getPartySettings(this)
        val initialTheme = AppPrefs.getGeneralSettings(this).appTheme
        applySalabThemeTokens(initialTheme)
        setContent {
            var activeTheme by remember { mutableStateOf(initialTheme) }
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
