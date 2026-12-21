package com.salab.accounting

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.salab.accounting.data.AppDatabase
import com.salab.accounting.ui.MainScreen
import com.salab.accounting.ui.theme.SalabAccountingTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = AppDatabase.get(this)
        setContent {
            SalabAccountingTheme {
                MainScreen(db = db)
            }
        }
    }
}
