package com.salab.accounting.ui

import android.app.DatePickerDialog
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BankEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.NativeExportUtils
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.round

// ---------- SHARED BILL LINE & METADATA HELPERS ----------

data class BillLine(
    val itemId: Long,
    val name: String,
    val unit: String,
    val qty: Double,
    val rate: Double,
    val gst: Double,
    val taxable: Double,
    val tax: Double,
    val total: Double,
    val variantName: String = "",
    val discountPct: Double = 0.0,
    val discountAmt: Double = 0.0,
    val hsn: String = "",
    val baseQty: Double = 0.0,
    val description: String = "",
    val selectedVariants: String = "",
    val batchNo: String = "",
    val mfgDate: String = ""
)

data class TransportDetails(
    val transportName: String = "",
    val vehicle: String = "",
    val nag: String = "1",
    val deliveryLocation: String = ""
)

data class TxnMeta(
    val userNote: String = "",
    val ewayBillNo: String = "",
    val stateOfSupply: String = "",
    val copies: String = "Original",
    val billDiscPct: Double = 0.0,
    val billDiscAmt: Double = 0.0
)

val INDIAN_GST_STATES = listOf(
    "01-Jammu & Kashmir", "02-Himachal Pradesh", "03-Punjab", "04-Chandigarh",
    "05-Uttarakhand", "06-Haryana", "07-Delhi", "08-Rajasthan",
    "09-Uttar Pradesh", "10-Bihar", "11-Sikkim", "12-Arunachal Pradesh",
    "13-Nagaland", "14-Manipur", "15-Mizoram", "16-Tripura",
    "17-Meghalaya", "18-Assam", "19-West Bengal", "20-Jharkhand",
    "21-Odisha", "22-Chhattisgarh", "23-Madhya Pradesh", "24-Gujarat",
    "26-Dadra & Nagar Haveli", "27-Maharashtra", "29-Karnataka", "30-Goa",
    "31-Lakshadweep", "32-Kerala", "33-Tamil Nadu", "34-Puducherry",
    "35-Andaman & Nicobar", "36-Telangana", "37-Andhra Pradesh", "38-Ladakh"
)

val INVOICE_VOUCHER_TYPES = setOf(
    "Sale", "Purchase", "Sale Return", "Purchase Return",
    "Delivery Challan", "Quotation", "Sale Order", "Purchase Order"
)

val COMMON_UNITS = listOf("Box", "Dzn", "Pcs", "Pack", "Set", "Kg", "Grm", "Ltr", "Mtr", "Roll", "Bag", "Pair")

val COPY_OPTIONS = listOf(
    "Original",
    "Original,Duplicate",
    "Original,Duplicate,Triplicate"
)

fun formatTransportDetails(d: TransportDetails): String {
    val parts = mutableListOf<String>()
    if (d.transportName.isNotBlank()) parts.add("Trans: ${d.transportName.trim()}")
    if (d.vehicle.isNotBlank()) parts.add("Veh: ${d.vehicle.trim()}")
    if (d.nag.isNotBlank()) parts.add("NAG: ${d.nag.trim()}")
    if (d.deliveryLocation.isNotBlank()) parts.add("Loc: ${d.deliveryLocation.trim()}")
    return parts.joinToString(" | ")
}

fun parseTransportDetails(raw: String): TransportDetails {
    if (raw.isBlank()) return TransportDetails()
    var tName = ""
    var veh = ""
    var nag = "1"
    var loc = ""
    var matchedAny = false
    raw.split("|").map { it.trim() }.forEach { part ->
        when {
            part.startsWith("Trans:", ignoreCase = true) -> { tName = part.substringAfter(":").trim(); matchedAny = true }
            part.startsWith("Veh:", ignoreCase = true) -> { veh = part.substringAfter(":").trim(); matchedAny = true }
            part.startsWith("NAG:", ignoreCase = true) -> { nag = part.substringAfter(":").trim(); matchedAny = true }
            part.startsWith("Loc:", ignoreCase = true) -> { loc = part.substringAfter(":").trim(); matchedAny = true }
        }
    }
    return if (matchedAny) TransportDetails(tName, veh, nag.ifBlank { "1" }, loc)
    else TransportDetails(transportName = raw.trim(), nag = "1")
}

fun encodeTxnNote(meta: TxnMeta): String {
    val tags = mutableListOf<String>()
    if (meta.ewayBillNo.isNotBlank()) tags.add("[EWAY:${meta.ewayBillNo.trim()}]")
    if (meta.stateOfSupply.isNotBlank()) tags.add("[STATE:${meta.stateOfSupply.trim()}]")
    if (meta.copies.isNotBlank() && meta.copies != "Original") tags.add("[COPIES:${meta.copies.trim()}]")
    if (meta.billDiscPct > 0.0 || meta.billDiscAmt > 0.0) {
        tags.add("[BDISC:%.2f:%.2f]".format(Locale.US, meta.billDiscPct, meta.billDiscAmt))
    }
    val noteClean = meta.userNote.trim()
    return (listOf(noteClean).filter { it.isNotBlank() } + tags).joinToString(" ").trim()
}

fun parseTxnMeta(rawNote: String, fallbackState: String = ""): TxnMeta {
    if (rawNote.isBlank()) return TxnMeta(stateOfSupply = fallbackState)
    var text = rawNote
    var eway = ""
    var state = fallbackState
    var copies = "Original"
    var discPct = 0.0
    var discAmt = 0.0

    val ewayM = Regex("\\[EWAY:([^\\]]*)]").find(text)
    if (ewayM != null) { eway = ewayM.groupValues[1].trim(); text = text.replace(ewayM.value, "") }

    val stateM = Regex("\\[STATE:([^\\]]*)]").find(text)
    if (stateM != null) { state = stateM.groupValues[1].trim(); text = text.replace(stateM.value, "") }

    val copiesM = Regex("\\[COPIES:([^\\]]*)]").find(text)
    if (copiesM != null) { copies = copiesM.groupValues[1].trim().ifBlank { "Original" }; text = text.replace(copiesM.value, "") }

    val discM = Regex("\\[BDISC:([0-9.]+):([0-9.]+)]").find(text)
    if (discM != null) {
        discPct = discM.groupValues[1].toDoubleOrNull() ?: 0.0
        discAmt = discM.groupValues[2].toDoubleOrNull() ?: 0.0
        text = text.replace(discM.value, "")
    }
    return TxnMeta(text.trim(), eway, state, copies, discPct, discAmt)
}

fun formatDisplayDateSlash(iso: String): String {
    return try {
        val inp = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val out = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val d = inp.parse(iso)
        if (d != null) out.format(d) else iso
    } catch (_: Exception) { iso }
}

fun formatDisplayDateShort(iso: String): String {
    return try {
        val inp = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val out = SimpleDateFormat("dd MMM, yy", Locale.getDefault())
        val d = inp.parse(iso)
        if (d != null) out.format(d) else iso
    } catch (_: Exception) { iso }
}

fun showAndroidDatePicker(context: Context, currentIso: String, onPicked: (String) -> Unit) {
    val cal = Calendar.getInstance()
    try {
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(currentIso)
        if (d != null) cal.time = d
    } catch (_: Exception) {}
    DatePickerDialog(
        context,
        { _, year, month, day ->
            val iso = "%04d-%02d-%02d".format(Locale.US, year, month + 1, day)
            onPicked(iso)
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    ).show()
}

private fun updateDescriptionWithSizes(currentDesc: String, sizes: List<String>): String {
    val sizeLine = if (sizes.isNotEmpty()) "Sizes: ${sizes.joinToString(", ")}" else ""
    val otherLines = currentDesc.lines()
        .map { it.trimEnd() }
        .filterNot { it.trimStart().startsWith("Sizes:", ignoreCase = true) }
        .filter { it.isNotBlank() }
    return (listOf(sizeLine).filter { it.isNotBlank() } + otherLines).joinToString("\n")
}

private fun recalculateLineForTaxMode(line: BillLine, isGstIncl: Boolean): BillLine {
    val gross = line.qty * line.rate
    val discAmt = gross * (line.discountPct / 100.0)
    val netBase = (gross - discAmt).coerceAtLeast(0.0)
    val taxable = if (isGstIncl) netBase / (1.0 + line.gst / 100.0) else netBase
    val tax = if (isGstIncl) netBase - taxable else netBase * (line.gst / 100.0)
    return line.copy(discountAmt = discAmt, taxable = taxable, tax = tax, total = taxable + tax)
}

private fun fmtCleanNum(v: Double): String {
    return if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v)
}

// ---------- PAYMENT ENTRY DIALOG ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentEntryDialog(
    firmId: Long,
    type: String,
    parties: List<PartyEntity>,
    banks: List<BankEntity> = emptyList(),
    initialParty: PartyEntity? = null,
    onDismiss: () -> Unit,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?) -> Unit
) {
    var selectedParty by remember(initialParty?.id) { mutableStateOf(initialParty ?: parties.firstOrNull()) }
    var partyExpanded by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Cash") }
    var selectedBank by remember { mutableStateOf(banks.firstOrNull()) }
    var bankExpanded by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(type, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (type != "Expense") {
                    ExposedDropdownMenuBox(
                        expanded = partyExpanded,
                        onExpandedChange = { partyExpanded = !partyExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedParty?.name ?: "Select Party",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Party *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = partyExpanded,
                            onDismissRequest = { partyExpanded = false }
                        ) {
                            parties.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} (₹%.0f)".format(p.bal), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        selectedParty = p
                                        partyExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Cash", "Bank / UPI", "Cheque").forEach { m ->
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m, fontSize = 11.sp) })
                    }
                }
                if (mode == "Bank / UPI" && banks.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = bankExpanded,
                        onExpandedChange = { bankExpanded = !bankExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedBank?.name ?: "Select Bank",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Bank Account") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = bankExpanded,
                            onDismissRequest = { bankExpanded = false }
                        ) {
                            banks.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.name) },
                                    onClick = { selectedBank = b; bankExpanded = false }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (type == "Expense") "Expense Category / Note" else "Remarks / Ref No.") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (amt > 0 && (type == "Expense" || selectedParty != null)) {
                        val p = selectedParty
                        val updatedParty = if (p != null && type != "Expense") {
                            val delta = if (type == "Payment-In") -amt else amt
                            p.copy(bal = p.bal + delta, lastDate = today)
                        } else null
                        onSave(
                            TxnEntity(
                                id = System.currentTimeMillis(),
                                firmId = firmId,
                                type = type,
                                date = today,
                                partyId = p?.id ?: 0L,
                                partyName = if (type == "Expense") note.ifBlank { "Expense" } else (p?.name ?: ""),
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = mode,
                                note = note.trim(),
                                bankName = if (mode == "Bank / UPI") (selectedBank?.name ?: "") else ""
                            ),
                            updatedParty
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ---------- FULL-SCREEN "ADD ITEMS TO SALE" (with Multi-Select Variant Chips -> Auto Description) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddItemToBillScreen(
    type: String,
    items: List<ItemEntity>,
    selectedParty: PartyEntity?,
    txns: List<TxnEntity>,
    isGstInclDefault: Boolean,
    isWholesaleDefault: Boolean,
    existingLine: BillLine?,
    onBack: () -> Unit,
    onCommitLine: (line: BillLine, addAnother: Boolean) -> Unit
) {
    val context = LocalContext.current
    var formKey by remember { mutableStateOf(0) }

    var matchedItem by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.let { el -> items.find { it.id == el.itemId } })
    }
    var itemNameText by remember(existingLine, formKey) {
        mutableStateOf(
            existingLine?.name?.let { nm ->
                if (existingLine.variantName.isNotBlank()) nm.removeSuffix(" (${existingLine.variantName})") else nm
            } ?: ""
        )
    }
    var itemDropdownExpanded by remember { mutableStateOf(false) }

    var qtyText by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.let { fmtCleanNum(it.qty) } ?: "1")
    }
    var unit by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.unit?.ifBlank { "Pcs" } ?: "Dzn")
    }
    var unitExpanded by remember { mutableStateOf(false) }

    var rateText by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.let { fmtCleanNum(it.rate) } ?: "")
    }
    var withTax by remember(existingLine, formKey) { mutableStateOf(isGstInclDefault) }
    var taxModeExpanded by remember { mutableStateOf(false) }

    var gstText by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.let { fmtCleanNum(it.gst) } ?: "5")
    }
    var hsnText by remember(existingLine, formKey) { mutableStateOf(existingLine?.hsn ?: "") }
    var discPctText by remember(existingLine, formKey) {
        mutableStateOf(if ((existingLine?.discountPct ?: 0.0) > 0.0) fmtCleanNum(existingLine!!.discountPct) else "")
    }
    var description by remember(existingLine, formKey) { mutableStateOf(existingLine?.description ?: "") }
    var batchNo by remember(existingLine, formKey) { mutableStateOf(existingLine?.batchNo ?: "") }
    var mfgDate by remember(existingLine, formKey) { mutableStateOf(existingLine?.mfgDate ?: "") }

    var customSizeInput by remember { mutableStateOf("") }
    var showAddSizeField by remember { mutableStateOf(false) }
    var showExtraTaxFields by remember { mutableStateOf(true) }

    val selectedSizes = remember(existingLine, formKey) {
        mutableStateListOf<String>().apply {
            if (existingLine != null) {
                val parsed = existingLine.selectedVariants
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                if (parsed.isNotEmpty()) addAll(parsed)
                else if (existingLine.variantName.isNotBlank()) add(existingLine.variantName)
            }
        }
    }

    val itemVariants = remember(matchedItem?.id) {
        matchedItem?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    // Merge saved item variants + any custom sizes user added on this screen
    val allSizeOptions = remember(itemVariants, selectedSizes.toList()) {
        val names = itemVariants.map { it.name }.toMutableList()
        selectedSizes.forEach { sz ->
            if (names.none { it.equals(sz, ignoreCase = true) }) names.add(sz)
        }
        names
    }

    fun findLastPartyRate(itemId: Long): Double? {
        val pid = selectedParty?.id ?: return null
        val lineType = object : TypeToken<List<BillLine>>() {}.type
        txns.filter { it.partyId == pid && it.type == type }.forEach { t ->
            val ls: List<BillLine> = try { Gson().fromJson(t.itemsJson, lineType) ?: emptyList() } catch (_: Exception) { emptyList() }
            val match = ls.find { it.itemId == itemId }
            if (match != null && match.rate > 0) return match.rate
        }
        return null
    }

    fun defaultRateFor(it: ItemEntity): Double {
        val lastRate = findLastPartyRate(it.id)
        if (lastRate != null) return lastRate
        return if (type.startsWith("Sale") || type == "Delivery Challan" || type == "Quotation" || type == "Sale Order") {
            if (isWholesaleDefault && it.wholeRate > 0) it.wholeRate else it.saleRate
        } else {
            it.purchRate
        }
    }

    val unitChoices = remember(matchedItem?.id) {
        val list = mutableListOf<String>()
        matchedItem?.let { m ->
            if (m.unit.isNotBlank()) list.add(m.unit)
            if (m.secUnit.isNotBlank() && list.none { it.equals(m.secUnit, ignoreCase = true) }) list.add(m.secUnit)
        }
        COMMON_UNITS.forEach { u ->
            if (list.none { it.equals(u, ignoreCase = true) }) list.add(u)
        }
        list
    }

    val lastPartyRate = remember(matchedItem?.id, selectedParty?.id) {
        matchedItem?.let { findLastPartyRate(it.id) }
    }

    val qVal = qtyText.toDoubleOrNull() ?: 0.0
    val rVal = rateText.toDoubleOrNull() ?: 0.0
    val gVal = gstText.toDoubleOrNull() ?: 0.0
    val dPctVal = (discPctText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
    val grossVal = qVal * rVal
    val dAmtVal = grossVal * (dPctVal / 100.0)
    val netBaseVal = (grossVal - dAmtVal).coerceAtLeast(0.0)
    val taxableVal = if (withTax) netBaseVal / (1.0 + gVal / 100.0) else netBaseVal
    val taxVal = if (withTax) netBaseVal - taxableVal else netBaseVal * (gVal / 100.0)
    val lineTotalVal = taxableVal + taxVal

    val filteredInventory = remember(itemNameText, items) {
        if (itemNameText.isBlank()) items.take(25)
        else items.filter {
            it.name.contains(itemNameText, ignoreCase = true) ||
                it.hsn.contains(itemNameText, ignoreCase = true)
        }.take(25)
    }

    fun toggleVariantChip(sizeName: String) {
        val idx = selectedSizes.indexOfFirst { it.equals(sizeName, ignoreCase = true) }
        if (idx >= 0) selectedSizes.removeAt(idx) else selectedSizes.add(sizeName)
        description = updateDescriptionWithSizes(description, selectedSizes)
        // If single variant selected and has a custom rate, auto-fill it
        if (selectedSizes.size == 1) {
            val vObj = itemVariants.find { it.name.equals(selectedSizes.first(), ignoreCase = true) }
            if (vObj != null && vObj.rate > 0 && (rVal == 0.0 || matchedItem?.wholeRate == 0.0)) {
                rateText = fmtCleanNum(vObj.rate)
            }
        }
    }

    fun buildAndCommit(addAnother: Boolean) {
        val cleanName = itemNameText.trim()
        if (cleanName.isBlank()) {
            Toast.makeText(context, "Item Name enter ya select karein", Toast.LENGTH_SHORT).show()
            return
        }
        if (qVal <= 0.0) {
            Toast.makeText(context, "Quantity 0 se zyada honi chahiye", Toast.LENGTH_SHORT).show()
            return
        }
        val m = matchedItem
        val useSec = m != null && m.secUnit.isNotBlank() && m.conv > 0.0 && unit.equals(m.secUnit, ignoreCase = true)
        val baseQtyVal = if (useSec && m != null) qVal / m.conv else qVal
        val singleVariant = if (selectedSizes.size == 1) selectedSizes.first() else ""
        val joinedVariants = selectedSizes.joinToString(", ")
        val finalName = if (singleVariant.isNotBlank() && !cleanName.endsWith("($singleVariant)")) {
            "$cleanName ($singleVariant)"
        } else {
            cleanName
        }

        val line = BillLine(
            itemId = m?.id ?: 0L,
            name = finalName,
            unit = unit.trim().ifBlank { "Pcs" },
            qty = qVal,
            rate = rVal,
            gst = gVal,
            taxable = taxableVal,
            tax = taxVal,
            total = lineTotalVal,
            variantName = singleVariant,
            discountPct = dPctVal,
            discountAmt = dAmtVal,
            hsn = hsnText.trim(),
            baseQty = baseQtyVal,
            description = description.trim(),
            selectedVariants = joinedVariants,
            batchNo = batchNo.trim(),
            mfgDate = mfgDate.trim()
        )
        onCommitLine(line, addAnother)
        if (addAnother) {
            formKey += 1
        }
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    Text(
                        if (existingLine != null) "Edit Item in $type" else "Add Items to $type",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(onClick = { showExtraTaxFields = !showExtraTaxFields }) {
                        Icon(Icons.Default.Settings, contentDescription = "Toggle GST/HSN/Disc", tint = if (showExtraTaxFields) BrandBlue else TextMuted)
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Row(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(Color.White)
                            .clickable { buildAndCommit(addAnother = true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Save & New", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(if (type.startsWith("Sale")) SaleRed else BrandBlue)
                            .clickable { buildAndCommit(addAnother = false) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Form White Section (matches screenshot layout)
            Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Item Name (editable autocomplete dropdown)
                    ExposedDropdownMenuBox(
                        expanded = itemDropdownExpanded && filteredInventory.isNotEmpty(),
                        onExpandedChange = { itemDropdownExpanded = !itemDropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = itemNameText,
                            onValueChange = { txt ->
                                itemNameText = txt
                                itemDropdownExpanded = true
                                val exact = items.find { it.name.equals(txt.trim(), ignoreCase = true) }
                                if (exact == null && matchedItem != null && !matchedItem!!.name.equals(txt.trim(), ignoreCase = true)) {
                                    matchedItem = null
                                }
                            },
                            label = { Text("Item Name") },
                            placeholder = { Text("e.g. Hosiery Items / Select Item") },
                            singleLine = true,
                            trailingIcon = {
                                if (itemNameText.isNotBlank()) {
                                    IconButton(onClick = {
                                        itemNameText = ""
                                        matchedItem = null
                                        selectedSizes.clear()
                                        itemDropdownExpanded = true
                                    }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = itemDropdownExpanded)
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = BrandBlue,
                                focusedLabelColor = BrandBlue
                            ),
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = itemDropdownExpanded && filteredInventory.isNotEmpty(),
                            onDismissRequest = { itemDropdownExpanded = false }
                        ) {
                            filteredInventory.forEach { itm ->
                                val vc = parseVariants(itm.variantsJson).size
                                val showRate = defaultRateFor(itm)
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(itm.name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "Stk: ${fmtCleanNum(itm.stock)} ${itm.unit}  •  ₹${fmtCleanNum(showRate)}${if (vc > 0) "  •  $vc Sizes" else ""}",
                                                fontSize = 11.sp,
                                                color = TextMuted
                                            )
                                        }
                                    },
                                    onClick = {
                                        matchedItem = itm
                                        itemNameText = itm.name
                                        unit = itm.unit.ifBlank { "Pcs" }
                                        rateText = fmtCleanNum(defaultRateFor(itm))
                                        gstText = fmtCleanNum(itm.gst)
                                        hsnText = itm.hsn
                                        selectedSizes.clear()
                                        description = updateDescriptionWithSizes(description, emptyList())
                                        itemDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Quantity + Unit Row
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it },
                            label = { Text("Quantity") },
                            placeholder = { Text("0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        ExposedDropdownMenuBox(
                            expanded = unitExpanded,
                            onExpandedChange = { unitExpanded = !unitExpanded },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = unit,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Unit") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitExpanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = unitExpanded,
                                onDismissRequest = { unitExpanded = false }
                            ) {
                                unitChoices.forEach { u ->
                                    DropdownMenuItem(
                                        text = {
                                            val m = matchedItem
                                            val convTag = if (m != null && m.secUnit.isNotBlank() && m.conv > 0 && u.equals(m.secUnit, ignoreCase = true)) {
                                                " (1 ${m.unit} = ${fmtCleanNum(m.conv)})"
                                            } else ""
                                            Text("$u$convTag")
                                        },
                                        onClick = {
                                            val m = matchedItem
                                            val curR = rateText.toDoubleOrNull() ?: 0.0
                                            if (m != null && m.secUnit.isNotBlank() && m.conv > 0 && curR > 0) {
                                                if (unit.equals(m.unit, ignoreCase = true) && u.equals(m.secUnit, ignoreCase = true)) {
                                                    rateText = "%.2f".format(Locale.US, curR / m.conv)
                                                } else if (unit.equals(m.secUnit, ignoreCase = true) && u.equals(m.unit, ignoreCase = true)) {
                                                    rateText = "%.2f".format(Locale.US, curR * m.conv)
                                                }
                                            }
                                            unit = u
                                            unitExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Rate + With Tax / Without Tax Row
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = rateText,
                            onValueChange = { rateText = it },
                            label = { Text("Rate (Price/Unit)") },
                            placeholder = { Text("0.00") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        ExposedDropdownMenuBox(
                            expanded = taxModeExpanded,
                            onExpandedChange = { taxModeExpanded = !taxModeExpanded },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = if (withTax) "With Tax" else "Without Tax",
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = taxModeExpanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = taxModeExpanded,
                                onDismissRequest = { taxModeExpanded = false }
                            ) {
                                DropdownMenuItem(text = { Text("With Tax (Incl. GST)") }, onClick = { withTax = true; taxModeExpanded = false })
                                DropdownMenuItem(text = { Text("Without Tax (Excl. GST)") }, onClick = { withTax = false; taxModeExpanded = false })
                            }
                        }
                    }

                    if (lastPartyRate != null) {
                        Text(
                            "Last rate for ${selectedParty?.name}: ₹%.2f".format(lastPartyRate),
                            fontSize = 11.sp,
                            color = SuccessGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Live Line Calculation Preview
                    if (qVal > 0 && rVal > 0) {
                        Surface(color = Color(0xFFEEF5FF), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Taxable: ₹%.2f  •  GST %.0f%%: ₹%.2f".format(taxableVal, gVal, taxVal),
                                        fontSize = 11.sp,
                                        color = BrandBlue,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (dPctVal > 0) {
                                        Text("Discount %.1f%%: -₹%.2f".format(dPctVal, dAmtVal), fontSize = 10.5.sp, color = WarningOrange)
                                    }
                                }
                                Text(
                                    "₹ %.2f".format(lineTotalVal),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = TextDark,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    // MULTI-SELECT VARIANTS / SIZES PICKER -> auto-populates Description!
                    Surface(
                        color = BgLight,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (selectedSizes.isNotEmpty()) BrandBlue.copy(alpha = 0.5f) else Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Select Sizes / Variants${if (selectedSizes.isNotEmpty()) " (${selectedSizes.size})" else ""}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandBlue
                                    )
                                    Text(
                                        "Ek rate wale multiple sizes ek saath select karein (e.g. 60, 65, 70)",
                                        fontSize = 10.sp,
                                        color = TextMuted
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (selectedSizes.isNotEmpty()) {
                                        TextButton(
                                            onClick = {
                                                selectedSizes.clear()
                                                description = updateDescriptionWithSizes(description, emptyList())
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) { Text("Clear", fontSize = 11.sp, color = SaleRed) }
                                    }
                                    TextButton(
                                        onClick = { showAddSizeField = !showAddSizeField },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) { Text(if (showAddSizeField) "Hide" else "+ Size", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Bold) }
                                }
                            }

                            if (allSizeOptions.isNotEmpty()) {
                                allSizeOptions.chunked(3).forEach { rowSizes ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        rowSizes.forEach { sz ->
                                            val isSelected = selectedSizes.any { it.equals(sz, ignoreCase = true) }
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = { toggleVariantChip(sz) },
                                                label = {
                                                    Text(
                                                        sz,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(3 - rowSizes.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    "Tip: '+ Size' dabakar 60, 65, 70 likhein ya pehle se size-variant wala item chunein.",
                                    fontSize = 11.sp,
                                    color = TextMuted
                                )
                            }

                            if (showAddSizeField) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = customSizeInput,
                                        onValueChange = { customSizeInput = it },
                                        placeholder = { Text("e.g. 60, 65, 70", fontSize = 12.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            val added = customSizeInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                            added.forEach { sz ->
                                                if (selectedSizes.none { it.equals(sz, ignoreCase = true) }) {
                                                    selectedSizes.add(sz)
                                                }
                                            }
                                            if (added.isNotEmpty()) {
                                                description = updateDescriptionWithSizes(description, selectedSizes)
                                                customSizeInput = ""
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                    ) { Text("Add", fontSize = 12.sp) }
                                }
                            }
                        }
                    }

                    // Description Field (auto-shows selected sizes like "Sizes: 60, 65, 70" + editable!)
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description") },
                        placeholder = { Text("Selected sizes auto-show here (e.g. Sizes: 60, 65, 70)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // GST / Discount / HSN Row (collapsible via top gear)
                    AnimatedVisibility(visible = showExtraTaxFields) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = discPctText,
                                onValueChange = { discPctText = it },
                                label = { Text("Disc %") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = gstText,
                                onValueChange = { gstText = it },
                                label = { Text("GST %") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = hsnText,
                                onValueChange = { hsnText = it },
                                label = { Text("HSN") },
                                singleLine = true,
                                modifier = Modifier.weight(1.2f)
                            )
                        }
                    }
                }
            }

            // Optional Selected Batch Details Card (matches screenshot)
            Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Selected Batch Details", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                    OutlinedTextField(
                        value = batchNo,
                        onValueChange = { batchNo = it },
                        label = { Text("Batch No.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = mfgDate,
                        onValueChange = { mfgDate = it },
                        label = { Text("Mfg. Date") },
                        placeholder = { Text("YYYY-MM-DD") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, mfgDate) { picked -> mfgDate = picked } }) {
                                Icon(Icons.Default.CalendarToday, contentDescription = "Pick Mfg Date", tint = TextMuted, modifier = Modifier.size(18.dp))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

// ---------- TRANSPORTATION DETAILS MODAL SHEET (exact match to screenshot) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransportationDetailsSheet(
    initial: TransportDetails,
    onDismiss: () -> Unit,
    onSave: (TransportDetails) -> Unit
) {
    var tName by remember { mutableStateOf(initial.transportName) }
    var vehicle by remember { mutableStateOf(initial.vehicle) }
    var nag by remember { mutableStateOf(initial.nag.ifBlank { "1" }) }
    var delLoc by remember { mutableStateOf(initial.deliveryLocation) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Transportation Details", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextDark)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextDark)
                }
            }

            OutlinedTextField(
                value = tName,
                onValueChange = { tName = it },
                label = { Text("Transport Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = vehicle,
                onValueChange = { vehicle = it },
                label = { Text("Vehicle") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = nag,
                onValueChange = { nag = it },
                label = { Text("NAG") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = delLoc,
                onValueChange = { delLoc = it },
                label = { Text("Delivery location") },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { onSave(TransportDetails(tName.trim(), vehicle.trim(), nag.trim().ifBlank { "1" }, delLoc.trim())) },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Save", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

// ---------- REDESIGNED EASY SALE / INVOICE ENTRY & VIEW SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceEntrySheet(
    firm: FirmEntity,
    type: String,
    nextNo: String,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity> = emptyList(),
    banks: List<BankEntity> = emptyList(),
    editingTxn: TxnEntity? = null,
    initialParty: PartyEntity? = null,
    startInViewMode: Boolean = false,
    onBack: () -> Unit,
    onQuickAddParty: (PartyEntity) -> Unit,
    onDeleteTxn: ((TxnEntity) -> Unit)? = null,
    onConvertTxn: ((TxnEntity, String) -> Unit)? = null,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?, itemUpdates: List<ItemEntity>) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    val initialMeta = remember(editingTxn?.id) {
        parseTxnMeta(editingTxn?.note ?: "", initialParty?.state ?: firm.state)
    }
    val initialTransport = remember(editingTxn?.id) {
        parseTransportDetails(editingTxn?.transport ?: "")
    }

    var isViewMode by remember(editingTxn?.id, startInViewMode) {
        mutableStateOf(startInViewMode && editingTxn != null)
    }

    var selectedParty by remember(parties.size, editingTxn?.id, initialParty?.id) {
        mutableStateOf(
            editingTxn?.let { et -> parties.find { it.id == et.partyId } }
                ?: initialParty
                ?: parties.firstOrNull()
        )
    }
    var partyExpanded by remember { mutableStateOf(false) }

    var invNo by remember(editingTxn?.id) {
        mutableStateOf(editingTxn?.no ?: if (firm.invPrefix.isNotBlank() && type == "Sale") "${firm.invPrefix}$nextNo" else nextNo)
    }
    var billDate by remember(editingTxn?.id) { mutableStateOf(editingTxn?.date?.ifBlank { today } ?: today) }
    var dueDate by remember(editingTxn?.id) { mutableStateOf(editingTxn?.dueDate ?: "") }
    var ewayBillNo by remember(editingTxn?.id) { mutableStateOf(initialMeta.ewayBillNo) }
    var userNote by remember(editingTxn?.id) { mutableStateOf(AccountingEngine.stripInternalTags(initialMeta.userNote)) }
    var copies by remember(editingTxn?.id) { mutableStateOf(initialMeta.copies.ifBlank { "Original" }) }
    var copiesExpanded by remember { mutableStateOf(false) }
    var stateOfSupply by remember(editingTxn?.id) {
        mutableStateOf(
            initialMeta.stateOfSupply.ifBlank {
                selectedParty?.state?.ifBlank { firm.state } ?: firm.state
            }
        )
    }
    var stateExpanded by remember { mutableStateOf(false) }

    var transportDetails by remember(editingTxn?.id) { mutableStateOf(initialTransport) }
    var showTransportSheet by remember { mutableStateOf(false) }

    var isGstIncl by remember { mutableStateOf(true) }
    var taxDropdownExpanded by remember { mutableStateOf(false) }
    var isWholesaleRate by remember { mutableStateOf(true) }
    var billedItemsExpanded by remember { mutableStateOf(true) }

    var billDiscPctText by remember(editingTxn?.id) {
        mutableStateOf(if (initialMeta.billDiscPct > 0.0) fmtCleanNum(initialMeta.billDiscPct) else "")
    }
    var billDiscAmtText by remember(editingTxn?.id) {
        mutableStateOf(if (initialMeta.billDiscAmt > 0.0) fmtCleanNum(initialMeta.billDiscAmt) else "0.0")
    }
    var extraChargeText by remember(editingTxn?.id) {
        mutableStateOf(if ((editingTxn?.extraCharge ?: 0.0) != 0.0) fmtCleanNum(editingTxn!!.extraCharge) else "")
    }
    var autoRoundOff by remember(editingTxn?.id) {
        mutableStateOf(editingTxn?.let { it.roundOff != 0.0 } ?: true)
    }
    var receivedChecked by remember(editingTxn?.id) {
        mutableStateOf((editingTxn?.paidAmt ?: 0.0) > 0.0)
    }
    var paidText by remember(editingTxn?.id) {
        mutableStateOf(if ((editingTxn?.paidAmt ?: 0.0) > 0.0) fmtCleanNum(editingTxn!!.paidAmt) else "0.0")
    }
    var payMode by remember(editingTxn?.id) { mutableStateOf(editingTxn?.payMode ?: "Cash") }
    var payModeExpanded by remember { mutableStateOf(false) }
    var selectedBank by remember(editingTxn?.id, banks.size) {
        mutableStateOf(
            editingTxn?.let { et -> banks.find { it.name.equals(et.bankName, ignoreCase = true) } } ?: banks.firstOrNull()
        )
    }
    var bankExpanded by remember { mutableStateOf(false) }

    var includeBankSign by remember { mutableStateOf(true) }
    var pdfTemplate by remember { mutableStateOf("Classic") }
    var fitSinglePage by remember { mutableStateOf(true) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showQuickPartyDialog by remember { mutableStateOf(false) }

    val lines = remember(editingTxn?.id) {
        mutableStateListOf<BillLine>().apply {
            if (editingTxn != null) {
                try {
                    val lt = object : TypeToken<List<BillLine>>() {}.type
                    val parsed: List<BillLine> = Gson().fromJson(editingTxn.itemsJson, lt) ?: emptyList()
                    addAll(parsed)
                } catch (_: Exception) {}
            }
        }
    }

    var showAddItemScreen by remember { mutableStateOf(false) }
    var editingLineIndex by remember { mutableStateOf<Int?>(null) }

    val firmStateCode = firm.state.take(2)
    val supplyStateCode = stateOfSupply.take(2).ifBlank { selectedParty?.state?.take(2) ?: firmStateCode }
    val isInterState = firmStateCode.isNotBlank() && supplyStateCode.isNotBlank() && firmStateCode != supplyStateCode

    val itemsTotal = lines.sumOf { it.total }
    val billDiscAmtVal = (billDiscAmtText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, itemsTotal)
    val billDiscPctVal = if (itemsTotal > 0) (billDiscAmtVal / itemsTotal * 100.0) else (billDiscPctText.toDoubleOrNull() ?: 0.0)
    val afterDisc = (itemsTotal - billDiscAmtVal).coerceAtLeast(0.0)
    val extraCharge = extraChargeText.toDoubleOrNull() ?: 0.0
    val rawGrandTotal = afterDisc + extraCharge
    val roundedTotal = if (autoRoundOff) round(rawGrandTotal) else rawGrandTotal
    val roundOffVal = roundedTotal - rawGrandTotal
    val paidAmt = if (receivedChecked) (paidText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0
    val balDue = (roundedTotal - paidAmt).coerceAtLeast(0.0)

    fun buildCurrentTxnEntity(): TxnEntity {
        val p = selectedParty
        val encodedNote = encodeTxnNote(
            TxnMeta(
                userNote = userNote,
                ewayBillNo = ewayBillNo,
                stateOfSupply = stateOfSupply,
                copies = copies,
                billDiscPct = billDiscPctVal,
                billDiscAmt = billDiscAmtVal
            )
        )
        return TxnEntity(
            id = editingTxn?.id ?: System.currentTimeMillis(),
            firmId = firm.id,
            type = type,
            no = invNo.trim(),
            date = billDate.ifBlank { today },
            partyId = p?.id ?: 0L,
            partyName = p?.name ?: "",
            total = roundedTotal,
            paidAmt = paidAmt,
            balDue = balDue,
            payMode = payMode,
            note = encodedNote,
            itemsJson = Gson().toJson(lines),
            dueDate = dueDate.trim(),
            transport = formatTransportDetails(transportDetails),
            extraCharge = extraCharge,
            roundOff = roundOffVal,
            isInterState = isInterState,
            bankName = if (payMode == "Bank / UPI") (selectedBank?.name ?: "") else ""
        )
    }

    val printingBank = remember(banks, firm.id) {
        val pid = AppPrefs.getPrintingBankId(context, firm.id)
        banks.find { it.id == pid }
    }

    fun triggerSave(afterShareMode: String? = null) {
        if (lines.isEmpty()) {
            Toast.makeText(context, "Kam se kam 1 item add karein", Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedParty == null) {
            Toast.makeText(context, "Customer / Party select karein", Toast.LENGTH_SHORT).show()
            return
        }
        val txnToSave = buildCurrentTxnEntity()
        val p = selectedParty!!
        val nonImpacting = type in listOf("Quotation", "Sale Order", "Purchase Order")
        val balDelta = if (nonImpacting) 0.0 else AccountingEngine.partyBalanceDelta(txnToSave)
        val updatedParty = if (nonImpacting) null else p.copy(bal = p.bal + balDelta, lastDate = billDate.ifBlank { today })
        onSave(txnToSave, updatedParty, emptyList())
        if (afterShareMode == "A4") {
            NativeExportUtils.generateInvoicePdf(context, firm, txnToSave, includeBankSign, p.shipAddr, pdfTemplate, printingBank, fitSinglePage)
        } else if (afterShareMode == "80mm") {
            NativeExportUtils.generateThermalReceiptPdf(context, firm, txnToSave, printingBank)
        }
    }

    // FULL-SCREEN "Add Items to Sale" route inside InvoiceEntrySheet!
    if (showAddItemScreen) {
        AddItemToBillScreen(
            type = type,
            items = items,
            selectedParty = selectedParty,
            txns = txns,
            isGstInclDefault = isGstIncl,
            isWholesaleDefault = isWholesaleRate,
            existingLine = editingLineIndex?.let { lines.getOrNull(it) },
            onBack = { showAddItemScreen = false; editingLineIndex = null },
            onCommitLine = { newLine, addAnother ->
                val idx = editingLineIndex
                if (idx != null && idx in lines.indices) {
                    lines[idx] = newLine
                } else {
                    lines.add(newLine)
                }
                if (!addAnother) {
                    showAddItemScreen = false
                    editingLineIndex = null
                } else {
                    editingLineIndex = null
                    Toast.makeText(context, "Item added! Agla item dal sakte hain", Toast.LENGTH_SHORT).show()
                }
            }
        )
        return
    }

    val creditExceeded = selectedParty != null && selectedParty!!.creditLimit > 0 && type == "Sale" && (selectedParty!!.bal + balDue) > selectedParty!!.creditLimit
    val titleText = when (type) {
        "Quotation" -> "Estimate / Quotation"
        "Sale Order", "Purchase Order", "Delivery Challan" -> type
        else -> type
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text(titleText, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (isViewMode && editingTxn != null) {
                        IconButton(onClick = {
                            NativeExportUtils.generateInvoicePdf(
                                context, firm, buildCurrentTxnEntity(), includeBankSign,
                                selectedParty?.shipAddr ?: "", pdfTemplate, printingBank, fitSinglePage
                            )
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share PDF", tint = TextDark)
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Share A4 Invoice PDF") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                    onClick = {
                                        showMoreMenu = false
                                        NativeExportUtils.generateInvoicePdf(context, firm, buildCurrentTxnEntity(), includeBankSign, selectedParty?.shipAddr ?: "", pdfTemplate, printingBank, fitSinglePage)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Print / Share 80mm Thermal") },
                                    leadingIcon = { Icon(Icons.Default.Print, null, tint = SuccessGreen) },
                                    onClick = {
                                        showMoreMenu = false
                                        NativeExportUtils.generateThermalReceiptPdf(context, firm, buildCurrentTxnEntity(), printingBank)
                                    }
                                )
                                if (onConvertTxn != null && type in listOf("Delivery Challan", "Quotation", "Sale Order")) {
                                    DropdownMenuItem(
                                        text = { Text("Convert to Sale Invoice") },
                                        leadingIcon = { Icon(Icons.Default.SwapHoriz, null, tint = SuccessGreen) },
                                        onClick = { showMoreMenu = false; onConvertTxn(editingTxn, "Sale") }
                                    )
                                }
                                if (onConvertTxn != null && type == "Purchase Order") {
                                    DropdownMenuItem(
                                        text = { Text("Convert to Purchase Bill") },
                                        leadingIcon = { Icon(Icons.Default.SwapHoriz, null, tint = BrandBlue) },
                                        onClick = { showMoreMenu = false; onConvertTxn(editingTxn, "Purchase") }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("PDF Template & Settings") },
                                    leadingIcon = { Icon(Icons.Default.Settings, null, tint = TextMuted) },
                                    onClick = { showMoreMenu = false; showSettingsDialog = true }
                                )
                            }
                        }
                    } else {
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Bill Settings", tint = TextDark)
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                if (isViewMode) {
                    Row(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(Color.White)
                                .clickable { confirmDelete = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Delete", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(BrandBlue)
                                .clickable { isViewMode = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Edit", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                        }
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(Color.White)
                                .clickable {
                                    if (editingTxn != null) confirmDelete = true else onBack()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (editingTxn != null) "Delete" else "Cancel", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(BrandBlue)
                                .clickable { triggerSave(null) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                        }
                        Box {
                            IconButton(
                                modifier = Modifier.width(44.dp).fillMaxHeight(),
                                onClick = { showMoreMenu = true }
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Save Options", tint = BrandBlue)
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Save & Share A4 PDF") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                    onClick = { showMoreMenu = false; triggerSave("A4") }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save & Thermal 80mm") },
                                    leadingIcon = { Icon(Icons.Default.Print, null, tint = SuccessGreen) },
                                    onClick = { showMoreMenu = false; triggerSave("80mm") }
                                )
                                DropdownMenuItem(
                                    text = { Text("Bill & PDF Settings") },
                                    leadingIcon = { Icon(Icons.Default.Settings, null, tint = TextMuted) },
                                    onClick = { showMoreMenu = false; showSettingsDialog = true }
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
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Invoice No. | Date White Header Bar
            item {
                Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Invoice No.", fontSize = 11.sp, color = TextMuted)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable(enabled = !isViewMode) {
                                    // Allow quick tap edit via inline dialog if needed — actually keep field editable
                                }
                            ) {
                                if (isViewMode) {
                                    Text(invNo.ifBlank { "-" }, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                } else {
                                    androidx.compose.foundation.text.BasicTextField(
                                        value = invNo,
                                        onValueChange = { invNo = it },
                                        singleLine = true,
                                        textStyle = androidx.compose.ui.text.TextStyle(
                                            color = TextDark,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                        Box(modifier = Modifier.width(1.dp).height(34.dp).background(Color(0xFFE2E8F0)))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 14.dp)
                                .clickable(enabled = !isViewMode) {
                                    showAndroidDatePicker(context, billDate) { picked -> billDate = picked }
                                }
                        ) {
                            Text("Date", fontSize = 11.sp, color = TextMuted)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(formatDisplayDateSlash(billDate), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                if (!isViewMode) {
                                    Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // 2. Party Balance + Customer Name * + E-Way Bill No.
            item {
                Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        selectedParty?.let { p ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Text(
                                    "Party Balance: ",
                                    fontSize = 11.5.sp,
                                    color = TextMuted
                                )
                                Text(
                                    "₹%.0f".format(kotlin.math.abs(p.bal)),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (p.bal >= 0) SuccessGreen else WarningOrange
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExposedDropdownMenuBox(
                                expanded = !isViewMode && partyExpanded,
                                onExpandedChange = { if (!isViewMode) partyExpanded = !partyExpanded },
                                modifier = Modifier.weight(1f)
                            ) {
                                OutlinedTextField(
                                    value = selectedParty?.name?.uppercase() ?: "Select Party",
                                    onValueChange = {},
                                    readOnly = true,
                                    singleLine = true,
                                    label = { Text(if (type.startsWith("Purchase")) "Supplier Name *" else "Customer Name *") },
                                    trailingIcon = {
                                        if (!isViewMode) ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExpanded)
                                    },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(
                                    expanded = !isViewMode && partyExpanded,
                                    onDismissRequest = { partyExpanded = false }
                                ) {
                                    parties.forEach { p ->
                                        DropdownMenuItem(
                                            text = { Text("${p.name.uppercase()} (${p.state.take(2)})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            onClick = {
                                                selectedParty = p
                                                if (p.state.isNotBlank()) stateOfSupply = p.state
                                                partyExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                            if (!isViewMode) {
                                IconButton(onClick = { showQuickPartyDialog = true }) {
                                    Icon(Icons.Default.PersonAdd, contentDescription = "Add Party", tint = BrandBlue)
                                }
                            }
                        }

                        if (creditExceeded && !isViewMode) {
                            Surface(color = Color(0xFFFEE2E2), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Credit Limit Alert: New balance ₹%.0f exceeds limit ₹%.0f!".format(selectedParty!!.bal + balDue, selectedParty!!.creditLimit),
                                    color = SaleRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = ewayBillNo,
                            onValueChange = { if (!isViewMode) ewayBillNo = it },
                            readOnly = isViewMode,
                            label = { Text("E-Way Bill No.") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 3. Soft Blue "Billed Items | Rate incl. tax v" Banner + Item Cards + "+ Add Items" Button
            item {
                Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Blue Banner
                        Surface(
                            color = Color(0xFF79B8F3),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { billedItemsExpanded = !billedItemsExpanded }
                                ) {
                                    Box(
                                        modifier = Modifier.size(20.dp).clip(CircleShape).background(Color.White),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            if (billedItemsExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = Color(0xFF2196F3),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Billed Items${if (lines.isNotEmpty()) " (${lines.size})" else ""}",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                }

                                Box {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.clickable(enabled = !isViewMode) { taxDropdownExpanded = true }
                                    ) {
                                        Text(
                                            if (isGstIncl) "Rate incl. tax" else "Rate excl. tax",
                                            color = Color.White,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (!isViewMode) {
                                            Icon(Icons.Default.ArrowDropDown, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = taxDropdownExpanded,
                                        onDismissRequest = { taxDropdownExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Rate incl. tax (With GST)") },
                                            onClick = {
                                                isGstIncl = true
                                                taxDropdownExpanded = false
                                                lines.indices.forEach { i -> lines[i] = recalculateLineForTaxMode(lines[i], true) }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Rate excl. tax (Without GST)") },
                                            onClick = {
                                                isGstIncl = false
                                                taxDropdownExpanded = false
                                                lines.indices.forEach { i -> lines[i] = recalculateLineForTaxMode(lines[i], false) }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Item Cards
                        AnimatedVisibility(visible = billedItemsExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (lines.isEmpty()) {
                                    Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        Box(modifier = Modifier.padding(18.dp), contentAlignment = Alignment.Center) {
                                            Text("Abhi koi item add nahi hai — niche '+ Add Items' dabayein", fontSize = 12.sp, color = TextMuted)
                                        }
                                    }
                                } else {
                                    lines.forEachIndexed { idx, l ->
                                        val unitTaxableRate = if (l.qty > 0.0) l.taxable / l.qty else l.rate
                                        val taxTag = if (isInterState) "IGST@%.0f%%".format(l.gst) else "CGST+SGST@%.0f%%".format(l.gst)
                                        Surface(
                                            color = Color(0xFFF8FAFC),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                            modifier = Modifier.fillMaxWidth().clickable(enabled = !isViewMode) {
                                                editingLineIndex = idx
                                                showAddItemScreen = true
                                            }
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(modifier = Modifier.weight(1f).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        Surface(color = Color.White, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFFE2E8F0))) {
                                                            Text(
                                                                "#${idx + 1}",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = TextDark,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(
                                                            l.name.uppercase(),
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = TextDark,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            "₹ %s".format(fmtCleanNum(l.total)),
                                                            fontSize = 14.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = TextDark,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                        if (!isViewMode) {
                                                            IconButton(modifier = Modifier.size(28.dp), onClick = { lines.removeAt(idx) }) {
                                                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SaleRed, modifier = Modifier.size(16.dp))
                                                            }
                                                        }
                                                    }
                                                }

                                                // Show multi-selected sizes / description cleanly right under title!
                                                if (l.description.isNotBlank()) {
                                                    Text(
                                                        l.description,
                                                        fontSize = 11.5.sp,
                                                        fontStyle = FontStyle.Italic,
                                                        color = BrandBlue,
                                                        lineHeight = 15.sp
                                                    )
                                                }
                                                if (l.batchNo.isNotBlank() || l.mfgDate.isNotBlank()) {
                                                    Text(
                                                        buildString {
                                                            if (l.batchNo.isNotBlank()) append("Batch: ${l.batchNo}")
                                                            if (l.batchNo.isNotBlank() && l.mfgDate.isNotBlank()) append(" • ")
                                                            if (l.mfgDate.isNotBlank()) append("Mfg: ${l.mfgDate}")
                                                        },
                                                        fontSize = 10.5.sp,
                                                        color = TextMuted
                                                    )
                                                }

                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Item Subtotal", fontSize = 12.sp, color = TextMuted)
                                                    Text(
                                                        "${fmtCleanNum(l.qty)} ${l.unit} x %.2f = ₹ %.2f".format(unitTaxableRate, l.taxable),
                                                        fontSize = 12.sp,
                                                        color = TextDark
                                                    )
                                                }
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Discount (%): ${fmtCleanNum(l.discountPct)}", fontSize = 12.sp, color = WarningOrange)
                                                    Text("₹ ${fmtCleanNum(l.discountAmt)}", fontSize = 12.sp, color = WarningOrange)
                                                }
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Tax $taxTag: ${fmtCleanNum(l.gst)}%", fontSize = 12.sp, color = TextMuted)
                                                    Text("₹ %.2f".format(l.tax), fontSize = 12.sp, color = TextDark)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Full-Width Outlined "+ Add Items" Button
                        if (!isViewMode) {
                            OutlinedButton(
                                onClick = { editingLineIndex = null; showAddItemScreen = true },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(18.dp).clip(CircleShape).background(BrandBlue),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("Add Items", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            }
                        }
                    }
                }
            }

            // 4. Discount & Charges + Total Amount + Received + Balance Due Card
            item {
                Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Discount & Charges", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)

                            // Discount % <-> ₹ two-way synced row (clean bordered BasicTextField, zero clipping!)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Discount", fontSize = 13.5.sp, color = TextDark, modifier = Modifier.width(66.dp))
                                // % input box
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.8f)),
                                    color = Color.White,
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
                                            androidx.compose.foundation.text.BasicTextField(
                                                value = billDiscPctText,
                                                onValueChange = { txt ->
                                                    if (!isViewMode) {
                                                        billDiscPctText = txt
                                                        val pct = (txt.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
                                                        billDiscAmtText = fmtCleanNum(itemsTotal * pct / 100.0)
                                                    }
                                                },
                                                readOnly = isViewMode,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                                decorationBox = { inner ->
                                                    if (billDiscPctText.isEmpty()) Text("0", color = TextMuted, fontSize = 13.sp)
                                                    inner()
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        Box(
                                            modifier = Modifier.fillMaxHeight().background(Color(0xFFFFF7ED)).padding(horizontal = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("%", color = WarningOrange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                    }
                                }
                                // ₹ input box
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                    color = Color.White,
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                                        Box(
                                            modifier = Modifier.fillMaxHeight().background(Color(0xFFF1F5F9)).padding(horizontal = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("₹", color = TextMuted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                        Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
                                            androidx.compose.foundation.text.BasicTextField(
                                                value = billDiscAmtText,
                                                onValueChange = { txt ->
                                                    if (!isViewMode) {
                                                        billDiscAmtText = txt
                                                        val amt = (txt.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                                        billDiscPctText = if (itemsTotal > 0) "%.1f".format(Locale.US, (amt / itemsTotal * 100.0).coerceAtMost(100.0)) else "0"
                                                    }
                                                },
                                                readOnly = isViewMode,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                                decorationBox = { inner ->
                                                    if (billDiscAmtText.isEmpty()) Text("0.0", color = TextMuted, fontSize = 13.sp)
                                                    inner()
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }

                            // Packing / Freight optional charge row
                            if (!isViewMode || extraCharge != 0.0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Packing / Freight", fontSize = 13.sp, color = TextDark)
                                    OutlinedTextField(
                                        value = extraChargeText,
                                        onValueChange = { if (!isViewMode) extraChargeText = it },
                                        readOnly = isViewMode,
                                        singleLine = true,
                                        placeholder = { Text("0.0", fontSize = 12.sp) },
                                        leadingIcon = { Text("₹", color = TextMuted, fontSize = 12.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.width(140.dp)
                                    )
                                }
                            }

                            // Round Off checkbox + ₹ value
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { autoRoundOff = !autoRoundOff }
                                ) {
                                    Checkbox(
                                        checked = autoRoundOff,
                                        onCheckedChange = { if (!isViewMode) autoRoundOff = it },
                                        enabled = !isViewMode
                                    )
                                    Text("Round Off", fontSize = 13.5.sp, color = TextDark)
                                }
                                Text(
                                    "₹ %.2f".format(roundOffVal),
                                    fontSize = 13.5.sp,
                                    color = TextDark,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Highlighted Total Amount + Received + Balance Due strip
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFFF1F5F9))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Total Amount", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                                Text("₹ %.2f".format(roundedTotal), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextDark)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) {
                                        receivedChecked = !receivedChecked
                                        paidText = if (receivedChecked) fmtCleanNum(roundedTotal) else "0.0"
                                    }
                                ) {
                                    Checkbox(
                                        checked = receivedChecked,
                                        onCheckedChange = { checked ->
                                            if (!isViewMode) {
                                                receivedChecked = checked
                                                paidText = if (checked) fmtCleanNum(roundedTotal) else "0.0"
                                            }
                                        },
                                        enabled = !isViewMode
                                    )
                                    Text(when (type) { "Sale Return" -> "Refund Paid"; "Purchase Return" -> "Refund Recv"; "Purchase" -> "Paid"; else -> "Received" }, fontSize = 14.sp, color = TextDark)
                                }
                                OutlinedTextField(
                                    value = paidText,
                                    onValueChange = { txt ->
                                        if (!isViewMode) {
                                            paidText = txt
                                            receivedChecked = (txt.toDoubleOrNull() ?: 0.0) > 0.0
                                        }
                                    },
                                    readOnly = isViewMode,
                                    singleLine = true,
                                    leadingIcon = { Text("₹", color = TextMuted, fontSize = 13.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(140.dp)
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Balance Due", fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = SuccessGreen)
                                Text("₹ %.2f".format(balDue), fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp, color = SuccessGreen)
                            }
                        }
                    }
                }
            }

            // 5. Payment Type, No. of copies, State of Supply, Transportation Details
            item {
                Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Payment Type Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Payment Type", fontSize = 13.5.sp, color = TextMuted)
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { payModeExpanded = true }.padding(vertical = 4.dp)
                                ) {
                                    Icon(
                                        when (payMode) {
                                            "Bank / UPI" -> Icons.Default.AccountBalance
                                            "Cheque" -> Icons.Default.CreditCard
                                            else -> Icons.Default.Payments
                                        },
                                        null,
                                        tint = SuccessGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(payMode, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark)
                                    if (!isViewMode) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                }
                                DropdownMenu(expanded = payModeExpanded, onDismissRequest = { payModeExpanded = false }) {
                                    listOf("Cash", "Bank / UPI", "Cheque").forEach { m ->
                                        DropdownMenuItem(text = { Text(m) }, onClick = { payMode = m; payModeExpanded = false })
                                    }
                                }
                            }
                        }

                        if (payMode == "Bank / UPI" && banks.isNotEmpty()) {
                            ExposedDropdownMenuBox(
                                expanded = !isViewMode && bankExpanded,
                                onExpandedChange = { if (!isViewMode) bankExpanded = !bankExpanded }
                            ) {
                                OutlinedTextField(
                                    value = selectedBank?.name ?: "Select Bank",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Deposit / Paid Bank Account") },
                                    trailingIcon = { if (!isViewMode) ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = !isViewMode && bankExpanded, onDismissRequest = { bankExpanded = false }) {
                                    banks.forEach { b ->
                                        DropdownMenuItem(text = { Text(b.name) }, onClick = { selectedBank = b; bankExpanded = false })
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color(0xFFF1F5F9))

                        // No. of copies Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("No. of copies", fontSize = 13.5.sp, color = TextMuted)
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { copiesExpanded = true }.padding(vertical = 4.dp)
                                ) {
                                    Text(copies, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!isViewMode) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                }
                                DropdownMenu(expanded = copiesExpanded, onDismissRequest = { copiesExpanded = false }) {
                                    COPY_OPTIONS.forEach { cp ->
                                        DropdownMenuItem(text = { Text(cp) }, onClick = { copies = cp; copiesExpanded = false })
                                    }
                                }
                            }
                        }

                        // State of Supply Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("State of Supply", fontSize = 13.5.sp, color = TextMuted)
                                Text(if (isInterState) "IGST Applied" else "CGST + SGST Applied", fontSize = 10.sp, color = BrandBlue)
                            }
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { stateExpanded = true }.padding(vertical = 4.dp)
                                ) {
                                    Text(
                                        stateOfSupply.substringAfter("-", stateOfSupply).ifBlank { "Select State" },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextDark
                                    )
                                    if (!isViewMode) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                }
                                DropdownMenu(expanded = stateExpanded, onDismissRequest = { stateExpanded = false }) {
                                    INDIAN_GST_STATES.forEach { st ->
                                        DropdownMenuItem(text = { Text(st) }, onClick = { stateOfSupply = st; stateExpanded = false })
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color(0xFFF1F5F9))

                        // Transportation Details clickable button (opens exact modal sheet!)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isViewMode) { showTransportSheet = true }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Transportation Details", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            val tSummary = formatTransportDetails(transportDetails)
                            if (tSummary.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(tSummary, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 6. Optional Due Date & Note
            item {
                Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dueDate,
                            onValueChange = { if (!isViewMode) dueDate = it },
                            readOnly = isViewMode,
                            label = { Text("Due Date (Optional)") },
                            singleLine = true,
                            trailingIcon = {
                                if (!isViewMode) {
                                    IconButton(onClick = { showAndroidDatePicker(context, dueDate.ifBlank { today }) { picked -> dueDate = picked } }) {
                                        Icon(Icons.Default.CalendarToday, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = userNote,
                            onValueChange = { if (!isViewMode) userNote = it },
                            readOnly = isViewMode,
                            label = { Text("Note / Terms (Optional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (showTransportSheet) {
        TransportationDetailsSheet(
            initial = transportDetails,
            onDismiss = { showTransportSheet = false },
            onSave = { upd ->
                transportDetails = upd
                showTransportSheet = false
            }
        )
    }

    if (showQuickPartyDialog) {
        AddEditPartyDialog(
            firmId = firm.id,
            existing = null,
            onDismiss = { showQuickPartyDialog = false },
            onSave = { newParty ->
                onQuickAddParty(newParty)
                selectedParty = newParty
                if (newParty.state.isNotBlank()) stateOfSupply = newParty.state
                showQuickPartyDialog = false
            }
        )
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Bill & PDF Settings", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Default Rate Type", fontSize = 12.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isWholesaleRate, onClick = { isWholesaleRate = true }, label = { Text("Wholesale") })
                        FilterChip(selected = !isWholesaleRate, onClick = { isWholesaleRate = false }, label = { Text("Retail") })
                    }
                    Text("A4 Invoice PDF Template", fontSize = 12.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Classic", "Tally", "Compact").forEach { tpl ->
                            FilterChip(selected = pdfTemplate == tpl, onClick = { pdfTemplate = tpl }, label = { Text(tpl) })
                        }
                    }
                    FilterChip(
                        selected = includeBankSign,
                        onClick = { includeBankSign = !includeBankSign },
                        label = { Text(if (includeBankSign) "PDF: Bank & Sign ON" else "PDF: Clean (No Bank/Sign)") }
                    )
                    FilterChip(
                        selected = fitSinglePage,
                        onClick = { fitSinglePage = !fitSinglePage },
                        label = { Text(if (fitSinglePage) "PDF: Fit 1 A4 Page (Auto)" else "PDF: Multi-Page Normal") }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showSettingsDialog = false }) { Text("Done") } }
        )
    }

    if (confirmDelete && editingTxn != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete & Rollback?", fontWeight = FontWeight.Bold) },
            text = { Text("${editingTxn.type} #${editingTxn.no} ko delete karne par party balance aur stock reverse ho jayega.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        confirmDelete = false
                        onDeleteTxn?.invoke(editingTxn)
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}
