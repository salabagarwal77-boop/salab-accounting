package com.salab.accounting.ui

import android.content.Intent
import com.salab.accounting.data.GodownEntity
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs


// ---------- ADD / EDIT PARTY DIALOG (WITH PHONE / PAN / AADHAAR & INVOICE PRINT TOGGLES!) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditPartyDialog(
    firmId: Long,
    existing: PartyEntity?,
    defaultState: String = "09-Uttar Pradesh",
    firmGstin: String = "",
    onDismiss: () -> Unit,
    onSave: (PartyEntity) -> Unit
) {
    val context = LocalContext.current
    val ptyCfg = remember { AppPrefs.getPartySettings(context) }
    val existingMeta = remember(existing?.id) {
        existing?.let { AppPrefs.getPartyMeta(context, it.id) } ?: PartyExtraMeta()
    }

    val normalizedFirmState = remember(defaultState, firmGstin) {
        val fromGstin = AccountingEngine.resolveGstStateFromGstin(firmGstin)
        AccountingEngine.normalizeGstState(defaultState.ifBlank { fromGstin.orEmpty() }, "09-Uttar Pradesh")
    }
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var phone by remember(existing?.id) { mutableStateOf(existing?.phone ?: "") }
    var showPhoneOnInv by remember(existing?.id) { mutableStateOf(existingMeta.showPhoneOnInv) }
    var gstin by remember(existing?.id) { mutableStateOf(existing?.gstin ?: "") }
    var selectedState by remember(existing?.id, normalizedFirmState) {
        val initRaw = existing?.state?.takeIf { it.isNotBlank() }
            ?: existing?.gstin?.let { AccountingEngine.resolveGstStateFromGstin(it) }.orEmpty()
        mutableStateOf(AccountingEngine.normalizeGstState(initRaw, normalizedFirmState))
    }
    var stateExpanded by remember { mutableStateOf(false) }
    var pan by remember(existing?.id) { mutableStateOf(existingMeta.pan) }
    var showPanOnInv by remember(existing?.id) { mutableStateOf(if (existing == null) ptyCfg.field2ShowInPrint else existingMeta.showPanOnInv) }
    var aadhar by remember(existing?.id) { mutableStateOf(existingMeta.aadhar) }
    var showAadharOnInv by remember(existing?.id) { mutableStateOf(if (existing == null) ptyCfg.field1ShowInPrint else existingMeta.showAadharOnInv) }
    var extra3 by remember(existing?.id) { mutableStateOf(existingMeta.extraField3.orEmpty()) }
    var showExtra3OnInv by remember(existing?.id) { mutableStateOf(if (existing == null) ptyCfg.field3ShowInPrint else existingMeta.showExtra3OnInv) }
    var extraDate by remember(existing?.id) { mutableStateOf(existingMeta.extraDate.orEmpty()) }
    var showExtraDateOnInv by remember(existing?.id) { mutableStateOf(if (existing == null) ptyCfg.dateFieldShowInPrint else existingMeta.showExtraDateOnInv) }
    var openingLoyaltyText by remember(existing?.id) { mutableStateOf(if (existingMeta.openingLoyaltyPoints > 0.0) fmtItemNum(existingMeta.openingLoyaltyPoints) else "") }
    var addr by remember(existing?.id) { mutableStateOf(existing?.addr ?: "") }
    var shipAddr by remember(existing?.id) { mutableStateOf(existing?.shipAddr ?: "") }
    var groupName by remember(existing?.id) { mutableStateOf(existing?.groupName ?: "General") }
    var balText by remember(existing?.id) { mutableStateOf(if (existing != null) fmtItemNum(existing.bal) else "") }
    var creditLimitText by remember(existing?.id) { mutableStateOf(existing?.creditLimit?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Party" else "Edit Party", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Party Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(15) },
                    label = { Text("Phone Number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPhoneOnInv = !showPhoneOnInv },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = showPhoneOnInv,
                        onCheckedChange = { showPhoneOnInv = it },
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Print Phone No. on Invoice PDF", fontSize = 11.5.sp, color = TextDark)
                }

                if (ptyCfg.gstinEnabled) {
                    OutlinedTextField(
                        value = gstin,
                        onValueChange = { raw ->
                            val prevPrefix = gstin.take(2)
                            val up = raw.uppercase(Locale.US).filter { ch -> ch.isLetterOrDigit() }.take(15)
                            gstin = up
                            val newPrefix = up.take(2)
                            if (newPrefix.length == 2 && newPrefix != prevPrefix) {
                                AccountingEngine.resolveGstStateFromGstin(up)?.let { matched ->
                                    selectedState = matched
                                }
                            }
                        },
                        label = { Text("GSTIN (Optional)") },
                        placeholder = { Text("e.g. 07ABCDE1234F1Z5") },
                        supportingText = if (gstin.length >= 2) {
                            val matchedSt = AccountingEngine.resolveGstStateFromGstin(gstin)
                            val valid15 = AccountingEngine.isValidGstin(gstin)
                            when {
                                valid15 -> {
                                    { Text("Valid GSTIN • ${matchedSt.orEmpty()}", fontSize = 10.5.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold) }
                                }
                                gstin.length == 15 -> {
                                    { Text("Invalid GSTIN format (check PAN / entity / Z char)", fontSize = 10.5.sp, color = WarningOrange, fontWeight = FontWeight.SemiBold) }
                                }
                                matchedSt != null -> {
                                    { Text("State: $matchedSt (${gstin.length}/15 chars)", fontSize = 10.5.sp, color = BrandBlue) }
                                }
                                else -> {
                                    { Text("Unknown state code (${gstin.take(2)}) • ${gstin.length}/15 chars", fontSize = 10.5.sp, color = WarningOrange) }
                                }
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Party State Selector (always visible — drives CGST+SGST vs IGST automatically on invoices!)
                val gstinMatchedState = remember(gstin) { AccountingEngine.resolveGstStateFromGstin(gstin) }
                val hasStateMismatch = gstinMatchedState != null &&
                    AccountingEngine.gstStateCodeOf(gstinMatchedState) != AccountingEngine.gstStateCodeOf(selectedState)
                val willBeInterState = remember(normalizedFirmState, firmGstin, selectedState, gstin) {
                    AccountingEngine.isInterStateGst(normalizedFirmState, firmGstin, selectedState, gstin)
                }
                val firmCodeHint = AccountingEngine.gstStateCodeOf(normalizedFirmState).ifBlank { AccountingEngine.gstStateCodeOf(firmGstin) }
                val partyCodeHint = AccountingEngine.gstStateCodeOf(selectedState)

                ExposedDropdownMenuBox(
                    expanded = stateExpanded,
                    onExpandedChange = { stateExpanded = !stateExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedState,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("State (for GST) *") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = stateExpanded) },
                        supportingText = {
                            if (hasStateMismatch) {
                                Text(
                                    "Dhyan dein: GSTIN code (${gstin.take(2)}) aur State (${partyCodeHint.ifBlank { "?" }}) alag hain.",
                                    fontSize = 10.5.sp,
                                    color = WarningOrange,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Text(
                                    if (willBeInterState) "Inter-State ($firmCodeHint → $partyCodeHint) • IGST lagega"
                                    else "Same State (${partyCodeHint.ifBlank { firmCodeHint }}) • CGST + SGST lagega",
                                    fontSize = 10.5.sp,
                                    color = if (willBeInterState) BrandBlue else SuccessGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = stateExpanded,
                        onDismissRequest = { stateExpanded = false }
                    ) {
                        INDIAN_GST_STATES.forEach { st ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        st,
                                        fontWeight = if (st.equals(selectedState, true)) FontWeight.Bold else FontWeight.Normal,
                                        color = if (st.equals(selectedState, true)) BrandBlue else TextDark
                                    )
                                },
                                onClick = {
                                    selectedState = st
                                    stateExpanded = false
                                }
                            )
                        }
                    }
                }

                if (ptyCfg.field1Enabled || ptyCfg.field2Enabled || ptyCfg.field3Enabled || ptyCfg.dateFieldEnabled) {
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                    Text("Additional Fields", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                }

                if (ptyCfg.field1Enabled) {
                    OutlinedTextField(value = aadhar, onValueChange = { aadhar = it.take(24) }, label = { Text("${ptyCfg.field1Label} (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth().clickable { showAadharOnInv = !showAadharOnInv }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showAadharOnInv, onCheckedChange = { showAadharOnInv = it }, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Print ${ptyCfg.field1Label} on Invoice", fontSize = 11.5.sp, color = TextDark)
                    }
                }

                if (ptyCfg.field2Enabled) {
                    OutlinedTextField(value = pan, onValueChange = { pan = it.uppercase().take(20) }, label = { Text("${ptyCfg.field2Label} (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth().clickable { showPanOnInv = !showPanOnInv }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showPanOnInv, onCheckedChange = { showPanOnInv = it }, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Print ${ptyCfg.field2Label} on Invoice", fontSize = 11.5.sp, color = TextDark)
                    }
                }

                if (ptyCfg.field3Enabled) {
                    OutlinedTextField(value = extra3, onValueChange = { extra3 = it.take(40) }, label = { Text("${ptyCfg.field3Label} (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth().clickable { showExtra3OnInv = !showExtra3OnInv }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showExtra3OnInv, onCheckedChange = { showExtra3OnInv = it }, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Print ${ptyCfg.field3Label} on Invoice", fontSize = 11.5.sp, color = TextDark)
                    }
                }

                if (ptyCfg.dateFieldEnabled) {
                    OutlinedTextField(
                        value = extraDate,
                        onValueChange = { extraDate = it },
                        label = { Text("${ptyCfg.dateFieldLabel} (YYYY-MM-DD)") },
                        singleLine = true,
                        trailingIcon = { IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, extraDate) { extraDate = it } }) { Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp)) } },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth().clickable { showExtraDateOnInv = !showExtraDateOnInv }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showExtraDateOnInv, onCheckedChange = { showExtraDateOnInv = it }, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Print ${ptyCfg.dateFieldLabel} on Invoice", fontSize = 11.5.sp, color = TextDark)
                    }
                }

                HorizontalDivider(color = Color(0xFFE2E8F0))
                OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Billing Address") }, modifier = Modifier.fillMaxWidth())
                if (ptyCfg.shippingAddressEnabled) {
                    OutlinedTextField(value = shipAddr, onValueChange = { shipAddr = it }, label = { Text("Shipping Address (Optional)") }, modifier = Modifier.fillMaxWidth())
                }
                if (ptyCfg.partyGroupingEnabled) {
                    OutlinedTextField(value = groupName, onValueChange = { groupName = it }, label = { Text("Group (General / Wholesale / Retail)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (ptyCfg.loyaltyPointsEnabled) {
                    OutlinedTextField(value = openingLoyaltyText, onValueChange = { openingLoyaltyText = cleanNumericTyping(openingLoyaltyText, it) }, label = { Text("Opening / Manual Loyalty Points") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(
                    value = balText,
                    onValueChange = { if (existing == null) balText = cleanNumericTyping(balText, it) },
                    readOnly = existing != null,
                    enabled = existing == null,
                    placeholder = { Text("0") },
                    label = { Text(if (existing == null) "Opening Balance (+ Get / - Give)" else "Live Balance (Read-Only — Use Voucher)") },
                    supportingText = if (existing != null) {
                        { Text("Balance badalne ke liye Payment-In / Payment-Out voucher use karein.", fontSize = 10.5.sp, color = TextMuted) }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = creditLimitText,
                    onValueChange = { creditLimitText = cleanNumericTyping(creditLimitText, it) },
                    placeholder = { Text("0") },
                    label = { Text("Credit Limit (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        if (ptyCfg.gstinEnabled && gstin.isNotBlank() && !AccountingEngine.isValidGstin(gstin)) {
                            Toast.makeText(context, "Valid 15-char GSTIN dalein ya field khali chhodein", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                        val partyId = existing?.id ?: AccountingEngine.nextId()
                        AppPrefs.setPartyMeta(
                            context,
                            partyId,
                            PartyExtraMeta(
                                aadhar = aadhar.trim(),
                                pan = pan.trim().uppercase(),
                                showPhoneOnInv = showPhoneOnInv,
                                showPanOnInv = showPanOnInv,
                                showAadharOnInv = showAadharOnInv,
                                extraField3 = extra3.trim().takeIf { it.isNotEmpty() },
                                showExtra3OnInv = showExtra3OnInv,
                                extraDate = extraDate.trim().takeIf { it.isNotEmpty() },
                                showExtraDateOnInv = showExtraDateOnInv,
                                openingLoyaltyPoints = (AccountingEngine.parseFiniteDoubleOrNull(openingLoyaltyText) ?: 0.0).coerceAtLeast(0.0)
                            )
                        )
                        onSave(
                            PartyEntity(
                                id = partyId,
                                firmId = firmId,
                                name = name.trim(),
                                phone = phone.trim(),
                                gstin = gstin.trim().uppercase(),
                                addr = addr.trim(),
                                shipAddr = shipAddr.trim(),
                                state = AccountingEngine.normalizeGstState(selectedState, normalizedFirmState),
                                groupName = groupName.trim().ifBlank { "General" },
                                bal = existing?.bal ?: (AccountingEngine.parseFiniteDoubleOrNull(balText) ?: 0.0),
                                creditLimit = AccountingEngine.parseFiniteDoubleOrNull(creditLimitText) ?: 0.0,
                                lastDate = existing?.lastDate?.ifBlank { today } ?: today
                            )
                        )
                    } else {
                        Toast.makeText(context, "Party Name required hai", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

