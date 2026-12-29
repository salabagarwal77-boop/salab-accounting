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

data class SizeVariant(
    val name: String,
    val stock: Double = 0.0,
    val rate: Double = 0.0,
    val wholeRate: Double = 0.0,
    val remark: String? = null
)

fun parseVariants(json: String): List<SizeVariant> {
    return try {
        val type = object : TypeToken<List<SizeVariant>>() {}.type
        Gson().fromJson<List<SizeVariant>>(json, type) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

fun variantsToJson(list: List<SizeVariant>): String = Gson().toJson(list)

private fun fmtItemNum(v: Double): String =
    if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v)

private fun fmtItemStock1(v: Double): String =
    if (v % 1.0 == 0.0) "%.1f".format(Locale.US, v) else "%.2f".format(Locale.US, v)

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

// ---------- PARTY DETAILS SHEET ----------

private data class PartyAgeingStats(
    val b0: Double, val c0: Int,
    val b30: Double, val c30: Int,
    val b60: Double, val c60: Int,
    val b90: Double, val c90: Int,
    val total: Double
)

private data class AgeingChipSpec(
    val key: String,
    val label: String,
    val amount: Double,
    val count: Int,
    val tint: Color
)

@Composable
private fun PartyPendingBillsCard(
    pendingBills: List<AccountingEngine.PendingBillRow>,
    isReceivable: Boolean,
    onOpenBill: ((TxnEntity) -> Unit)?
) {
    var expanded by remember { mutableStateOf(true) }
    var selectedBucket by remember(pendingBills.size, isReceivable) { mutableStateOf("All") }
    var showAllRows by remember(selectedBucket, pendingBills.size) { mutableStateOf(false) }

    val bucketTotals = remember(pendingBills) {
        var s0 = 0.0; var n0 = 0
        var s30 = 0.0; var n30 = 0
        var s60 = 0.0; var n60 = 0
        var s90 = 0.0; var n90 = 0
        pendingBills.forEach { pb ->
            when {
                pb.ageDays <= 30L -> { s0 += pb.remainingDue; n0++ }
                pb.ageDays <= 60L -> { s30 += pb.remainingDue; n30++ }
                pb.ageDays <= 90L -> { s60 += pb.remainingDue; n60++ }
                else -> { s90 += pb.remainingDue; n90++ }
            }
        }
        PartyAgeingStats(
            b0 = AccountingEngine.round2(s0), c0 = n0,
            b30 = AccountingEngine.round2(s30), c30 = n30,
            b60 = AccountingEngine.round2(s60), c60 = n60,
            b90 = AccountingEngine.round2(s90), c90 = n90,
            total = AccountingEngine.round2(s0 + s30 + s60 + s90)
        )
    }

    val filteredBills = remember(pendingBills, selectedBucket) {
        when (selectedBucket) {
            "0-30" -> pendingBills.filter { it.ageDays <= 30L }
            "31-60" -> pendingBills.filter { it.ageDays in 31L..60L }
            "61-90" -> pendingBills.filter { it.ageDays in 61L..90L }
            "90+" -> pendingBills.filter { it.ageDays > 90L }
            else -> pendingBills
        }
    }
    val visibleBills = if (showAllRows) filteredBills else filteredBills.take(5)

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, BrandBlueLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        "Pending Bills (${pendingBills.size})",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = BrandBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${if (isReceivable) "Receivable" else "Payable"} • Tap bucket to filter",
                        fontSize = 10.5.sp,
                        color = TextMuted
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "₹${fmtItemNum(bucketTotals.total)}",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (bucketTotals.b90 > 0.005) SaleRed else if (isReceivable) SuccessGreen else WarningOrange,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Ageing Bucket Chips (0-30d, 31-60d, 61-90d, 90+d)
            val bucketSpecs = listOf(
                AgeingChipSpec("All", "All", bucketTotals.total, pendingBills.size, BrandBlue),
                AgeingChipSpec("0-30", "0–30d", bucketTotals.b0, bucketTotals.c0, SuccessGreen),
                AgeingChipSpec("31-60", "31–60d", bucketTotals.b30, bucketTotals.c30, WarningOrange),
                AgeingChipSpec("61-90", "61–90d", bucketTotals.b60, bucketTotals.c60, Color(0xFFC2410C)),
                AgeingChipSpec("90+", "90+d", bucketTotals.b90, bucketTotals.c90, SaleRed)
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bucketSpecs.forEach { spec ->
                    val isSel = selectedBucket == spec.key
                    val activeTint = if (spec.amount > 0.005 || spec.key == "All") spec.tint else TextMuted
                    Surface(
                        color = if (isSel) activeTint.copy(alpha = 0.14f) else Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            if (isSel) 1.3.dp else 0.9.dp,
                            if (isSel) activeTint else Color(0xFFE2E8F0)
                        ),
                        modifier = Modifier.clickable {
                            selectedBucket = if (isSel && spec.key != "All") "All" else spec.key
                            if (!expanded) expanded = true
                        }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                if (spec.count > 0) "${spec.label} (${spec.count})" else spec.label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = activeTint,
                                maxLines = 1
                            )
                            Text(
                                "₹${fmtItemNum(spec.amount)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (spec.amount > 0.005) activeTint else TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (expanded) {
                HorizontalDivider(color = Color(0xFFF1F5F9))
                if (filteredBills.isEmpty()) {
                    Text(
                        "Is ageing bucket me koi pending bill nahi hai.",
                        fontSize = 11.5.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        visibleBills.forEach { pb ->
                            val ageColor = when {
                                pb.ageDays > 90L -> SaleRed
                                pb.ageDays > 60L -> Color(0xFFC2410C)
                                pb.ageDays > 30L -> WarningOrange
                                else -> SuccessGreen
                            }
                            Surface(
                                color = Color(0xFFF8FAFC),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(0.8.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenBill?.invoke(pb.txn) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                "${pb.txn.no.ifBlank { "Bill" }} • ${formatDisplayDateShort(pb.txn.date)}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextDark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Surface(
                                                color = ageColor.copy(alpha = 0.13f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    "${pb.ageDays}d",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ageColor,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (pb.allocatedPaid > 0.005) {
                                            Text(
                                                "Orig ₹${fmtItemNum(pb.originalDue)} • Paid/Adj ₹${fmtItemNum(pb.allocatedPaid)}",
                                                fontSize = 10.sp,
                                                color = TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        "₹${fmtItemNum(pb.remainingDue)}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (pb.ageDays > 60L) SaleRed else TextDark,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (filteredBills.size > 5) {
                            Text(
                                if (showAllRows) "Show less" else "Show all ${filteredBills.size} pending bills",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandBlue,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clickable { showAllRows = !showAllRows }
                                    .padding(vertical = 4.dp, horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class PartyEntryOption(
    val key: String,
    val shortLabel: String,
    val fullLabel: String,
    val icon: ImageVector,
    val tint: Color
)

@Composable
private fun PartyEntryGridSection(
    sectionTitle: String,
    options: List<PartyEntryOption>,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(sectionTitle, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
        options.chunked(2).forEach { rowOpts ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowOpts.forEach { opt ->
                    Surface(
                        color = BgLight,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, opt.tint.copy(alpha = 0.2f)),
                        modifier = Modifier.weight(1f).clickable { onSelect(opt.key) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(opt.tint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(opt.icon, contentDescription = opt.fullLabel, tint = opt.tint, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                opt.fullLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                maxLines = 2,
                                lineHeight = 14.sp,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (rowOpts.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartyDetailsSheet(
    firm: FirmEntity?,
    party: PartyEntity,
    banks: List<BankEntity> = emptyList(),
    partyTxns: List<TxnEntity>,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTakePayment: (() -> Unit)? = null,
    onAddSale: (() -> Unit)? = null,
    onOpenTxn: ((TxnEntity) -> Unit)? = null,
    onDeleteTxn: ((TxnEntity) -> Unit)? = null,
    onQuickVoucher: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val printingBank = remember(banks, firm?.id) {
        firm?.let { f -> banks.find { it.id == AppPrefs.getPrintingBankId(context, f.id) } }
    }
    val ptyCfg = AppPrefs.getPartySettings(context)
    val genCfg = AppPrefs.getGeneralSettings(context)
    val partyMeta = AppPrefs.getPartyMeta(context, party.id)
    val liveLoyaltyPts = remember(party.id, partyMeta.openingLoyaltyPoints, partyTxns, ptyCfg.loyaltyPointsPer100) {
        AccountingEngine.computePartyLoyaltyPoints(party.id, partyMeta.openingLoyaltyPoints, ptyCfg.loyaltyPointsPer100, partyTxns)
    }
    val todayStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val isPartyReceivable = party.bal >= 0.0
    val pendingBills = remember(party.id, party.bal, partyTxns, todayStr) {
        if (abs(party.bal) > 0.005) {
            AccountingEngine.computePendingBills(party.id, isPartyReceivable, partyTxns, todayStr)
        } else emptyList()
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var showTopMenu by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showPartyQuickSheet by remember { mutableStateOf(false) }
    var txnSearch by remember { mutableStateOf("") }
    var txnFilter by remember { mutableStateOf("All") }

    val filteredTxns = remember(partyTxns, txnSearch, txnFilter) {
        partyTxns
            .filter { t ->
                txnSearch.isBlank() ||
                    t.type.contains(txnSearch, ignoreCase = true) ||
                    t.no.contains(txnSearch, ignoreCase = true) ||
                    t.date.contains(txnSearch, ignoreCase = true) ||
                    t.itemsJson.contains(txnSearch, ignoreCase = true)
            }
            .filter { t ->
                when (txnFilter) {
                    "All" -> true
                    "Due Only" -> t.balDue > 0.0
                    else -> t.type == txnFilter
                }
            }
    }

    val partySalesOptions = remember(genCfg) {
        buildList {
            add(PartyEntryOption("Sale", "Sale", "Sale Invoice", Icons.Default.Receipt, SaleRed))
            add(PartyEntryOption("Payment-In", "Pay-In", "Payment-In", Icons.Default.ArrowDownward, SuccessGreen))
            add(PartyEntryOption("Sale Return", "Sale Ret", "Sale Return (Cr Note)", Icons.Default.AssignmentReturn, WarningOrange))
            if (genCfg.enableEstimate) add(PartyEntryOption("Quotation", "Quotation", "Estimate / Quotation", Icons.Default.Description, BrandBlue))
            if (genCfg.enableProformaInvoice) add(PartyEntryOption("Proforma Invoice", "Proforma", "Proforma Invoice", Icons.Default.RequestQuote, BrandBlue))
            if (genCfg.enableSalePurchaseOrder) add(PartyEntryOption("Sale Order", "Sale Order", "Sale Order", Icons.Default.Event, BrandBlue))
            if (genCfg.enableDeliveryChallan) add(PartyEntryOption("Delivery Challan", "Challan", "Delivery Challan", Icons.Default.SwapHoriz, BrandBlue))
        }
    }
    val partyPurchaseOptions = remember(genCfg) {
        buildList {
            add(PartyEntryOption("Purchase", "Purchase", "Purchase Bill", Icons.Default.ShoppingCart, BrandBlue))
            add(PartyEntryOption("Payment-Out", "Pay-Out", "Payment-Out", Icons.Default.ArrowUpward, SaleRed))
            add(PartyEntryOption("Purchase Return", "Purch Ret", "Purchase Return (Dr Note)", Icons.Default.Undo, WarningOrange))
            if (genCfg.enableSalePurchaseOrder) add(PartyEntryOption("Purchase Order", "Purch Order", "Purchase Order", Icons.Default.ReceiptLong, BrandBlue))
        }
    }
    val quickStripOptions = remember(party.bal, partySalesOptions, partyPurchaseOptions) {
        if (party.bal < 0.0) partyPurchaseOptions + partySalesOptions
        else partySalesOptions.take(2) + partyPurchaseOptions.take(2) + partySalesOptions.drop(2) + partyPurchaseOptions.drop(2)
    }

    fun openPartyVoucher(vKey: String) {
        when (vKey) {
            "Sale" -> onAddSale?.invoke()
            "Payment-In" -> onTakePayment?.invoke()
            else -> onQuickVoucher?.invoke(vKey)
        }
    }

    fun sendReminder() {
        val firmName = firm?.name ?: "our firm"
        val label = if (party.bal >= 0) "pending balance" else "payable balance"
        val billsHint = if (pendingBills.isNotEmpty()) {
            val oldestAge = pendingBills.maxOfOrNull { it.ageDays } ?: 0L
            " (${pendingBills.size} pending bill(s), oldest ${oldestAge}d)"
        } else ""
        val msg = "Namaste ${party.name}, $firmName ki taraf se reminder: Aapka $label Rs. %.2f$billsHint hai. Kripya jaldi clear karein. Dhanyavaad!".format(abs(party.bal))
        val digits = party.phone.filter { it.isDigit() }
        try {
            if (digits.length >= 10) {
                val phoneWithCode = if (digits.length == 10) "91$digits" else digits
                val uri = Uri.parse("https://wa.me/$phoneWithCode?text=${Uri.encode(msg)}")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } else {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, msg)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Send Payment Reminder"))
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    val partyInitials = remember(party.name) {
        val parts = party.name.trim().split(Regex("\\s+")).mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() }
        when {
            parts.size >= 2 -> parts[0] + parts[1]
            parts.size == 1 -> parts[0]
            else -> "P"
        }
    }
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = {
                        Text("Party Details", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    actions = {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Party", tint = primaryTone)
                        }
                        Box {
                            IconButton(onClick = { showTopMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                            }
                            DropdownMenu(expanded = showTopMenu, onDismissRequest = { showTopMenu = false }) {
                                if (firm != null) {
                                    DropdownMenuItem(
                                        text = { Text("Share Ledger Statement PDF") },
                                        leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                        onClick = {
                                            showTopMenu = false
                                            NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Edit Party Details") },
                                    leadingIcon = { Icon(Icons.Default.Edit, null, tint = TextDark) },
                                    onClick = { showTopMenu = false; onEdit() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete Party", color = SaleRed) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                    onClick = { showTopMenu = false; confirmDelete = true }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            if (onTakePayment != null || onAddSale != null || onQuickVoucher != null) {
                val isPayableParty = party.bal < 0.0
                Surface(color = Color.White, shadowElevation = 10.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { openPartyVoucher(if (isPayableParty) "Payment-Out" else "Payment-In") },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (isPayableParty) WarningLight else primarySoft,
                                    contentColor = if (isPayableParty) WarningOrange else primaryTone
                                ),
                                border = BorderStroke(1.dp, (if (isPayableParty) WarningOrange else primaryTone).copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Text(
                                    if (isPayableParty) "Payment-Out" else "Take Payment",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { showPartyQuickSheet = true },
                                shape = RoundedCornerShape(14.dp),
                                color = primaryTone
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "All Entries", tint = Color.White, modifier = Modifier.size(18.dp))
                                    Text("All", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = Color.White, maxLines = 1, softWrap = false)
                                }
                            }
                            Button(
                                onClick = { openPartyVoucher(if (isPayableParty) "Purchase" else "Sale") },
                                colors = ButtonDefaults.buttonColors(containerColor = if (isPayableParty) primaryTone else SaleRed, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Text(
                                    if (isPayableParty) "Add Purchase" else "Add Sale",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 10.dp, top = 2.dp)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(primarySoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(partyInitials, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, maxLines = 1)
                            }
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    party.name.uppercase(),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = TextDark,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (party.phone.isNotBlank()) {
                                    Text(
                                        "Ph: ${party.phone}${if (partyMeta.showPhoneOnInv) " (Inv ✓)" else " (Hidden)"}",
                                        fontSize = 12.sp,
                                        color = TextMuted
                                    )
                                } else {
                                    Text(
                                        "Add Phone / PAN / Aadhaar",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandBlue,
                                        modifier = Modifier.clickable { onEdit() }
                                    )
                                }
                                if (ptyCfg.gstinEnabled && party.gstin.isNotBlank()) {
                                    Text("GSTIN: ${party.gstin}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (party.state.isNotBlank()) {
                                    val isPartyInter = AccountingEngine.isInterStateGst(
                                        firm?.state.orEmpty(), firm?.gstin.orEmpty(), party.state, party.gstin
                                    )
                                    Text(
                                        "State: ${party.state} • ${if (isPartyInter) "IGST" else "CGST+SGST"}",
                                        fontSize = 11.sp,
                                        color = if (isPartyInter) BrandBlue else SuccessGreen,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable { onEdit() }
                                    )
                                }
                                if (ptyCfg.field1Enabled && partyMeta.aadhar.isNotBlank()) {
                                    Text("${ptyCfg.field1Label}: ${partyMeta.aadhar}${if (partyMeta.showAadharOnInv && ptyCfg.field1ShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.field2Enabled && partyMeta.pan.isNotBlank()) {
                                    Text("${ptyCfg.field2Label}: ${partyMeta.pan}${if (partyMeta.showPanOnInv && ptyCfg.field2ShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.field3Enabled && !partyMeta.extraField3.isNullOrBlank()) {
                                    Text("${ptyCfg.field3Label}: ${partyMeta.extraField3}${if (partyMeta.showExtra3OnInv && ptyCfg.field3ShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.dateFieldEnabled && !partyMeta.extraDate.isNullOrBlank()) {
                                    Text("${ptyCfg.dateFieldLabel}: ${partyMeta.extraDate}${if (partyMeta.showExtraDateOnInv && ptyCfg.dateFieldShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.loyaltyPointsEnabled) {
                                    Text("Loyalty Points: ${fmtItemNum(liveLoyaltyPts)} pts", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(
                                    color = if (party.bal >= 0) SuccessLight else WarningLight,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, (if (party.bal >= 0) SuccessGreen else WarningOrange).copy(alpha = 0.28f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (party.bal >= 0) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                                            contentDescription = null,
                                            tint = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            "${if (party.bal >= 0) "Get" else "Give"}: ₹ %.0f".format(abs(party.bal)),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Text(
                                    if (party.creditLimit > 0) "Credit Limit: ₹ %.0f".format(party.creditLimit) else "No Credit Limit Set",
                                    fontSize = 11.sp,
                                    color = TextDark.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (party.addr.isNotBlank()) {
                            Text(
                                party.addr,
                                fontSize = 11.sp,
                                color = TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                            )
                        }

                        HorizontalDivider(color = Color(0xFFE2E8F0), modifier = Modifier.padding(top = 6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { sendReminder() },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Reminder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(modifier = Modifier.width(1.dp).height(24.dp).background(Color(0xFFE2E8F0)))
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable {
                                        if (firm != null) {
                                            NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns)
                                        }
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Statement", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (onTakePayment != null || onAddSale != null || onQuickVoucher != null) {
                item(key = "party_quick_entry_strip") {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Quick New Entry", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                                Text(
                                    "See All (${partySalesOptions.size + partyPurchaseOptions.size})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandBlue,
                                    modifier = Modifier.clickable { showPartyQuickSheet = true }
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                quickStripOptions.forEach { opt ->
                                    Surface(
                                        color = opt.tint.copy(alpha = 0.09f),
                                        shape = RoundedCornerShape(20.dp),
                                        border = BorderStroke(1.dp, opt.tint.copy(alpha = 0.3f)),
                                        modifier = Modifier.clickable { openPartyVoucher(opt.key) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(opt.icon, contentDescription = opt.fullLabel, tint = opt.tint, modifier = Modifier.size(15.dp))
                                            Text(
                                                opt.shortLabel,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = opt.tint,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pendingBills.isNotEmpty()) {
                item(key = "pending_bills_ageing") {
                    PartyPendingBillsCard(
                        pendingBills = pendingBills,
                        isReceivable = isPartyReceivable,
                        onOpenBill = onOpenTxn
                    )
                }
            }

            item {
                Surface(color = Color.White, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = txnSearch,
                            onValueChange = { txnSearch = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 14.sp),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                    if (txnSearch.isEmpty()) Text("Search Transactions", color = TextMuted, fontSize = 14.sp)
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            IconButton(onClick = { showFilterMenu = true }) {
                                Icon(
                                    Icons.Default.FilterList,
                                    contentDescription = "Filter",
                                    tint = if (txnFilter == "All") BrandBlue else SaleRed
                                )
                            }
                            DropdownMenu(expanded = showFilterMenu, onDismissRequest = { showFilterMenu = false }) {
                                listOf("All", "Sale", "Purchase", "Payment-In", "Payment-Out", "Sale Return", "Purchase Return", "Quotation", "Proforma Invoice", "Sale Order", "Purchase Order", "Delivery Challan", "Opening Adj", "Transfer", "Due Only").forEach { f ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (f == txnFilter) "✓ $f" else f,
                                                fontWeight = if (f == txnFilter) FontWeight.Bold else FontWeight.Normal,
                                                color = if (f == txnFilter) BrandBlue else TextDark
                                            )
                                        },
                                        onClick = { txnFilter = f; showFilterMenu = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (txnFilter != "All") {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = true,
                            onClick = { txnFilter = "All" },
                            label = { Text("Filter: $txnFilter  ✕", fontSize = 11.sp) }
                        )
                    }
                }
            }

            if (filteredTxns.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (partyTxns.isEmpty()) "Is party ka abhi koi transaction nahi hai" else "Search/Filter me koi transaction nahi mila",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(filteredTxns, key = { it.id }) { t ->
                    var rowMenuExpanded by remember { mutableStateOf(false) }
                    val isPayment = t.type == "Payment-In" || t.type == "Payment-Out"
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTxn?.invoke(t) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(t.type, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                Column(horizontalAlignment = Alignment.End) {
                                    if (t.no.isNotBlank()) Text("#${t.no}", fontSize = 12.sp, color = TextMuted)
                                    Text(formatDisplayDateShort(t.date), fontSize = 11.5.sp, color = TextMuted)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.weight(1f)) {
                                    Column {
                                        Text("Total", fontSize = 11.sp, color = TextMuted)
                                        Text("₹ %.0f".format(t.total), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, softWrap = false)
                                    }
                                    Column {
                                        Text(if (isPayment) "Mode" else "Balance", fontSize = 11.sp, color = TextMuted)
                                        Text(
                                            if (isPayment) t.payMode else if (t.balDue > 0) "₹ %.0f".format(t.balDue) else "Paid",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isPayment) BrandBlue else if (t.balDue > 0) TextDark else SuccessGreen,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (firm != null) {
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { NativeExportUtils.generateThermalReceiptPdf(context, firm, t, printingBank, party) }
                                        ) {
                                            Icon(Icons.Default.Print, contentDescription = "Thermal Print", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { NativeExportUtils.shareOrPrintInvoice(context, firm, t, party, printingBank) }
                                        ) {
                                            Icon(Icons.Default.Share, contentDescription = "Share PDF", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Box {
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { rowMenuExpanded = true }
                                        ) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                        DropdownMenu(expanded = rowMenuExpanded, onDismissRequest = { rowMenuExpanded = false }) {
                                            DropdownMenuItem(
                                                text = { Text("View / Edit") },
                                                leadingIcon = { Icon(Icons.Default.Edit, null, tint = BrandBlue) },
                                                onClick = { rowMenuExpanded = false; onOpenTxn?.invoke(t) }
                                            )
                                            if (firm != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Share A4 PDF") },
                                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                                    onClick = { rowMenuExpanded = false; NativeExportUtils.shareOrPrintInvoice(context, firm, t, party, printingBank) }
                                                )
                                            }
                                            if (onDeleteTxn != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Delete", color = SaleRed) },
                                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                                    onClick = { rowMenuExpanded = false; deletingTxn = t }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPartyQuickSheet) {
        val partySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPartyQuickSheet = false },
            sheetState = partySheetState,
            containerColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("New Entry for ${party.name}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)

                val onPickOption: (String) -> Unit = { vKey ->
                    showPartyQuickSheet = false
                    openPartyVoucher(vKey)
                }
                if (party.bal < 0.0) {
                    PartyEntryGridSection("PURCHASE & PAYMENTS", partyPurchaseOptions, onPickOption)
                    PartyEntryGridSection("SALES & RECEIPTS", partySalesOptions, onPickOption)
                } else {
                    PartyEntryGridSection("SALES & RECEIPTS", partySalesOptions, onPickOption)
                    PartyEntryGridSection("PURCHASE & PAYMENTS", partyPurchaseOptions, onPickOption)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Party?") },
            text = { Text("\"${party.name}\" ko delete karna chahte hain?${if (abs(party.bal) > 0.01 || partyTxns.isNotEmpty()) "\n\nWarning: Balance ₹%.2f aur ${partyTxns.size} linked entries maujood hain!".format(party.bal) else ""}") },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    deletingTxn?.let { target ->
        var delPinOk by remember(target.id) { mutableStateOf(!(AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank())) }
        if (!delPinOk) {
            PinVerifyDialog(expectedPin = AppPrefs.getPin(context), actionLabel = "Delete ${target.type}", onVerified = { delPinOk = true }, onDismiss = { deletingTxn = null })
        } else AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete ${target.type} #${target.no}?") },
            text = { Text("Delete karne par party balance aur stock reverse ho jayega.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        val toDel = target
                        deletingTxn = null
                        onDeleteTxn?.invoke(toDel)
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
        )
    }
}

// ---------- ITEM DETAILS SHEET (MATCHES REFERENCE SCREENSHOT 1000179879.jpg!) ----------

private data class ItemLedgerRow(
    val title: String,
    val sub: String,
    val qtyText: String,
    val amtText: String,
    val isNegative: Boolean,
    val sortDate: String,
    val txn: TxnEntity? = null,
    val prod: ProductionEntity? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailsSheet(
    firm: FirmEntity,
    item: ItemEntity,
    boms: List<BomEntity>,
    txns: List<TxnEntity>,
    productions: List<ProductionEntity>,
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    onBack: () -> Unit,
    onEditItem: () -> Unit,
    onOpenSizeMatrix: () -> Unit,
    onAdjustStock: (variantName: String) -> Unit,
    onManufacture: (variantName: String) -> Unit,
    onOpenTxn: (TxnEntity) -> Unit,
    onEditProduction: (ProductionEntity) -> Unit,
    onDeleteItem: () -> Unit
) {
    val context = LocalContext.current
    val variants = remember(item.variantsJson) { parseVariants(item.variantsJson) }
    val itemMeta = AppPrefs.getItemMeta(context, item.id)
    val mfgCostUnit = remember(item.id, item.purchRate, boms, liveRmRates) {
        AccountingEngine.computeItemBomMfgCost(item, boms, "", liveRmRates)
    }
    val effectiveCostRate = if (item.purchRate > 0.0) item.purchRate else if (mfgCostUnit > 0.0) mfgCostUnit else 0.0
    val stockValue = item.stock * effectiveCostRate
    var showMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val ledgerRows = remember(item.id, txns, productions) {
        val list = mutableListOf<ItemLedgerRow>()
        txns.forEach { t ->
            val lines: List<BillLine> = AccountingEngine.safeParseBillLines(t.itemsJson)
            lines.filter { it.itemId == item.id }.forEach { l ->
                val isOut = t.type in listOf("Sale", "Delivery Challan", "Purchase Return")
                val vqMap = l.variantQtys
                val vDesc = when {
                    !vqMap.isNullOrEmpty() -> vqMap.entries.filter { it.value > 0.0 }.joinToString(", ") { "${it.key}:${fmtItemNum(it.value)}" }
                    l.variantName.isNotBlank() -> l.variantName
                    else -> ""
                }
                val titleStr = if (t.type == "Quotation") "Estimate/Quotation" else t.type
                val subStr = buildString {
                    append(formatDisplayDateSlash(t.date))
                    if (t.no.isNotBlank()) append(" • #${t.no}")
                    if (vDesc.isNotBlank()) append(" • [$vDesc]")
                }
                list.add(
                    ItemLedgerRow(
                        title = titleStr,
                        sub = subStr,
                        qtyText = if (l.freeQty > 0.0) "${fmtItemStock1(l.qty)} + ${fmtItemNum(l.freeQty)} Free ${l.unit}" else "${fmtItemStock1(l.qty)} ${l.unit}",
                        amtText = "₹ ${fmtItemNum(l.total)}",
                        isNegative = isOut,
                        sortDate = t.date,
                        txn = t
                    )
                )
            }
            if (t.type == "Godown Transfer" && AccountingEngine.parseGodownXferLink(t.note)?.itemId == item.id) {
                list.add(
                    ItemLedgerRow(
                        title = "Godown Transfer",
                        sub = "${formatDisplayDateSlash(t.date)} • ${t.partyName}",
                        qtyText = "${fmtItemStock1(t.total)} ${item.unit}",
                        amtText = "-",
                        isNegative = false,
                        sortDate = t.date,
                        txn = t
                    )
                )
            }
            if (t.type == "Stock Adjust") {
                AccountingEngine.parseStockAdjLink(t.note)?.takeIf { it.itemId == item.id }?.let { adj ->
                    val sgn = if (adj.signedDelta >= 0) "+" else ""
                    val vTag = if (adj.variantName.isNotBlank()) " • [${adj.variantName}]" else ""
                    list.add(
                        ItemLedgerRow(
                            title = "Stock Adjust",
                            sub = "${formatDisplayDateSlash(t.date)}$vTag",
                            qtyText = "$sgn${fmtItemStock1(adj.signedDelta)} ${item.unit}",
                            amtText = "₹ ${fmtItemNum(t.total)}",
                            isNegative = adj.signedDelta < 0,
                            sortDate = t.date,
                            txn = t
                        )
                    )
                }
            }
        }
        productions.forEach { p ->
            val pv = AccountingEngine.parseProdVariant(p)
            if (p.fgId == item.id) {
                list.add(
                    ItemLedgerRow(
                        title = "Manufactured (BOM)",
                        sub = "${formatDisplayDateSlash(p.date)}${if (pv.isNotBlank()) " • [$pv]" else ""}",
                        qtyText = "+${fmtItemStock1(p.qtyProduced)} ${item.unit}",
                        amtText = "₹ ${fmtItemNum(p.totalCost)}",
                        isNegative = false,
                        sortDate = p.date,
                        prod = p
                    )
                )
            }
            AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == item.id }.forEach { rm ->
                val pvStr = AccountingEngine.parseProdVariant(p)
                list.add(
                    ItemLedgerRow(
                        title = "Used in ${p.fgName}",
                        sub = "${formatDisplayDateSlash(p.date)}${if (pvStr.isNotBlank()) " • [$pvStr]" else ""}",
                        qtyText = "-${fmtItemStock1(rm.qty)} ${item.unit}",
                        amtText = "₹ ${fmtItemNum(rm.qty * item.purchRate)}",
                        isNegative = true,
                        sortDate = p.date,
                        prod = p
                    )
                )
            }
        }
        list.sortedByDescending { it.sortDate }
    }

    fun exportItemExcel() {
        val ds = ReportDataset(
            reportId = "item_detail_export",
            title = "Item Ledger — ${item.name}",
            category = "Item/Stock reports",
            dateRangeLabel = "All Transactions",
            kpis = listOf(
                ReportKpi("In Stock", "${fmtItemStock1(item.stock)} ${item.unit}"),
                ReportKpi("Stock Value", "Rs. %.2f".format(stockValue)),
                ReportKpi("MFG Cost", "Rs. %.2f".format(mfgCostUnit))
            ),
            headers = listOf("Transaction", "Details", "Quantity", "Amount"),
            rows = ledgerRows.map { listOf(it.title, it.sub, it.qtyText, it.amtText) },
            numericCols = setOf(3)
        )
        NativeExportUtils.exportXlsxReport(context, firm, ds, saveToDownloads = false)
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = { Text("Item Details", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark) },
                    actions = {
                        // xls Export Badge
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .background(SuccessGreen, RoundedCornerShape(7.dp))
                                .clip(RoundedCornerShape(7.dp))
                                .clickable { exportItemExcel() }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("xls", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        }
                        IconButton(onClick = onEditItem) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Item", tint = primaryTone)
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Edit Item & Variants") },
                                    leadingIcon = { Icon(Icons.Default.Edit, null, tint = BrandBlue) },
                                    onClick = { showMenu = false; onEditItem() }
                                )
                                if (variants.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Quick Size Stock Matrix") },
                                        leadingIcon = { Icon(Icons.Default.Tune, null, tint = SuccessGreen) },
                                        onClick = { showMenu = false; onOpenSizeMatrix() }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Delete Item", color = SaleRed) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                    onClick = { showMenu = false; confirmDelete = true }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAdjustStock(variants.firstOrNull()?.name ?: "") },
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Adjust Stock", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { onManufacture(variants.firstOrNull()?.name ?: "") },
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Manufacture", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Item Summary Card
            item {
                Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(item.name.uppercase(), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                val subMeta = buildList {
                                    add("Unit: ${item.unit}")
                                    if (item.secUnit.isNotBlank() && item.conv > 0) add("1 ${item.unit} = ${fmtItemNum(item.conv)} ${item.secUnit}")
                                    if (item.hsn.isNotBlank()) add("HSN: ${item.hsn}")
                                    add("GST ${fmtItemNum(item.gst)}%")
                                }.joinToString("  •  ")
                                Text(subMeta, fontSize = 11.sp, color = TextMuted)
                            }
                            Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    item.type.uppercase(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF475569),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Surface(
                            color = SurfaceTonal,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Sale Price", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text("₹ ${fmtItemNum(item.saleRate)}", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Purchase Price", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text("₹ ${fmtItemNum(item.purchRate)}", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                                    }
                                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                        Text("In Stock", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text(
                                            fmtItemStock1(item.stock),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (item.stock <= 0 || (item.minStock > 0 && item.stock <= item.minStock)) SaleRed else SuccessGreen
                                        )
                                    }
                                }
                                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Stock Value", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text("₹ %.2f".format(stockValue), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("MFG. Cost", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text("₹ %.2f".format(mfgCostUnit), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    }
                                    if (item.wholeRate > 0.0) {
                                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                            Text("Wholesale", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                            Text("₹ ${fmtItemNum(item.wholeRate)}", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone)
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        if (itemMeta.description.isNotBlank() || item.code.isNotBlank() || itemMeta.batchTracking) {
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (item.code.isNotBlank()) {
                                    Surface(color = BgLight, shape = RoundedCornerShape(6.dp)) {
                                        Text("Code: ${item.code}", fontSize = 10.5.sp, color = TextMuted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                }
                                if (itemMeta.batchTracking) {
                                    Surface(color = BrandBlueLight, shape = RoundedCornerShape(6.dp)) {
                                        Text("Batch Tracking ON", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                }
                            }
                            if (itemMeta.description.isNotBlank()) {
                                Text(itemMeta.description, fontSize = 11.5.sp, color = TextMuted)
                            }
                        }
                    }
                }
            }

            // Variant-wise Stock & Quick Actions Card (ONLY when item has variants!)
            if (variants.isNotEmpty()) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Variant Stock (${variants.size})", fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = TextDark)
                                TextButton(onClick = onEditItem, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                    Text("Edit Variants", fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                }
                            }
                            variants.forEach { v ->
                                val vMfg = AccountingEngine.computeItemBomMfgCost(item, boms, v.name, liveRmRates)
                                Surface(color = SurfaceTonal, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(v.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark)
                                            Text(
                                                "Rate: ₹${fmtItemNum(if (v.rate > 0) v.rate else item.saleRate)}${if (vMfg > 0) "  •  MFG: ₹%.2f".format(vMfg) else ""}",
                                                fontSize = 10.5.sp,
                                                color = TextMuted
                                            )
                                        }
                                        Text(
                                            "${fmtItemStock1(v.stock)} ${item.unit}",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 13.5.sp,
                                            color = if (v.stock <= 0) SaleRed else SuccessGreen,
                                            modifier = Modifier.padding(end = 8.dp)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            OutlinedButton(
                                                onClick = { onAdjustStock(v.name) },
                                                border = BorderStroke(1.dp, BorderSubtle),
                                                shape = RoundedCornerShape(9.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) { Text("±", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = primaryTone) }
                                            Button(
                                                onClick = { onManufacture(v.name) },
                                                colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                                                shape = RoundedCornerShape(9.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) { Text("Mfg", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Stock Transactions Header + Rows
            item {
                Text("Stock Transactions", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transactions", fontSize = 12.sp, color = TextMuted, modifier = Modifier.weight(1.6f))
                    Text("Quantity", fontSize = 12.sp, color = TextMuted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    Text("Total Amount", fontSize = 12.sp, color = TextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }

            if (ledgerRows.isEmpty()) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi is item ka koi stock movement nahi hai.", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(ledgerRows) { row ->
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val rt = row.txn
                                val rp = row.prod
                                when {
                                    rt != null -> onOpenTxn(rt)
                                    rp != null -> onEditProduction(rp)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1.6f).padding(end = 6.dp)) {
                                Text(row.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(row.sub, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                row.qtyText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (row.isNegative) SaleRed else TextDark,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                row.amtText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextDark,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (confirmDelete) {
        val usedInBoms = boms.count { b -> b.fgId == item.id || parseBomMaterials(b.materialsJson).any { it.itemId == item.id } }
        val usedInTxns = txns.count { t -> AccountingEngine.safeParseBillLines(t.itemsJson).any { it.itemId == item.id } }
        val usedInProds = productions.count { p -> p.fgId == item.id }
        val depWarning = buildString {
            if (abs(item.stock) > 0.001) append("\n• Current Stock: ${fmtItemStock1(item.stock)} ${item.unit}")
            if (usedInBoms > 0) append("\n• Used in $usedInBoms BOM formula(s)")
            if (usedInTxns > 0) append("\n• Referenced in $usedInTxns voucher(s)")
            if (usedInProds > 0) append("\n• Used in $usedInProds production batch(es)")
        }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Move Item to Recycle Bin?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = {
                Text(
                    "\"${item.name}\" Recycle Bin me move hoga (metadata ke saath restore ho sakta hai)." +
                        if (depWarning.isNotEmpty()) "\n\nWarning:$depWarning" else ""
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = { confirmDelete = false; onDeleteItem() }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

// ---------- FULL-SCREEN ADD / EDIT ITEM EDITOR (MATCHES 1000179880.jpg & 1000179881.jpg!) ----------

private data class EditableVariantRow(
    val id: Long,
    val origName: String,
    val name: String,
    val stockText: String,
    val rateText: String,
    val wholeRate: Double = 0.0,
    val remark: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorScreen(
    firmId: Long,
    existing: ItemEntity?,
    boms: List<BomEntity>,
    onBack: () -> Unit,
    onOpenBomEditor: (savedItem: ItemEntity, variantName: String) -> Unit,
    onDelete: ((ItemEntity) -> Unit)? = null,
    onSave: (item: ItemEntity, renamedVariantMap: Map<String, String>) -> Unit
) {
    val context = LocalContext.current
    val taxCfg = remember { AppPrefs.getTaxGstSettings(context) }
    val itemCfg = remember { AppPrefs.getItemSettings(context) }
    val existingMeta = remember(existing?.id) {
        existing?.let { AppPrefs.getItemMeta(context, it.id) } ?: ItemExtraMeta()
    }

    var isProduct by remember(existing?.id) {
        mutableStateOf(
            when {
                itemCfg.itemType == "Products Only" -> true
                itemCfg.itemType == "Services Only" -> false
                else -> existing?.type != "Service"
            }
        )
    }
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var code by remember(existing?.id) { mutableStateOf(existing?.code ?: "") }
    var hsn by remember(existing?.id) { mutableStateOf(existing?.hsn ?: "") }
    var description by remember(existing?.id) { mutableStateOf(existingMeta.description) }
    var batchTracking by remember(existing?.id) { mutableStateOf(existingMeta.batchTracking) }
    var categoryText by remember(existing?.id) { mutableStateOf(existingMeta.rateRangeGroup.orEmpty()) }
    var packingText by remember(existing?.id) { mutableStateOf(existingMeta.packingLabel.orEmpty()) }
    var mrpText by remember(existing?.id) { mutableStateOf(if (existingMeta.mrp > 0.0) fmtItemNum(existingMeta.mrp) else "") }
    var custom1Text by remember(existing?.id) { mutableStateOf(existingMeta.customField1.orEmpty()) }
    var custom2Text by remember(existing?.id) { mutableStateOf(existingMeta.customField2.orEmpty()) }

    val initUnit = existing?.unit?.ifBlank { "" }
        ?: if (itemCfg.defaultUnitEnabled) itemCfg.defaultUnit.ifBlank { "Box" } else "Box"
    var unit by remember(existing?.id) { mutableStateOf(initUnit.ifBlank { "Box" }) }
    var secUnit by remember(existing?.id) { mutableStateOf(existing?.secUnit ?: "") }
    var convText by remember(existing?.id) { mutableStateOf(existing?.conv?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var showUnitDialog by remember { mutableStateOf(false) }

    var saleRateText by remember(existing?.id) { mutableStateOf(existing?.saleRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var saleTaxIncl by remember(existing?.id) { mutableStateOf(existingMeta.saleTaxIncl) }
    var saleTaxExp by remember { mutableStateOf(false) }
    var discOnSaleText by remember(existing?.id) { mutableStateOf(if (existingMeta.discOnSalePct > 0.0) fmtItemNum(existingMeta.discOnSalePct) else "") }

    var showWholesale by remember(existing?.id) { mutableStateOf(itemCfg.wholesalePriceEnabled || (existing?.wholeRate ?: 0.0) > 0.0) }
    var wholeRateText by remember(existing?.id) { mutableStateOf(existing?.wholeRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }

    var purchRateText by remember(existing?.id) { mutableStateOf(existing?.purchRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var purchTaxIncl by remember(existing?.id) { mutableStateOf(existingMeta.purchTaxIncl) }
    var purchTaxExp by remember { mutableStateOf(false) }

    var gstText by remember(existing?.id) { mutableStateOf(if (existing != null) fmtItemNum(existing.gst) else "5") }
    var gstExp by remember { mutableStateOf(false) }

    var stockText by remember(existing?.id) { mutableStateOf(if (existing != null) fmtItemNum(existing.stock) else "") }
    var minStockText by remember(existing?.id) { mutableStateOf(existing?.minStock?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }

    var bulkVariantInput by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf("general") } // general, pricing, stock, variants
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingVariantIdx by remember { mutableStateOf<Int?>(null) }

    val variantRows = remember(existing?.id) {
        mutableStateListOf<EditableVariantRow>().apply {
            existing?.let { ex ->
                parseVariants(ex.variantsJson).forEachIndexed { idx, v ->
                    add(
                        EditableVariantRow(
                            id = idx.toLong() + 1L,
                            origName = v.name,
                            name = v.name,
                            stockText = fmtItemNum(v.stock),
                            rateText = if (v.rate > 0.0) fmtItemNum(v.rate) else "",
                            wholeRate = v.wholeRate,
                            remark = v.remark
                        )
                    )
                }
            }
        }
    }
    var nextRowId by remember { mutableStateOf(1000L) }

    val hasVariants = variantRows.any { it.name.trim().isNotBlank() }
    val variantTotalStock = variantRows.filter { it.name.trim().isNotBlank() }.sumOf { AccountingEngine.parseFiniteDoubleOrNull(it.stockText) ?: 0.0 }

    fun buildItemAndRenamedMap(): Pair<ItemEntity, Map<String, String>>? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            Toast.makeText(context, "Item Name enter karein", Toast.LENGTH_SHORT).show()
            return null
        }
        val itemId = existing?.id ?: AccountingEngine.nextId()
        val parsedSaleR = if (saleRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(saleRateText)
        val parsedWholeR = if (wholeRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(wholeRateText)
        val parsedPurchR = if (purchRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(purchRateText)
        val parsedGst = if (gstText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(gstText)
        val parsedConv = if (convText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(convText)
        val parsedMinStk = if (minStockText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(minStockText)
        if (parsedSaleR == null || parsedSaleR < 0.0 || parsedWholeR == null || parsedWholeR < 0.0 || parsedPurchR == null || parsedPurchR < 0.0) {
            Toast.makeText(context, "Sale / Wholesale / Purchase rate 0 ya usse zyada hona chahiye", Toast.LENGTH_LONG).show()
            return null
        }
        if (parsedGst == null || !AccountingEngine.isValidGstPct(parsedGst)) {
            Toast.makeText(context, "GST % 0 se 100 ke beech hona chahiye", Toast.LENGTH_LONG).show()
            return null
        }
        if (parsedConv == null || parsedConv < 0.0 || parsedMinStk == null || parsedMinStk < 0.0) {
            Toast.makeText(context, "Conversion / Min Stock negative nahi ho sakta", Toast.LENGTH_LONG).show()
            return null
        }
        val dupVarNames = AccountingEngine.findDuplicateVariantNames(variantRows.map { it.name })
        if (dupVarNames.isNotEmpty()) {
            Toast.makeText(context, "Duplicate size/variant naam hatayein: ${dupVarNames.joinToString(", ")}", Toast.LENGTH_LONG).show()
            return null
        }
        val saleR = parsedSaleR
        val wholeR = parsedWholeR
        val purchR = parsedPurchR
        val gstVal = parsedGst
        val convVal = parsedConv
        val minStk = parsedMinStk

        val origVarsAuthoritative = existing?.let { parseVariants(it.variantsJson) } ?: emptyList()
        val renamedMap = linkedMapOf<String, String>()
        val cleanVariants = variantRows
            .filter { it.name.trim().isNotBlank() }
            .map { vr ->
                val vName = vr.name.trim()
                if (vr.origName.isNotBlank() && !vr.origName.equals(vName, ignoreCase = false)) {
                    renamedMap[vr.origName] = vName
                }
                val authoritativeStock = if (existing != null && vr.origName.isNotBlank()) {
                    origVarsAuthoritative.find { it.name.equals(vr.origName, true) }?.stock ?: (AccountingEngine.parseFiniteDoubleOrNull(vr.stockText) ?: 0.0)
                } else {
                    AccountingEngine.parseFiniteDoubleOrNull(vr.stockText) ?: 0.0
                }
                SizeVariant(
                    name = vName,
                    stock = authoritativeStock,
                    rate = AccountingEngine.parseFiniteDoubleOrNull(vr.rateText) ?: saleR,
                    wholeRate = vr.wholeRate,
                    remark = vr.remark
                )
            }
        val totalStock = if (cleanVariants.isNotEmpty()) cleanVariants.sumOf { it.stock } else (AccountingEngine.parseFiniteDoubleOrNull(stockText) ?: 0.0)

        AppPrefs.setItemMeta(
            context,
            itemId,
            ItemExtraMeta(
                description = description.trim(),
                batchTracking = batchTracking,
                saleTaxIncl = saleTaxIncl,
                purchTaxIncl = purchTaxIncl,
                discOnSalePct = (AccountingEngine.parseFiniteDoubleOrNull(discOnSaleText) ?: 0.0).coerceIn(0.0, 100.0),
                rateRangeGroup = categoryText.trim().uppercase(Locale.US).takeIf { it.isNotEmpty() },
                packingLabel = packingText.trim().takeIf { it.isNotEmpty() },
                rateRemark = existingMeta.rateRemark,
                mrp = AccountingEngine.parseFiniteDoubleOrNull(mrpText) ?: 0.0,
                customField1 = custom1Text.trim().takeIf { it.isNotEmpty() },
                customField2 = custom2Text.trim().takeIf { it.isNotEmpty() },
                openingPurchRate = if (existing == null) purchR.takeIf { it > 0.0 } else (existingMeta.openingPurchRate ?: purchR.takeIf { it > 0.0 })
            )
        )

        val item = ItemEntity(
            id = itemId,
            firmId = firmId,
            name = cleanName,
            type = if (isProduct) "Goods" else "Service",
            code = code.trim(),
            hsn = hsn.trim(),
            gst = gstVal,
            unit = unit.trim().ifBlank { "Pcs" },
            secUnit = secUnit.trim(),
            conv = convVal,
            saleRate = saleR,
            wholeRate = wholeR,
            purchRate = purchR,
            stock = totalStock,
            minStock = minStk,
            variantsJson = variantsToJson(cleanVariants),
            godownStocksJson = existing?.godownStocksJson ?: "{}"
        )
        return item to renamedMap
    }

    val itemBoms = remember(existing?.id, boms) {
        existing?.let { ex -> boms.filter { it.fgId == ex.id } } ?: emptyList()
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = { Text(if (existing == null) "Add Item" else "Edit Item", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark) }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { if (existing != null && onDelete != null) confirmDelete = true else onBack() },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (existing != null && onDelete != null) SaleRedLight else SurfaceTonal,
                                contentColor = if (existing != null && onDelete != null) SaleRed else TextDark
                            ),
                            border = BorderStroke(1.dp, if (existing != null && onDelete != null) SaleRed.copy(alpha = 0.3f) else BorderSubtle),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(if (existing != null && onDelete != null) "Delete" else "Cancel", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        Button(
                            onClick = {
                                buildItemAndRenamedMap()?.let { (itm, rMap) ->
                                    onSave(itm, rMap)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(if (existing == null) "Save" else "Edit / Save", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Product / Services Switch Card
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (itemCfg.itemType == "Products and Services") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Product", fontWeight = if (isProduct) FontWeight.Bold else FontWeight.Normal, color = if (isProduct) TextDark else TextMuted, fontSize = 14.sp)
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = !isProduct, onCheckedChange = { isProduct = !it })
                            Spacer(Modifier.width(10.dp))
                            Text("Services", fontWeight = if (!isProduct) FontWeight.Bold else FontWeight.Normal, color = if (!isProduct) TextDark else TextMuted, fontSize = 14.sp)
                        }
                    }

                    // Item Name + Edit Unit pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Item Name *") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (itemCfg.itemUnitsEnabled) Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                            modifier = Modifier.clickable { showUnitDialog = true }
                        ) {
                            Text(
                                "Edit Unit",
                                color = primaryTone,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 15.dp)
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        val uStr = if (secUnit.isNotBlank() && (AccountingEngine.parseFiniteDoubleOrNull(convText) ?: 0.0) > 0.0) {
                            "1 ${unit.uppercase()} = ${convText} ${secUnit.uppercase()}"
                        } else "Unit: ${unit.uppercase()}"
                        Text(uStr, fontSize = 11.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Sub-Tabs: General | Pricing | Stock | Variants
            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    buildList {
                        add("general" to "General")
                        add("pricing" to "Pricing")
                        if (itemCfg.stockMaintenance) add("stock" to "Stock")
                        add("variants" to "Variants (${variantRows.count { it.name.isNotBlank() }})")
                    }.forEach { (k, lbl) ->
                        val isSel = activeTab == k
                        Surface(
                            color = if (isSel) Color.White else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (isSel) BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f)) else null,
                            shadowElevation = if (isSel) 1.dp else 0.dp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { activeTab = k }
                        ) {
                            Text(
                                lbl,
                                fontSize = 12.5.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) primaryTone else TextMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }

            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (activeTab) {
                        "general" -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = code,
                                    onValueChange = { code = it },
                                    label = { Text("Item Code / Barcode") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    code = (name.trim().take(3).uppercase().filter { it.isLetterOrDigit() }.ifBlank { "ITM" }) +
                                        "-" + (1000..9999).random()
                                }) {
                                    Text("Assign Code", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                            if (itemCfg.itemCategoryEnabled) {
                                OutlinedTextField(
                                    value = categoryText,
                                    onValueChange = { categoryText = it },
                                    label = { Text("Item Category / Range") },
                                    placeholder = { Text("e.g. BLOOMER RANGE") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (taxCfg.gstEnabled && taxCfg.hsnSacEnabled && !taxCfg.compositeScheme) {
                                OutlinedTextField(
                                    value = hsn,
                                    onValueChange = { hsn = it },
                                    label = { Text("HSN / SAC Code") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.descriptionEnabled) {
                                OutlinedTextField(
                                    value = description,
                                    onValueChange = { description = it },
                                    label = { Text(itemCfg.descriptionLabel.ifBlank { "Description" }) },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.showPackingField) {
                                OutlinedTextField(
                                    value = packingText,
                                    onValueChange = { packingText = it },
                                    label = { Text("Packing Label (e.g. 10 Pcs / Box)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.customFieldsEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedTextField(value = custom1Text, onValueChange = { custom1Text = it }, label = { Text(itemCfg.customField1Label.ifBlank { "Brand" }) }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = custom2Text, onValueChange = { custom2Text = it }, label = { Text(itemCfg.customField2Label.ifBlank { "Material" }) }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                            }
                            if (itemCfg.showBatchField) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { batchTracking = !batchTracking },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = batchTracking, onCheckedChange = { batchTracking = it })
                                    Text("Batch Tracking (Batch No. / Mfg. Date)", fontSize = 13.sp, color = TextDark)
                                }
                            }
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            // Edit Manufacturing Details shortcut
                            if (itemCfg.manufacturingEnabled) Surface(
                                color = BrandBlueLight,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        buildItemAndRenamedMap()?.let { (itm, rMap) ->
                                            onSave(itm, rMap)
                                            onOpenBomEditor(itm, variantRows.firstOrNull { it.name.isNotBlank() }?.name?.trim() ?: "")
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Default.Edit, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            if (itemBoms.isEmpty()) "Add Manufacturing Details (BOM)" else "Edit Manufacturing Details (${itemBoms.size} BOM)",
                                            color = BrandBlue,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                        if (hasVariants) {
                                            Text("Har variant ke liye alag BOM formula set/edit kar sakte hain", fontSize = 10.5.sp, color = BrandBlue.copy(alpha = 0.8f))
                                        }
                                    }
                                }
                            }
                        }

                        "pricing" -> {
                            Text("Sale Price", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = saleRateText,
                                    onValueChange = { saleRateText = cleanNumericTyping(saleRateText, it) }, placeholder = { Text("0") },
                                    label = { Text("Sale Price (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1.2f)
                                )
                                ExposedDropdownMenuBox(
                                    expanded = saleTaxExp,
                                    onExpandedChange = { saleTaxExp = !saleTaxExp },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    OutlinedTextField(
                                        value = if (saleTaxIncl) "With Tax" else "Without Tax",
                                        onValueChange = {},
                                        readOnly = true,
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = saleTaxExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = saleTaxExp, onDismissRequest = { saleTaxExp = false }) {
                                        DropdownMenuItem(text = { Text("With Tax") }, onClick = { saleTaxIncl = true; saleTaxExp = false })
                                        DropdownMenuItem(text = { Text("Without Tax") }, onClick = { saleTaxIncl = false; saleTaxExp = false })
                                    }
                                }
                            }

                            if (itemCfg.showMrpField || itemCfg.calculateTaxOnMrp) {
                                OutlinedTextField(
                                    value = mrpText,
                                    onValueChange = { mrpText = it },
                                    label = { Text("MRP (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.itemWiseDiscount) OutlinedTextField(
                                value = discOnSaleText,
                                onValueChange = { discOnSaleText = cleanNumericTyping(discOnSaleText, it) }, placeholder = { Text("0") },
                                label = { Text("Disc. On Sale Price (%)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (!showWholesale) {
                                TextButton(onClick = { showWholesale = true }) {
                                    Text("+ Add Wholesale Price", color = BrandBlue, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                OutlinedTextField(
                                    value = wholeRateText,
                                    onValueChange = { wholeRateText = cleanNumericTyping(wholeRateText, it) }, placeholder = { Text("0") },
                                    label = { Text("Wholesale Price (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            Text("Purchase Price", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = purchRateText,
                                    onValueChange = { purchRateText = cleanNumericTyping(purchRateText, it) }, placeholder = { Text("0") },
                                    label = { Text("Purchase Price (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1.2f)
                                )
                                ExposedDropdownMenuBox(
                                    expanded = purchTaxExp,
                                    onExpandedChange = { purchTaxExp = !purchTaxExp },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    OutlinedTextField(
                                        value = if (purchTaxIncl) "With Tax" else "Without Tax",
                                        onValueChange = {},
                                        readOnly = true,
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = purchTaxExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = purchTaxExp, onDismissRequest = { purchTaxExp = false }) {
                                        DropdownMenuItem(text = { Text("With Tax") }, onClick = { purchTaxIncl = true; purchTaxExp = false })
                                        DropdownMenuItem(text = { Text("Without Tax") }, onClick = { purchTaxIncl = false; purchTaxExp = false })
                                    }
                                }
                            }

                            if (taxCfg.gstEnabled && !taxCfg.compositeScheme) {
                                var showCustomGstBox by remember { mutableStateOf(false) }
                                var customGstInput by remember { mutableStateOf("") }
                                var localSlabs by remember { mutableStateOf(taxCfg.taxSlabs) }
                                HorizontalDivider(color = Color(0xFFF1F5F9))
                                Text("Taxes", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                                ExposedDropdownMenuBox(expanded = gstExp, onExpandedChange = { gstExp = !gstExp }) {
                                    OutlinedTextField(
                                        value = "GST@${gstText}%",
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Tax Rate") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = gstExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = gstExp, onDismissRequest = { gstExp = false }) {
                                        localSlabs.forEach { sVal ->
                                            val slabLbl = AccountingEngine.formatGstPct(sVal).removeSuffix("%")
                                            DropdownMenuItem(
                                                text = { Text("GST@${slabLbl}%") },
                                                onClick = { gstText = slabLbl; showCustomGstBox = false; gstExp = false }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("+ Custom Rate %...", fontWeight = FontWeight.Bold, color = BrandBlue) },
                                            onClick = { customGstInput = gstText; showCustomGstBox = true; gstExp = false }
                                        )
                                    }
                                }
                                if (showCustomGstBox) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = customGstInput,
                                            onValueChange = { customGstInput = it },
                                            label = { Text("Custom GST %") },
                                            placeholder = { Text("e.g. 1.5, 3, 7.5, 40") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(onClick = {
                                            val v = AccountingEngine.parseFiniteDoubleOrNull(customGstInput)?.let { AccountingEngine.round2(it) }
                                            if (v != null && v in 0.0..100.0) {
                                                val updatedCfg = AppPrefs.addTaxSlab(context, v)
                                                localSlabs = updatedCfg.taxSlabs
                                                gstText = AccountingEngine.formatGstPct(v).removeSuffix("%")
                                                showCustomGstBox = false
                                                Toast.makeText(context, "GST@${gstText}% set & saved to Tax List", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "0 se 100 ke beech valid GST % dalein", Toast.LENGTH_SHORT).show()
                                            }
                                        }) { Text("Apply") }
                                    }
                                }
                            }
                        }

                        "stock" -> {
                            if (hasVariants) {
                                Surface(color = BrandBlueLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Total Variant Stock: ${fmtItemStock1(variantTotalStock)} $unit", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = BrandBlue)
                                        Text(
                                            "Is item me variants hain, isliye total stock variants ke stock ka sum hota hai. Stock edit karne ke liye Variants tab kholein.",
                                            fontSize = 11.5.sp,
                                            color = TextDark
                                        )
                                        TextButton(onClick = { activeTab = "variants" }, contentPadding = PaddingValues(0.dp)) {
                                            Text("Manage Variants Stock →", fontWeight = FontWeight.Bold, color = BrandBlue)
                                        }
                                    }
                                }
                            } else {
                                OutlinedTextField(
                                    value = stockText,
                                    onValueChange = { if (existing == null) stockText = cleanNumericTyping(stockText, it) }, placeholder = { Text("0") },
                                    readOnly = existing != null,
                                    enabled = existing == null,
                                    label = { Text(if (existing == null) "Opening Stock ($unit)" else "Current Stock (Read-Only)") },
                                    supportingText = if (existing != null) {
                                        { Text("Stock badalne ke liye Item page par Adjust Stock use karein.", fontSize = 10.5.sp, color = TextMuted) }
                                    } else null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            OutlinedTextField(
                                value = minStockText,
                                onValueChange = { minStockText = cleanNumericTyping(minStockText, it) }, placeholder = { Text("0") },
                                label = { Text("Low Stock Alert Level ($unit)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        else -> {
                            // Full Variants Editor Tab!
                            Text(
                                "Item Variants / Sizes",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                color = TextDark
                            )
                            Text(
                                "Agar item me size/variants hain (e.g. 45, 50, 55, 60), to stock aur manufacturing variant-wise maintain hogi.",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = bulkVariantInput,
                                    onValueChange = { bulkVariantInput = it },
                                    placeholder = { Text("e.g. 45, 50, 55, 60") },
                                    label = { Text("Add Sizes / Variants") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                    onClick = {
                                        val added = bulkVariantInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                        added.forEach { sz ->
                                            if (variantRows.none { it.name.equals(sz, ignoreCase = true) }) {
                                                nextRowId += 1L
                                                variantRows.add(
                                                    EditableVariantRow(
                                                        id = nextRowId,
                                                        origName = "",
                                                        name = sz,
                                                        stockText = "",
                                                        rateText = saleRateText
                                                    )
                                                )
                                            }
                                        }
                                        bulkVariantInput = ""
                                    }
                                ) { Text("+ Add") }
                            }

                            if (variantRows.isEmpty()) {
                                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        "Abhi koi variant nahi hai. Upar size/variant likh kar '+ Add' dabayein.",
                                        fontSize = 12.sp,
                                        color = TextMuted,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            } else {
                                Surface(color = SuccessLight, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.28f)), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "Total Stock (Sum of ${variantRows.size} variants): ${fmtItemStock1(variantTotalStock)} $unit",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SuccessGreen
                                        )
                                        if (existing != null) {
                                            Text(
                                                "Existing variant stock locked hai — badalne ke liye Item Details → Adjust Stock ya Opening Adj Voucher use karein.",
                                                fontSize = 10.5.sp,
                                                color = TextMuted
                                            )
                                        }
                                    }
                                }
                                variantRows.forEachIndexed { idx, vr ->
                                    Surface(
                                        color = SurfaceTonal,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                OutlinedTextField(
                                                    value = vr.name,
                                                    onValueChange = { variantRows[idx] = vr.copy(name = it) },
                                                    label = { Text("Size/Name") },
                                                    singleLine = true,
                                                    modifier = Modifier.weight(1.2f)
                                                )
                                                val isLockedVar = existing != null && vr.origName.isNotBlank()
                                                OutlinedTextField(
                                                    value = vr.stockText,
                                                    onValueChange = { if (!isLockedVar) variantRows[idx] = vr.copy(stockText = cleanNumericTyping(vr.stockText, it)) }, placeholder = { Text("0") },
                                                    readOnly = isLockedVar,
                                                    enabled = !isLockedVar,
                                                    label = { Text(if (isLockedVar) "Locked" else "Opening") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    modifier = Modifier.weight(0.9f)
                                                )
                                                OutlinedTextField(
                                                    value = vr.rateText,
                                                    onValueChange = { variantRows[idx] = vr.copy(rateText = it) },
                                                    label = { Text("Rate ₹") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    modifier = Modifier.weight(0.95f)
                                                )
                                                IconButton(
                                                    modifier = Modifier.size(40.dp),
                                                    onClick = {
                                                        val sVal = AccountingEngine.parseFiniteDoubleOrNull(vr.stockText) ?: 0.0
                                                        if (abs(sVal) > 0.001) deletingVariantIdx = idx
                                                        else variantRows.removeAt(idx)
                                                    }
                                                ) {
                                                    Icon(Icons.Default.Delete, contentDescription = "Delete Variant", tint = SaleRed, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                            if (existing != null && vr.name.isNotBlank()) {
                                                val vBomCount = itemBoms.count { it.variantName.equals(vr.name.trim(), true) }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.End
                                                ) {
                                                    TextButton(
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                        modifier = Modifier.heightIn(min = 38.dp),
                                                        onClick = {
                                                            buildItemAndRenamedMap()?.let { (itm, rMap) ->
                                                                onSave(itm, rMap)
                                                                onOpenBomEditor(itm, vr.name.trim())
                                                            }
                                                        }
                                                    ) {
                                                        Text(
                                                            if (vBomCount > 0) "Edit BOM (${vr.name})" else "+ BOM (${vr.name})",
                                                            fontSize = 11.sp,
                                                            color = BrandBlue,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showUnitDialog) {
        var u1 by remember { mutableStateOf(unit) }
        var u2 by remember { mutableStateOf(secUnit) }
        var cv by remember { mutableStateOf(convText) }
        AlertDialog(
            onDismissRequest = { showUnitDialog = false },
            title = { Text("Edit Unit & Conversion", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = u1, onValueChange = { u1 = it }, label = { Text("Primary Unit (e.g. Box, Dzn)") }, singleLine = true)
                    OutlinedTextField(value = u2, onValueChange = { u2 = it }, label = { Text("Secondary Unit (e.g. Pcs)") }, singleLine = true)
                    OutlinedTextField(value = cv, onValueChange = { cv = it }, label = { Text("1 Primary = ? Secondary") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(onClick = {
                    unit = u1.trim().ifBlank { "Pcs" }
                    secUnit = u2.trim()
                    convText = cv.trim()
                    showUnitDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showUnitDialog = false }) { Text("Cancel") } }
        )
    }

    deletingVariantIdx?.let { dIdx ->
        val vr = variantRows.getOrNull(dIdx)
        if (vr != null) {
            AlertDialog(
                onDismissRequest = { deletingVariantIdx = null },
                title = { Text("Delete Variant \"${vr.name}\"?", fontWeight = FontWeight.Bold, color = SaleRed) },
                text = { Text("Is variant me ${vr.stockText} $unit stock hai. Delete karne par total stock se itna minus ho jayega.") },
                confirmButton = {
                    Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                        variantRows.removeAt(dIdx)
                        deletingVariantIdx = null
                    }) { Text("Delete Variant") }
                },
                dismissButton = { TextButton(onClick = { deletingVariantIdx = null }) { Text("Cancel") } }
            )
        }
    }

    if (confirmDelete && existing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${existing.name}\"?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Ye item master list se permanently hat jayega. Purane saved bills safe rahenge.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                    confirmDelete = false
                    onDelete(existing)
                }) { Text("Yes, Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

// ---------- COMPATIBILITY DIALOG WRAPPER ----------

@Composable
fun AddEditItemDialog(
    firmId: Long,
    existing: ItemEntity?,
    onDismiss: () -> Unit,
    onSave: (ItemEntity) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var hsn by remember { mutableStateOf(existing?.hsn ?: "") }
    var unit by remember { mutableStateOf(existing?.unit ?: "Box") }
    var secUnit by remember { mutableStateOf(existing?.secUnit ?: "") }
    var convText by remember { mutableStateOf(existing?.conv?.takeIf { it > 0.0 }?.toString().orEmpty()) }
    var gstText by remember { mutableStateOf(existing?.gst?.toString() ?: "5") }
    var saleRateText by remember { mutableStateOf(existing?.saleRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var wholeRateText by remember { mutableStateOf(existing?.wholeRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var purchRateText by remember { mutableStateOf(existing?.purchRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var stockText by remember { mutableStateOf(existing?.stock?.takeIf { it != 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var minStockText by remember { mutableStateOf(existing?.minStock?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var variantsText by remember {
        mutableStateOf(
            existing?.let { parseVariants(it.variantsJson).joinToString(", ") { v -> v.name } } ?: ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Item" else "Edit Item", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = hsn, onValueChange = { hsn = it }, label = { Text("HSN") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = gstText, onValueChange = { gstText = it }, label = { Text("GST %") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Primary Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                    val hasVars = existing?.let { parseVariants(it.variantsJson).isNotEmpty() } == true || variantsText.isNotBlank()
                    OutlinedTextField(value = if (hasVars && existing != null) "%.2f".format(parseVariants(existing.variantsJson).sumOf { it.stock }) else stockText, onValueChange = { if (!hasVars) stockText = it }, readOnly = hasVars && existing != null, label = { Text(if (hasVars && existing != null) "Stock (Matrix)" else "Stock") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = secUnit, onValueChange = { secUnit = it }, label = { Text("Sec Unit (e.g. Pcs)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = convText, onValueChange = { convText = it }, label = { Text("1 Primary = ? Sec") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = saleRateText, onValueChange = { saleRateText = cleanNumericTyping(saleRateText, it) }, placeholder = { Text("0") }, label = { Text("Sale Rate") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = wholeRateText, onValueChange = { wholeRateText = cleanNumericTyping(wholeRateText, it) }, placeholder = { Text("0") }, label = { Text("Wholesale") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = purchRateText, onValueChange = { purchRateText = cleanNumericTyping(purchRateText, it) }, placeholder = { Text("0") }, label = { Text("Purch Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minStockText, onValueChange = { minStockText = cleanNumericTyping(minStockText, it) }, placeholder = { Text("0") }, label = { Text("Min Alert") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = variantsText,
                    onValueChange = { variantsText = it },
                    label = { Text("Sizes (e.g. 45, 50, 55, 60)") },
                    placeholder = { Text("Comma separated") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val parsedGst = if (gstText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(gstText)
                        val parsedSale = if (saleRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(saleRateText)
                        val parsedWhole = if (wholeRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(wholeRateText)
                        val parsedPurch = if (purchRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(purchRateText)
                        val parsedConv = if (convText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(convText)
                        val parsedMin = if (minStockText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(minStockText)
                        if (parsedGst == null || !AccountingEngine.isValidGstPct(parsedGst)) {
                            Toast.makeText(context, "GST % 0 se 100 ke beech hona chahiye", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        if (parsedSale == null || parsedSale < 0.0 || parsedWhole == null || parsedWhole < 0.0 || parsedPurch == null || parsedPurch < 0.0) {
                            Toast.makeText(context, "Rates negative nahi ho sakte", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        if (parsedConv == null || parsedConv < 0.0 || parsedMin == null || parsedMin < 0.0) {
                            Toast.makeText(context, "Conversion / Min Alert negative nahi ho sakta", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val rawVarNames = variantsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        val dupVarNames = AccountingEngine.findDuplicateVariantNames(rawVarNames)
                        if (dupVarNames.isNotEmpty()) {
                            Toast.makeText(context, "Duplicate size naam hatayein: ${dupVarNames.joinToString(", ")}", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val oldVars = existing?.let { parseVariants(it.variantsJson) } ?: emptyList()
                        val newVars = rawVarNames.map { sz ->
                            val prev = oldVars.find { it.name.equals(sz, ignoreCase = true) }
                            SizeVariant(name = sz, stock = prev?.stock ?: 0.0, rate = prev?.rate ?: parsedSale, wholeRate = prev?.wholeRate ?: 0.0, remark = prev?.remark)
                        }
                        val totalStock = if (newVars.isNotEmpty()) newVars.sumOf { it.stock } else (AccountingEngine.parseFiniteDoubleOrNull(stockText) ?: 0.0)
                        onSave(
                            ItemEntity(
                                id = existing?.id ?: AccountingEngine.nextId(),
                                firmId = firmId,
                                name = name.trim(),
                                type = existing?.type ?: "Goods",
                                code = existing?.code ?: "",
                                hsn = hsn.trim(),
                                gst = parsedGst,
                                unit = unit.trim().ifBlank { "Pcs" },
                                secUnit = secUnit.trim(),
                                conv = parsedConv,
                                saleRate = parsedSale,
                                wholeRate = parsedWhole,
                                purchRate = parsedPurch,
                                stock = totalStock,
                                minStock = parsedMin,
                                variantsJson = variantsToJson(newVars)
                            )
                        )
                    } else {
                        Toast.makeText(context, "Item Name required hai", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ---------- VARIANT-AWARE STOCK ADJUST DIALOG ----------

@Composable
fun StockAdjustDialog(
    item: ItemEntity,
    initialVariantName: String = "",
    godowns: List<GodownEntity> = emptyList(),
    onDismiss: () -> Unit,
    onAdjustVariant: ((variantName: String, signedDelta: Double, reason: String) -> Unit)? = null,
    onAdjustVariantGodown: ((variantName: String, signedDelta: Double, reason: String, godownName: String) -> Unit)? = null,
    onAdjust: (ItemEntity) -> Unit
) {
    val context = LocalContext.current
    val variants = remember(item.variantsJson) { parseVariants(item.variantsJson) }
    val godownMap = remember(item.godownStocksJson) { AccountingEngine.parseGodownMap(item.godownStocksJson) }
    var selectedGodown by remember(item.id, godowns) { mutableStateOf(godowns.firstOrNull()?.name.orEmpty()) }
    var selectedVariant by remember(item.id, initialVariantName) {
        mutableStateOf(
            if (variants.isNotEmpty()) {
                variants.find { it.name.equals(initialVariantName, true) }?.name ?: variants.first().name
            } else ""
        )
    }
    var deltaText by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var isAdd by remember { mutableStateOf(true) }

    val curStock = if (variants.isNotEmpty() && selectedVariant.isNotBlank()) {
        variants.find { it.name.equals(selectedVariant, true) }?.stock ?: 0.0
    } else item.stock

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Stock: ${item.name}", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (variants.isNotEmpty()) {
                    Text("Select Variant / Size", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        variants.forEach { v ->
                            FilterChip(
                                selected = selectedVariant.equals(v.name, true),
                                onClick = { selectedVariant = v.name },
                                label = { Text("${v.name} (${fmtItemNum(v.stock)})", fontSize = 11.5.sp) }
                            )
                        }
                    }
                }
                Text(
                    "Current Stock${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}: ${fmtItemNum(curStock)} ${item.unit}",
                    fontWeight = FontWeight.SemiBold,
                    color = BrandBlue
                )
                if (godowns.isNotEmpty()) {
                    Text("Godown / Store", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        godowns.forEach { g ->
                            val gKey = AccountingEngine.resolveGodownKey(godownMap, g.name)
                            val gQty = godownMap[gKey] ?: 0.0
                            FilterChip(
                                selected = selectedGodown.equals(g.name, ignoreCase = true),
                                onClick = { selectedGodown = g.name },
                                label = { Text("${g.name}${if (godownMap.isNotEmpty()) " (${fmtItemNum(gQty)})" else ""}", fontSize = 11.sp) }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Add Stock") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Reduce") })
                }
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it },
                    label = { Text("Quantity (${item.unit})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val d = AccountingEngine.parseFiniteDoubleOrNull(deltaText)
                    if (d == null || d <= 0.0) {
                        Toast.makeText(context, "Valid Quantity (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val signedDelta = if (isAdd) d else -d
                    val cleanReason = reason.trim().ifBlank { "Manual Stock Adjust" }
                    if (onAdjustVariantGodown != null) {
                        onAdjustVariantGodown(selectedVariant, signedDelta, cleanReason, selectedGodown)
                    } else if (onAdjustVariant != null) {
                        onAdjustVariant(selectedVariant, signedDelta, cleanReason)
                    } else {
                        val newStock = item.stock + signedDelta
                        onAdjust(item.copy(stock = newStock))
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ItemStockHistoryDialog(
    item: ItemEntity,
    txns: List<TxnEntity>,
    productions: List<ProductionEntity>,
    onDismiss: () -> Unit
) {
    val historyRows = remember(item.id, txns, productions) {
        val list = mutableListOf<Triple<String, String, String>>()
        txns.forEach { t ->
            val lines: List<BillLine> = AccountingEngine.safeParseBillLines(t.itemsJson)
            lines.filter { it.itemId == item.id }.forEach { l ->
                val sign = when (t.type) {
                    "Sale", "Delivery Challan", "Purchase Return" -> "-"
                    "Purchase", "Sale Return" -> "+"
                    else -> ""
                }
                val vqMap = l.variantQtys
                val vStr = when {
                    !vqMap.isNullOrEmpty() -> " [${vqMap.entries.filter { it.value > 0 }.joinToString(",") { "${it.key}:${fmtItemNum(it.value)}" }}]"
                    l.variantName.isNotBlank() -> " [${l.variantName}]"
                    else -> ""
                }
                list.add(Triple(t.date, "${t.type} #${t.no} • ${t.partyName}$vStr", if (l.freeQty > 0.0) "$sign${fmtItemNum(l.qty)} (+${fmtItemNum(l.freeQty)} Free) ${l.unit}" else "$sign${fmtItemNum(l.qty)} ${l.unit}"))
            }
            if (t.type == "Godown Transfer" && AccountingEngine.parseGodownXferLink(t.note)?.itemId == item.id) {
                list.add(Triple(t.date, "Godown: ${t.partyName}", "${fmtItemNum(t.total)} ${item.unit}"))
            }
            if (t.type == "Stock Adjust") {
                AccountingEngine.parseStockAdjLink(t.note)?.takeIf { it.itemId == item.id }?.let { adj ->
                    val sgn = if (adj.signedDelta >= 0) "+" else ""
                    val vTag = if (adj.variantName.isNotBlank()) " (${adj.variantName})" else ""
                    list.add(Triple(t.date, "Stock Adjust$vTag", "$sgn${fmtItemNum(adj.signedDelta)} ${item.unit}"))
                }
            }
        }
        productions.forEach { p ->
            val pv = AccountingEngine.parseProdVariant(p)
            if (p.fgId == item.id) {
                list.add(Triple(p.date, "Produced (BOM)${if (pv.isNotBlank()) " [$pv]" else ""}", "+${fmtItemNum(p.qtyProduced)} ${item.unit}"))
            }
            AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == item.id }.forEach { rm ->
                list.add(Triple(p.date, "BOM RM Used (${p.fgName}${if (pv.isNotBlank()) " $pv" else ""})", "-${"%.2f".format(rm.qty)} ${item.unit}"))
            }
        }
        list.sortedByDescending { it.first }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stock Ledger: ${item.name}", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Current Stock: ${fmtItemNum(item.stock)} ${item.unit}", fontWeight = FontWeight.SemiBold, color = BrandBlue)
                if (historyRows.isEmpty()) {
                    Text("Abhi is item ka koi movement history nahi hai.", color = TextMuted, fontSize = 12.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(historyRows) { (dt, desc, qtyStr) ->
                            Surface(color = BgLight, shape = RoundedCornerShape(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(desc, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                        Text(dt, fontSize = 10.sp, color = TextMuted)
                                    }
                                    Text(
                                        qtyStr,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (qtyStr.startsWith("-")) SaleRed else SuccessGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
