package com.salab.accounting.features.security

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.delay

/**
 * Staff PIN & Privacy Hide Mode manager.
 * Staff PIN hash & lockout state live in salab_security_prefs (excluded from cloud auto-backup).
 */
object StaffModePrefs {
    private const val SECURITY_PREF_NAME = "salab_security_prefs"
    private const val FEATURE_PREF_NAME = "salab_staff_mode_prefs"

    private const val KEY_STAFF_PIN_HASH = "staff_lock_pin_hash"
    private const val KEY_STAFF_FAILED_ATTEMPTS = "staff_pin_failed_attempts"
    private const val KEY_STAFF_LOCKOUT_UNTIL_MS = "staff_pin_lockout_until_ms"

    private const val KEY_FEATURE_ENABLED = "staff_mode_feature_enabled"
    private const val KEY_HIDE_PROFIT = "staff_hide_profit"
    private const val KEY_HIDE_COST = "staff_hide_purchase_cost"
    private const val KEY_HIDE_BANKS = "staff_hide_bank_balances"
    private const val KEY_LOCK_SETTINGS = "staff_lock_settings_backup"
    private const val KEY_LOCK_DELETE = "staff_lock_delete"

    private fun secPrefs(context: Context) =
        context.getSharedPreferences(SECURITY_PREF_NAME, Context.MODE_PRIVATE)

    private fun uiPrefs(context: Context) =
        context.getSharedPreferences(FEATURE_PREF_NAME, Context.MODE_PRIVATE)

    fun isFeatureEnabled(context: Context): Boolean =
        uiPrefs(context).getBoolean(KEY_FEATURE_ENABLED, false)

    fun setFeatureEnabled(context: Context, enabled: Boolean) {
        uiPrefs(context).edit().putBoolean(KEY_FEATURE_ENABLED, enabled).apply()
    }

    fun getStaffPinHash(context: Context): String =
        secPrefs(context).getString(KEY_STAFF_PIN_HASH, "") ?: ""

    fun hasStaffPin(context: Context): Boolean =
        getStaffPinHash(context).isNotBlank()

    fun setStaffPin(context: Context, pin: String) {
        val sp = secPrefs(context)
        if (pin.isBlank()) {
            sp.edit()
                .remove(KEY_STAFF_PIN_HASH)
                .putInt(KEY_STAFF_FAILED_ATTEMPTS, 0)
                .putLong(KEY_STAFF_LOCKOUT_UNTIL_MS, 0L)
                .apply()
        } else {
            val token = if (AccountingEngine.isHashedPinToken(pin)) pin else AccountingEngine.hashPin(pin)
            sp.edit()
                .putString(KEY_STAFF_PIN_HASH, token)
                .putInt(KEY_STAFF_FAILED_ATTEMPTS, 0)
                .putLong(KEY_STAFF_LOCKOUT_UNTIL_MS, 0L)
                .apply()
        }
    }

    fun getLockoutRemainingSeconds(context: Context): Long {
        val untilMs = secPrefs(context).getLong(KEY_STAFF_LOCKOUT_UNTIL_MS, 0L)
        return AccountingEngine.remainingPinLockoutSeconds(System.currentTimeMillis(), untilMs)
    }

    fun verifyStaffPin(context: Context, candidatePin: String): Boolean {
        val stored = getStaffPinHash(context)
        if (stored.isBlank()) return false
        val now = System.currentTimeMillis()
        val sp = secPrefs(context)
        val curFails = sp.getInt(KEY_STAFF_FAILED_ATTEMPTS, 0).coerceAtLeast(0)
        val lockUntil = sp.getLong(KEY_STAFF_LOCKOUT_UNTIL_MS, 0L)
        if (AccountingEngine.remainingPinLockoutSeconds(now, lockUntil) > 0L) return false

        val matched = AccountingEngine.verifyPinToken(candidatePin, stored)
        val next = AccountingEngine.nextPinLockoutState(curFails, matched, now)
        val ed = sp.edit()
            .putInt(KEY_STAFF_FAILED_ATTEMPTS, next.failedAttempts)
            .putLong(KEY_STAFF_LOCKOUT_UNTIL_MS, next.lockoutUntilMs)
        if (matched && AccountingEngine.needsPinHashUpgrade(stored) && AccountingEngine.isValidFourDigitPin(candidatePin)) {
            ed.putString(KEY_STAFF_PIN_HASH, AccountingEngine.hashPin(candidatePin))
        }
        ed.apply()
        return matched
    }

    fun getPermissions(context: Context): StaffPermissions {
        val p = uiPrefs(context)
        return StaffPermissions(
            hideProfit = p.getBoolean(KEY_HIDE_PROFIT, true),
            hidePurchaseCost = p.getBoolean(KEY_HIDE_COST, true),
            hideBankBalances = p.getBoolean(KEY_HIDE_BANKS, true),
            lockSettingsAndBackup = p.getBoolean(KEY_LOCK_SETTINGS, true),
            lockDelete = p.getBoolean(KEY_LOCK_DELETE, true)
        )
    }

    fun setPermissions(context: Context, perms: StaffPermissions) {
        uiPrefs(context).edit()
            .putBoolean(KEY_HIDE_PROFIT, perms.hideProfit)
            .putBoolean(KEY_HIDE_COST, perms.hidePurchaseCost)
            .putBoolean(KEY_HIDE_BANKS, perms.hideBankBalances)
            .putBoolean(KEY_LOCK_SETTINGS, perms.lockSettingsAndBackup)
            .putBoolean(KEY_LOCK_DELETE, perms.lockDelete)
            .apply()
    }
}

@Composable
fun StaffPinSettingsDialog(
    ownerPinHash: String,
    onOpenOwnerPinSetup: () -> Unit,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val hasOwnerPin = ownerPinHash.isNotBlank()
    val hasExistingStaffPin = remember { StaffModePrefs.hasStaffPin(context) }

    var staffPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var perms by remember { mutableStateOf(StaffModePrefs.getPermissions(context)) }
    var errMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Staff PIN & Hide Profit Mode", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!hasOwnerPin) {
                    Surface(
                        color = WarningLight,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Staff PIN ke liye pehle Owner 4-digit PIN set karna zaroori hai.",
                                fontSize = 12.sp,
                                color = WarningOrange,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedButton(onClick = onOpenOwnerPinSetup) {
                                Text("Set Owner PIN")
                            }
                        }
                    }
                } else {
                    Text(
                        if (hasExistingStaffPin) "Staff PIN ON hai. Lock screen par Staff PIN dalte hi limited mode khulega."
                        else "Alag 4-digit Staff PIN set karein — staff sirf billing aur search dekh sakta hai.",
                        fontSize = 11.5.sp,
                        color = TextMuted
                    )
                    OutlinedTextField(
                        value = staffPin,
                        onValueChange = {
                            if (it.length <= 4 && it.all { ch -> ch.isDigit() }) {
                                staffPin = it
                                errMsg = ""
                            }
                        },
                        label = { Text(if (hasExistingStaffPin) "New Staff PIN (optional)" else "Staff 4-Digit PIN *") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = {
                            if (it.length <= 4 && it.all { ch -> ch.isDigit() }) {
                                confirmPin = it
                                errMsg = ""
                            }
                        },
                        label = { Text("Confirm Staff PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(color = BorderSubtle, thickness = 0.7.dp)
                Text("Staff ke liye Restrictions", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                StaffPermRow("Hide Profit & Margins", perms.hideProfit) { perms = perms.copy(hideProfit = it) }
                StaffPermRow("Hide Purchase Cost & Stock Value", perms.hidePurchaseCost) { perms = perms.copy(hidePurchaseCost = it) }
                StaffPermRow("Hide Bank & Cash Balances", perms.hideBankBalances) { perms = perms.copy(hideBankBalances = it) }
                StaffPermRow("Lock Settings, Modules & Backup", perms.lockSettingsAndBackup) { perms = perms.copy(lockSettingsAndBackup = it) }
                StaffPermRow("Disable Bill / Item Delete", perms.lockDelete) { perms = perms.copy(lockDelete = it) }

                if (errMsg.isNotBlank()) {
                    Text(errMsg, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hasExistingStaffPin) {
                    OutlinedButton(onClick = {
                        StaffModePrefs.setStaffPin(context, "")
                        StaffModePrefs.setFeatureEnabled(context, false)
                        Toast.makeText(context, "Staff PIN disabled", Toast.LENGTH_SHORT).show()
                        onSaved()
                    }) {
                        Text("Disable", color = SaleRed)
                    }
                }
                Button(onClick = {
                    if (!hasOwnerPin) {
                        errMsg = "Pehle Owner PIN set karein."
                        return@Button
                    }
                    if (staffPin.isNotEmpty() || confirmPin.isNotEmpty() || !hasExistingStaffPin) {
                        if (!AccountingEngine.isValidFourDigitPin(staffPin) || staffPin != confirmPin) {
                            errMsg = "Staff PIN ke 4 digits match hone chahiye."
                            return@Button
                        }
                        if (AccountingEngine.verifyPinToken(staffPin, ownerPinHash)) {
                            errMsg = "Staff PIN Owner PIN se alag hona chahiye."
                            return@Button
                        }
                        StaffModePrefs.setStaffPin(context, staffPin)
                    }
                    StaffModePrefs.setPermissions(context, perms)
                    StaffModePrefs.setFeatureEnabled(context, true)
                    Toast.makeText(context, "Staff Mode settings saved!", Toast.LENGTH_SHORT).show()
                    onSaved()
                }) {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun StaffPermRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.5.sp, color = TextDark, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun StaffSwitchToOwnerDialog(
    verifyOwnerPin: (String) -> Pair<Boolean, Long>,
    showBiometric: Boolean,
    onBiometricClick: () -> Unit,
    onUnlockedOwner: () -> Unit,
    onDismiss: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf("") }
    var lockSec by remember { mutableStateOf(0L) }

    LaunchedEffect(lockSec) {
        if (lockSec > 0L) {
            delay(1000L)
            lockSec = (lockSec - 1L).coerceAtLeast(0L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Owner Mode Unlock", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Staff Mode se Owner Mode me jaane ke liye Owner 4-digit PIN enter karein.", fontSize = 12.5.sp, color = TextMuted)
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        if (it.length <= 4 && it.all { ch -> ch.isDigit() }) {
                            pinInput = it
                            errMsg = ""
                        }
                    },
                    enabled = lockSec == 0L,
                    label = { Text("Owner 4-Digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (lockSec > 0L) {
                    Text("Locked: ${lockSec}s baad try karein", color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                } else if (errMsg.isNotBlank()) {
                    Text(errMsg, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
                if (showBiometric) {
                    OutlinedButton(onClick = onBiometricClick, modifier = Modifier.fillMaxWidth()) {
                        Text("Use Fingerprint / Face")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = lockSec == 0L,
                onClick = {
                    val (ok, remSec) = verifyOwnerPin(pinInput)
                    if (ok) {
                        onUnlockedOwner()
                    } else {
                        pinInput = ""
                        lockSec = remSec
                        errMsg = if (remSec > 0L) "Locked: ${remSec}s" else "Galat Owner PIN"
                    }
                }
            ) { Text("Unlock Owner") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
