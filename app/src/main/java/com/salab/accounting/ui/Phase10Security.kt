package com.salab.accounting.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppPrefs {
    private const val PREF_NAME = "salab_accounting_prefs"
    private const val KEY_PIN = "app_lock_pin"
    private const val KEY_LAST_BACKUP = "last_backup_ts"
    private const val KEY_AUTO_BACKUP_MODE = "auto_backup_mode"
    private const val KEY_FAV_REPORTS = "fav_report_ids"
    private const val KEY_ACTIVE_FIRM_ID = "active_firm_id"

    private fun prefs(context: Context) = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getPin(context: Context): String = prefs(context).getString(KEY_PIN, "") ?: ""

    fun setPin(context: Context, pin: String) {
        prefs(context).edit().putString(KEY_PIN, pin).apply()
    }

    fun getActiveFirmId(context: Context): Long = prefs(context).getLong(KEY_ACTIVE_FIRM_ID, 0L)

    fun setActiveFirmId(context: Context, firmId: Long) {
        prefs(context).edit().putLong(KEY_ACTIVE_FIRM_ID, firmId).apply()
    }

    fun getLastBackupTs(context: Context): Long = prefs(context).getLong(KEY_LAST_BACKUP, 0L)

    fun markBackupNow(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_BACKUP, System.currentTimeMillis()).apply()
    }

    fun getAutoBackupMode(context: Context): String = prefs(context).getString(KEY_AUTO_BACKUP_MODE, "off") ?: "off"

    fun setAutoBackupMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_AUTO_BACKUP_MODE, mode).apply()
    }

    fun getAutoBackupLabel(context: Context): String {
        val mode = getAutoBackupMode(context)
        val ts = getLastBackupTs(context)
        val lastStr = if (ts > 0L) {
            SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ts))
        } else ""
        return when (mode) {
            "daily" -> if (lastStr.isNotBlank()) "Auto: Daily • $lastStr" else "Auto: Daily enabled"
            "weekly" -> if (lastStr.isNotBlank()) "Auto: Weekly • $lastStr" else "Auto: Weekly enabled"
            else -> if (lastStr.isNotBlank()) "Last: $lastStr" else "Auto backup not enabled."
        }
    }

    fun isAutoBackupIntervalDue(context: Context): Boolean {
        val mode = getAutoBackupMode(context)
        if (mode == "off") return false
        val last = getLastBackupTs(context)
        if (last == 0L) return true
        val elapsed = System.currentTimeMillis() - last
        val intervalMs = when (mode) {
            "daily" -> 24L * 60L * 60L * 1000L
            "weekly" -> 7L * 24L * 60L * 60L * 1000L
            else -> Long.MAX_VALUE
        }
        return elapsed >= intervalMs
    }

    fun isBackupDue(context: Context, txnCount: Int): Boolean {
        if (txnCount <= 0) return false
        val last = getLastBackupTs(context)
        if (last == 0L) return true
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        return (System.currentTimeMillis() - last) > sevenDaysMs
    }

    fun getFavReports(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_FAV_REPORTS, "") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun toggleFavReport(context: Context, reportId: String): Set<String> {
        val cur = getFavReports(context).toMutableSet()
        if (!cur.add(reportId)) cur.remove(reportId)
        prefs(context).edit().putString(KEY_FAV_REPORTS, cur.joinToString(",")).apply()
        return cur
    }

    // Per-firm Printing Bank ID (shown on invoices & highlighted with "✓ PRINTING")
    fun getPrintingBankId(context: Context, firmId: Long): Long =
        prefs(context).getLong("printing_bank_$firmId", 0L)

    fun setPrintingBankId(context: Context, firmId: Long, bankId: Long) {
        prefs(context).edit().putLong("printing_bank_$firmId", bankId).apply()
    }

    // Per-firm Logo & Signature local file paths (offline safe, no Room schema change!)
    fun getFirmLogoPath(context: Context, firmId: Long): String =
        prefs(context).getString("firm_logo_$firmId", "") ?: ""

    fun setFirmLogoPath(context: Context, firmId: Long, path: String) {
        prefs(context).edit().putString("firm_logo_$firmId", path).apply()
    }

    fun getFirmSignPath(context: Context, firmId: Long): String =
        prefs(context).getString("firm_sign_$firmId", "") ?: ""

    fun setFirmSignPath(context: Context, firmId: Long, path: String) {
        prefs(context).edit().putString("firm_sign_$firmId", path).apply()
    }

    fun getFirmActiveFy(context: Context, firmId: Long): String =
        prefs(context).getString("firm_active_fy_$firmId", "") ?: ""

    fun setFirmActiveFy(context: Context, firmId: Long, fyLabel: String) {
        prefs(context).edit().putString("firm_active_fy_$firmId", fyLabel.trim()).apply()
    }

    fun clearFirmPrefs(context: Context, firmId: Long) {
        prefs(context).edit()
            .remove("printing_bank_$firmId")
            .remove("firm_logo_$firmId")
            .remove("firm_sign_$firmId")
            .remove("firm_active_fy_$firmId")
            .apply()
    }
}

@Composable
fun PinLockScreen(
    expectedPin: String,
    onUnlocked: () -> Unit
) {
    var entered by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    fun pushDigit(d: String) {
        if (entered.length < 4) {
            val next = entered + d
            entered = next
            errorMsg = ""
            if (next.length == 4) {
                if (next == expectedPin) {
                    onUnlocked()
                } else {
                    errorMsg = "Galat PIN, dobara try karein"
                    entered = ""
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = BgLight) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(64.dp).clip(CircleShape).background(BrandBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("Salab Accounting Locked", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextDark)
            Text("4-digit PIN enter karein", fontSize = 13.sp, color = TextMuted)
            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { idx ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (idx < entered.length) BrandBlue else Color.LightGray)
                    )
                }
            }

            if (errorMsg.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(errorMsg, color = SaleRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(28.dp))

            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9")
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        row.forEach { digit ->
                            Button(
                                onClick = { pushDigit(digit) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = TextDark),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                                modifier = Modifier.size(68.dp)
                            ) {
                                Text(digit, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(68.dp))
                    Button(
                        onClick = { pushDigit("0") },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = TextDark),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                        modifier = Modifier.size(68.dp)
                    ) {
                        Text("0", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
                        modifier = Modifier.size(68.dp)
                    ) {
                        Icon(Icons.Default.Backspace, contentDescription = "Delete", tint = BrandBlue)
                    }
                }
            }
        }
    }
}

@Composable
fun AppPinSettingsDialog(
    currentPin: String,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Lock (4-Digit PIN)", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (currentPin.isNotBlank()) "PIN Lock abhi ON hai." else "PIN Lock abhi OFF hai.",
                    fontSize = 12.sp,
                    color = if (currentPin.isNotBlank()) SuccessGreen else TextMuted
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) newPin = it },
                    label = { Text("New 4-Digit PIN") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) confirmPin = it },
                    label = { Text("Confirm 4-Digit PIN") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (currentPin.isNotBlank()) {
                    OutlinedButton(onClick = {
                        AppPrefs.setPin(context, "")
                        Toast.makeText(context, "PIN Lock Disabled", Toast.LENGTH_SHORT).show()
                        onSaved("")
                    }) { Text("Disable", color = SaleRed) }
                }
                Button(
                    onClick = {
                        if (newPin.length == 4 && newPin == confirmPin) {
                            AppPrefs.setPin(context, newPin)
                            Toast.makeText(context, "PIN Lock Saved!", Toast.LENGTH_SHORT).show()
                            onSaved(newPin)
                        } else {
                            Toast.makeText(context, "4 digits match hone chahiye", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) { Text("Save PIN") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
