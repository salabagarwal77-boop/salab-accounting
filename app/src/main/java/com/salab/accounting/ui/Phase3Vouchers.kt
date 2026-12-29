package com.salab.accounting.ui

import android.app.DatePickerDialog
import com.salab.accounting.data.GodownEntity
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.onFocusChanged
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
    val mfgDate: String = "",
    val variantQtys: Map<String, Double>? = null,
    val freeQty: Double = 0.0,
    val countVal: String = "",
    val freeVariantName: String? = null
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
    val billDiscAmt: Double = 0.0,
    val billingName: String = "",
    val poNumber: String = "",
    val poDate: String = "",
    val txnTime: String = "",
    val reverseCharge: Boolean = false,
    val addField1: String = "",
    val addField2: String = "",
    val extraChargeLabel: String = "",
    val paymentDiscount: Double = 0.0,
    val billTaxPct: Double = 0.0,
    val tcsPct: Double = 0.0,
    val tcsAmt: Double = 0.0,
    val tdsPct: Double = 0.0,
    val tdsAmt: Double = 0.0,
    val godownName: String = "",
    val splitCashAmt: Double = 0.0,
    val splitBankAmt: Double = 0.0,
    val splitBankName: String = ""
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
    "35-Andaman & Nicobar", "36-Telangana", "37-Andhra Pradesh", "38-Ladakh",
    "96-Foreign Country", "97-Other Territory"
)

val INVOICE_VOUCHER_TYPES = setOf(
    "Sale", "Purchase", "Sale Return", "Purchase Return",
    "Delivery Challan", "Quotation", "Proforma Invoice", "Sale Order", "Purchase Order"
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
    if (meta.copies.isNotBlank()) tags.add("[COPIES:${meta.copies.trim()}]")
    if (meta.billDiscPct > 0.0 || meta.billDiscAmt > 0.0) {
        tags.add("[BDISC:%.2f:%.2f]".format(Locale.US, meta.billDiscPct, meta.billDiscAmt))
    }
    if (meta.billingName.isNotBlank()) tags.add("[BNAME:${meta.billingName.trim().replace("]", "")}]")
    if (meta.poNumber.isNotBlank()) tags.add("[PONO:${meta.poNumber.trim().replace("]", "")}]")
    if (meta.poDate.isNotBlank()) tags.add("[PODT:${meta.poDate.trim().replace("]", "")}]")
    if (meta.txnTime.isNotBlank()) tags.add("[TIME:${meta.txnTime.trim().replace("]", "")}]")
    if (meta.reverseCharge) tags.add("[RCM:1]")
    if (meta.addField1.isNotBlank()) tags.add("[AF1:${meta.addField1.trim().replace("]", "")}]")
    if (meta.addField2.isNotBlank()) tags.add("[AF2:${meta.addField2.trim().replace("]", "")}]")
    if (meta.extraChargeLabel.isNotBlank()) tags.add("[ECL:${meta.extraChargeLabel.trim().replace("]", "")}]")
    if (meta.paymentDiscount > 0.0) tags.add("[PDISC:%.2f]".format(Locale.US, meta.paymentDiscount))
    if (meta.billTaxPct > 0.0) tags.add("[TXNTX:%.2f]".format(Locale.US, meta.billTaxPct))
    if (meta.tcsPct > 0.0 || meta.tcsAmt > 0.0) tags.add("[TCS:%.2f:%.2f]".format(Locale.US, meta.tcsPct, meta.tcsAmt))
    if (meta.tdsPct > 0.0 || meta.tdsAmt > 0.0) tags.add("[TDS:%.2f:%.2f]".format(Locale.US, meta.tdsPct, meta.tdsAmt))
    if (meta.godownName.isNotBlank()) tags.add("[GDN:${AccountingEngine.b64Enc(meta.godownName.trim())}]")
    if (meta.splitCashAmt > 0.005 || meta.splitBankAmt > 0.005) {
        tags.add(AccountingEngine.encodeSplitPayTag(meta.splitCashAmt, meta.splitBankAmt, meta.splitBankName))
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
        discPct = AccountingEngine.parseFiniteDoubleOrNull(discM.groupValues[1]) ?: 0.0
        discAmt = AccountingEngine.parseFiniteDoubleOrNull(discM.groupValues[2]) ?: 0.0
        text = text.replace(discM.value, "")
    }
    fun popTag(key: String): String {
        val m = Regex("\\[$key:([^\\]]*)]").find(text) ?: return ""
        val v = m.groupValues[1].trim()
        text = text.replace(m.value, "")
        return v
    }
    val bName = popTag("BNAME")
    val poNo = popTag("PONO")
    val poDt = popTag("PODT")
    val tTime = popTag("TIME")
    val rcm = popTag("RCM") == "1"
    val af1 = popTag("AF1")
    val af2 = popTag("AF2")
    val ecl = popTag("ECL")
    val pDisc = AccountingEngine.parseFiniteDoubleOrNull(popTag("PDISC")) ?: 0.0
    val billTx = AccountingEngine.parseFiniteDoubleOrNull(popTag("TXNTX")) ?: 0.0
    val tcsParts = popTag("TCS").split(":")
    val tdsParts = popTag("TDS").split(":")
    val tcsPct = tcsParts.getOrNull(0)?.let { AccountingEngine.parseFiniteDoubleOrNull(it) } ?: 0.0
    val tcsAmt = tcsParts.getOrNull(1)?.let { AccountingEngine.parseFiniteDoubleOrNull(it) } ?: 0.0
    val tdsPct = tdsParts.getOrNull(0)?.let { AccountingEngine.parseFiniteDoubleOrNull(it) } ?: 0.0
    val tdsAmt = tdsParts.getOrNull(1)?.let { AccountingEngine.parseFiniteDoubleOrNull(it) } ?: 0.0
    val gdnName = popTag("GDN").takeIf { it.isNotBlank() }?.let { AccountingEngine.b64Dec(it).trim() }.orEmpty()
    val spRaw = popTag("SPLIT_PAY")
    val spParts = if (spRaw.isNotBlank()) spRaw.split(":") else emptyList()
    val spCash = spParts.getOrNull(0)?.let { AccountingEngine.parseFiniteDoubleOrNull(it) }?.coerceAtLeast(0.0) ?: 0.0
    val spBank = spParts.getOrNull(1)?.let { AccountingEngine.parseFiniteDoubleOrNull(it) }?.coerceAtLeast(0.0) ?: 0.0
    val spBankName = spParts.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { AccountingEngine.b64Dec(it).trim() }.orEmpty()
    return TxnMeta(text.trim(), eway, state, copies, discPct, discAmt, bName, poNo, poDt, tTime, rcm, af1, af2, ecl, pDisc, billTx, tcsPct, tcsAmt, tdsPct, tdsAmt, gdnName, spCash, spBank, spBankName)
}

fun formatDisplayDateSlash(iso: String): String {
    return try {
        val fmt = AppPrefs.cachedDateFormat.ifBlank { "dd/MM/yyyy" }
        val inp = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val out = SimpleDateFormat(fmt, Locale.US)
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

private fun updateDescriptionWithVariantQtys(currentDesc: String, qtyMap: Map<String, Double>): String {
    val active = qtyMap.entries.filter { it.value > 0.0 }
    val sizeLine = if (active.isNotEmpty()) {
        "Sizes: " + active.joinToString(", ") { (sz, q) -> "$sz (${fmtVariantQty(q)})" }
    } else ""
    val otherLines = currentDesc.lines()
        .map { it.trimEnd() }
        .filterNot { it.trimStart().startsWith("Sizes:", ignoreCase = true) }
        .filter { it.isNotBlank() }
    return (listOf(sizeLine).filter { it.isNotBlank() } + otherLines).joinToString("\n")
}

private fun recalculateLineForTaxMode(line: BillLine, isGstIncl: Boolean, itemMrp: Double = 0.0, useMrpTax: Boolean = false): BillLine {
    val gross = AccountingEngine.round2(line.qty * line.rate)
    val discAmt = AccountingEngine.round2(gross * (line.discountPct / 100.0))
    val netBase = AccountingEngine.round2((gross - discAmt).coerceAtLeast(0.0))
    if (useMrpTax && itemMrp > 0.0 && line.gst > 0.0) {
        val mrpBase = itemMrp * line.qty
        val tax = AccountingEngine.round2(mrpBase - (mrpBase / (1.0 + line.gst / 100.0)))
        val taxable = AccountingEngine.round2((netBase - tax).coerceAtLeast(0.0))
        return line.copy(discountAmt = discAmt, taxable = taxable, tax = tax, total = netBase)
    }
    val taxable = AccountingEngine.round2(if (isGstIncl) netBase / (1.0 + line.gst / 100.0) else netBase)
    val tax = AccountingEngine.round2(if (isGstIncl) netBase - taxable else netBase * (line.gst / 100.0))
    return line.copy(discountAmt = discAmt, taxable = taxable, tax = tax, total = AccountingEngine.round2(taxable + tax))
}

private fun safeNum(v: Double): Double = if (v.isFinite()) v else 0.0

private fun fmtCleanNum(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    return if (sv % 1.0 == 0.0) "%.0f".format(Locale.US, sv) else "%.2f".format(Locale.US, sv)
}

private fun fmtQtyNum(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    val dec = AppPrefs.cachedQtyDecimalPlaces.coerceIn(0, 4)
    if (sv % 1.0 == 0.0 || dec == 0) return "%.0f".format(Locale.US, sv)
    return "%.${dec}f".format(Locale.US, sv).trimEnd('0').trimEnd('.')
}

private fun fmtVariantQty(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    if (sv % 1.0 == 0.0) return "%.0f".format(Locale.US, sv)
    return "%.4f".format(Locale.US, sv).trimEnd('0').trimEnd('.')
}

private fun fmtRateUpTo4(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    return if (sv % 1.0 == 0.0) "%.0f".format(Locale.US, sv)
    else "%.4f".format(Locale.US, sv).trimEnd('0').trimEnd('.')
}

fun cleanNumericTyping(oldValue: String, newValue: String): String {
    val oldTrim = oldValue.trim()
    val newTrim = newValue.trim()
    if (oldTrim == "0" || oldTrim == "0.0" || oldTrim == "0.00") {
        if (newTrim.startsWith(oldTrim) && newTrim.length > oldTrim.length) {
            val appended = newTrim.removePrefix(oldTrim)
            if (appended.isNotEmpty() && appended != ".") return appended
        }
        if (newTrim.endsWith(oldTrim) && newTrim.length > oldTrim.length) {
            val prepended = newTrim.removeSuffix(oldTrim)
            if (prepended.isNotEmpty() && prepended != ".") return prepended
        }
    }
    if (newTrim.length >= 2 && newTrim[0] == '0' && newTrim[1].isDigit()) {
        return newTrim.trimStart('0').ifEmpty { "0" }
    }
    return newValue
}

// ---------- REUSABLE SEARCHABLE PARTY PICKER DIALOG ----------

@Composable
internal fun PartySearchPickerDialog(
    title: String = "Select Party",
    parties: List<PartyEntity>,
    selectedPartyId: Long?,
    onSelect: (PartyEntity) -> Unit,
    onDismiss: () -> Unit,
    onQuickAddParty: (() -> Unit)? = null
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(parties, query) {
        val q = query.trim()
        if (q.isEmpty()) parties.sortedBy { it.name.lowercase(Locale.US) }
        else parties.filter { p ->
            p.name.contains(q, ignoreCase = true) ||
                p.phone.contains(q, ignoreCase = true) ||
                p.gstin.contains(q, ignoreCase = true) ||
                p.groupName.contains(q, ignoreCase = true)
        }.sortedBy { it.name.lowercase(Locale.US) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                Text("${filtered.size}/${parties.size}", fontSize = 11.5.sp, color = TextMuted)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search name, phone, GSTIN...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (parties.isEmpty()) "Abhi koi party add nahi hai." else "No party matched \"$query\"",
                            fontSize = 12.5.sp,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { p ->
                            val isSel = p.id == selectedPartyId
                            val sub = listOf(p.phone, p.groupName.takeIf { it != "General" }.orEmpty(), p.state.substringAfter("-", p.state))
                                .filter { it.isNotBlank() }
                                .joinToString(" • ")
                            Surface(
                                color = if (isSel) BrandBlueLight else BgLight,
                                shape = RoundedCornerShape(10.dp),
                                border = if (isSel) BorderStroke(1.2.dp, BrandBlue) else null,
                                modifier = Modifier.fillMaxWidth().clickable { onSelect(p) }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            p.name.uppercase(Locale.US),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSel) BrandBlue else TextDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (sub.isNotBlank()) {
                                            Text(sub, fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "₹${fmtCleanNum(kotlin.math.abs(p.bal))}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (p.bal >= 0.0) SuccessGreen else WarningOrange,
                                            maxLines = 1
                                        )
                                        Text(
                                            if (p.bal >= 0.0) "To Get" else "To Give",
                                            fontSize = 9.5.sp,
                                            color = TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (onQuickAddParty != null) {
                TextButton(onClick = onQuickAddParty) {
                    Text("+ New Party", fontWeight = FontWeight.Bold, color = BrandBlue)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

// ---------- PAYMENT ENTRY DIALOG ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentEntryDialog(
    firmId: Long,
    type: String,
    parties: List<PartyEntity>,
    banks: List<BankEntity> = emptyList(),
    txns: List<TxnEntity> = emptyList(),
    initialParty: PartyEntity? = null,
    nextVoucherNo: String = "",
    onDismiss: () -> Unit,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?) -> Unit
) {
    val context = LocalContext.current
    val txnSettings = remember { AppPrefs.getTransactionSettings(context) }
    val firmPrefixes = remember(firmId) { AppPrefs.getFirmPrefixes(context, firmId) }
    val isNonPartyType = type == "Expense" || type == "Other Income"
    val isPartyPayment = type == "Payment-In" || type == "Payment-Out"
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    val defaultVoucherNo = remember(firmId, type) {
        if (isPartyPayment) {
            val rawNum = nextVoucherNo.trim().ifBlank { AccountingEngine.nextVoucherNumber(txns, type, 1) }
            val pfx = firmPrefixes.prefixFor(type).trim()
            if (pfx.isNotBlank()) "$pfx$rawNum" else rawNum
        } else ""
    }

    var selectedParty by remember(initialParty?.id) { mutableStateOf(initialParty ?: parties.firstOrNull()) }
    var showPartyPicker by remember { mutableStateOf(false) }
    var voucherNo by remember(firmId, type) { mutableStateOf(defaultVoucherNo) }
    var payDate by remember(firmId, type) { mutableStateOf(today) }
    var amountText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Cash") }
    var selectedBank by remember { mutableStateOf(banks.firstOrNull()) }
    var bankInitDone by remember { mutableStateOf(banks.isNotEmpty()) }
    LaunchedEffect(banks) {
        val cur = selectedBank
        if (cur != null) {
            selectedBank = banks.find { it.id == cur.id }
        } else if (!bankInitDone && banks.isNotEmpty()) {
            selectedBank = banks.firstOrNull()
            bankInitDone = true
        }
    }
    var bankExpanded by remember { mutableStateOf(false) }
    var splitCashText by remember { mutableStateOf("") }
    var splitBankText by remember { mutableStateOf("") }
    var splitTargetTotal by remember { mutableStateOf(0.0) }
    var note by remember { mutableStateOf("") }
    var payDiscText by remember { mutableStateOf("") }

    val splitCashVal = if (mode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitCashText) ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val splitBankVal = if (mode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitBankText) ?: 0.0).coerceAtLeast(0.0)) else 0.0

    val selectedBillAllocs = remember(selectedParty?.id, type) { mutableStateMapOf<Long, Double>() }
    val selectedBillAmtTexts = remember(selectedParty?.id, type) { mutableStateMapOf<Long, String>() }

    val pendingBillsForParty = remember(selectedParty?.id, type, txns, payDate, today) {
        val p = selectedParty
        if (p != null && isPartyPayment) {
            AccountingEngine.computePendingBills(p.id, type == "Payment-In", txns, payDate.ifBlank { today })
        } else emptyList()
    }
    val billsListScroll = rememberScrollState()

    fun syncAmountFromSelectedBills() {
        val sumSel = AccountingEngine.round2(selectedBillAllocs.values.sum())
        if (mode == "Split") {
            splitTargetTotal = sumSel
            if (sumSel <= 0.0) {
                splitCashText = ""
                splitBankText = ""
                amountText = ""
            } else if (splitBankText.isBlank()) {
                splitCashText = fmtCleanNum(sumSel)
                amountText = fmtCleanNum(sumSel)
            } else {
                val curSplitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                amountText = if (curSplitSum > 0.0) fmtCleanNum(curSplitSum) else ""
            }
        } else {
            amountText = if (sumSel > 0.0) fmtCleanNum(sumSel) else ""
        }
    }

    fun togglePendingBill(pb: AccountingEngine.PendingBillRow, select: Boolean) {
        if (select) {
            selectedBillAllocs[pb.txn.id] = pb.remainingDue
            selectedBillAmtTexts[pb.txn.id] = fmtCleanNum(pb.remainingDue)
        } else {
            selectedBillAllocs.remove(pb.txn.id)
            selectedBillAmtTexts.remove(pb.txn.id)
        }
        syncAmountFromSelectedBills()
    }

    fun updatePartialBillAmount(pb: AccountingEngine.PendingBillRow, rawInput: String) {
        val cleaned = rawInput.filter { it.isDigit() || it == '.' }
        if (cleaned.count { it == '.' } > 1) return
        selectedBillAmtTexts[pb.txn.id] = cleaned
        val parsed = AccountingEngine.parseFiniteDoubleOrNull(cleaned)
        if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
            selectedBillAllocs[pb.txn.id] = 0.0
        } else {
            selectedBillAllocs[pb.txn.id] = AccountingEngine.round2(parsed.coerceAtMost(pb.remainingDue))
        }
        syncAmountFromSelectedBills()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(type, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Voucher No. & Date Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = voucherNo,
                        onValueChange = { voucherNo = it },
                        label = { Text(if (isPartyPayment) "Voucher No." else "Ref / No.") },
                        singleLine = true,
                        modifier = Modifier.weight(0.95f)
                    )
                    Box(modifier = Modifier.weight(1.15f)) {
                        OutlinedTextField(
                            value = formatDisplayDateSlash(payDate),
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Date *") },
                            trailingIcon = {
                                Icon(Icons.Default.CalendarToday, contentDescription = "Pick Date", tint = BrandBlue, modifier = Modifier.size(18.dp))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showAndroidDatePicker(context, payDate.ifBlank { today }) { picked -> payDate = picked } }
                        )
                    }
                }

                if (!isNonPartyType) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = selectedParty?.name?.uppercase(Locale.US) ?: "Select Party",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Party *") },
                            supportingText = selectedParty?.let { p ->
                                {
                                    Text(
                                        "Bal: ₹${fmtCleanNum(kotlin.math.abs(p.bal))} (${if (p.bal >= 0.0) "To Get" else "To Give"})",
                                        fontSize = 11.sp,
                                        color = if (p.bal >= 0.0) SuccessGreen else WarningOrange,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            },
                            trailingIcon = {
                                Icon(Icons.Default.Search, contentDescription = "Search Party", tint = BrandBlue, modifier = Modifier.size(19.dp))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showPartyPicker = true }
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { raw ->
                        if (mode != "Split") {
                            amountText = cleanNumericTyping(amountText, raw)
                        }
                    },
                    readOnly = mode == "Split",
                    label = { Text(if (mode == "Split") "Total Amount (₹ Auto: Cash + Bank)" else "Amount (₹) *") },
                    placeholder = { Text("0") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isPartyPayment) {
                    OutlinedTextField(
                        value = payDiscText,
                        onValueChange = { payDiscText = cleanNumericTyping(payDiscText, it) },
                        label = { Text("Discount (₹ Optional)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    val curAmtPrev = (AccountingEngine.parseFiniteDoubleOrNull(amountText) ?: 0.0).coerceAtLeast(0.0)
                    val curDiscPrev = (AccountingEngine.parseFiniteDoubleOrNull(payDiscText) ?: 0.0).coerceAtLeast(0.0)
                    if (curDiscPrev > 0.0) {
                        Text(
                            "Total Settled: ₹${fmtCleanNum(curAmtPrev + curDiscPrev)} (Paid ₹${fmtCleanNum(curAmtPrev)} + Disc ₹${fmtCleanNum(curDiscPrev)})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SuccessGreen
                        )
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Cash", "Bank / UPI", "Split", "Cheque").forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = {
                                if (m == "Split" && mode != "Split") {
                                    val curAmt = AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(amountText) ?: 0.0).coerceAtLeast(0.0))
                                    val billSum = AccountingEngine.round2(selectedBillAllocs.values.sum())
                                    splitTargetTotal = if (billSum > 0.0) billSum else curAmt
                                    if (splitCashText.isBlank() && splitBankText.isBlank() && curAmt > 0.0) {
                                        if (mode == "Bank / UPI") splitBankText = fmtCleanNum(curAmt)
                                        else splitCashText = fmtCleanNum(curAmt)
                                    }
                                    val nextSum = AccountingEngine.round2(
                                        (AccountingEngine.parseFiniteDoubleOrNull(splitCashText) ?: 0.0).coerceAtLeast(0.0) +
                                            (AccountingEngine.parseFiniteDoubleOrNull(splitBankText) ?: 0.0).coerceAtLeast(0.0)
                                    )
                                    amountText = if (nextSum > 0.0) fmtCleanNum(nextSum) else ""
                                } else if (m != "Split" && mode == "Split") {
                                    val curSplitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                                    amountText = if (curSplitSum > 0.0) fmtCleanNum(curSplitSum) else if (splitTargetTotal > 0.0) fmtCleanNum(splitTargetTotal) else ""
                                }
                                mode = m
                            },
                            label = { Text(m, fontSize = 11.sp) }
                        )
                    }
                }
                if (mode == "Split") {
                    val splitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                    val targetAmt = if (selectedBillAllocs.isNotEmpty()) AccountingEngine.round2(selectedBillAllocs.values.sum()) else splitTargetTotal
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Split (Cash + Bank/UPI)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                if (targetAmt > 0.005) {
                                    Text(
                                        "Fill Rest in Bank",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SuccessGreen,
                                        modifier = Modifier.clickable {
                                            val rem = AccountingEngine.round2((targetAmt - splitCashVal).coerceAtLeast(0.0))
                                            splitBankText = if (rem > 0.0) fmtCleanNum(rem) else ""
                                            val tot = AccountingEngine.round2(splitCashVal + rem)
                                            amountText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                        }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = splitCashText,
                                    onValueChange = { raw ->
                                        val clean = cleanNumericTyping(splitCashText, raw)
                                        splitCashText = clean
                                        val tot = AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceAtLeast(0.0) + splitBankVal)
                                        amountText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                    },
                                    singleLine = true,
                                    label = { Text("Cash (₹)") },
                                    placeholder = { Text("0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = splitBankText,
                                    onValueChange = { raw ->
                                        val clean = cleanNumericTyping(splitBankText, raw)
                                        splitBankText = clean
                                        val tot = AccountingEngine.round2(splitCashVal + (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceAtLeast(0.0))
                                        amountText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                    },
                                    singleLine = true,
                                    label = { Text("Bank / UPI (₹)") },
                                    placeholder = { Text("0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                "Total Paid: ₹%.2f (Cash ₹%.2f + Bank ₹%.2f)".format(Locale.US, splitSum, splitCashVal, splitBankVal),
                                fontSize = 10.8.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextMuted
                            )
                            if (targetAmt > 0.005 && kotlin.math.abs(splitSum - targetAmt) > 0.005) {
                                val diff = AccountingEngine.round2(targetAmt - splitSum)
                                Text(
                                    if (diff > 0.0) "Target: ₹${fmtCleanNum(targetAmt)} • Remaining: ₹${fmtCleanNum(diff)}"
                                    else "Target: ₹${fmtCleanNum(targetAmt)} • Extra: ₹${fmtCleanNum(-diff)}",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (diff > 0.0) WarningOrange else BrandBlue
                                )
                            }
                        }
                    }
                }
                if ((mode == "Bank / UPI" || mode == "Split") && banks.isNotEmpty()) {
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
                } else if (mode == "Bank / UPI" || (mode == "Split" && splitBankVal > 0.005)) {
                    Text(
                        "Abhi koi Bank Account add nahi hai — Drawer → Bank Accounts me Bank add karein ya Cash chunein.",
                        fontSize = 11.sp,
                        color = SaleRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (pendingBillsForParty.isNotEmpty()) {
                    val allSelected = pendingBillsForParty.all { selectedBillAllocs.containsKey(it.txn.id) }
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Settle Pending Bills (${pendingBillsForParty.size})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandBlue,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (allSelected) "Clear" else "Select All",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (allSelected) SaleRed else BrandBlue,
                                    modifier = Modifier
                                        .clickable {
                                            if (allSelected) {
                                                selectedBillAllocs.clear()
                                                selectedBillAmtTexts.clear()
                                                splitTargetTotal = 0.0
                                                splitCashText = ""
                                                splitBankText = ""
                                                amountText = ""
                                            } else {
                                                selectedBillAllocs.clear()
                                                selectedBillAmtTexts.clear()
                                                pendingBillsForParty.forEach { pb ->
                                                    selectedBillAllocs[pb.txn.id] = pb.remainingDue
                                                    selectedBillAmtTexts[pb.txn.id] = fmtCleanNum(pb.remainingDue)
                                                }
                                                syncAmountFromSelectedBills()
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            if (selectedBillAllocs.isNotEmpty()) {
                                val selSum = AccountingEngine.round2(selectedBillAllocs.values.sum())
                                Text(
                                    "Selected ${selectedBillAllocs.size}/${pendingBillsForParty.size} • ₹${fmtCleanNum(selSum)}",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(billsListScroll),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                pendingBillsForParty.forEach { pb ->
                                    val isChecked = selectedBillAllocs.containsKey(pb.txn.id)
                                    val partialStr = selectedBillAmtTexts[pb.txn.id] ?: fmtCleanNum(pb.remainingDue)
                                    val typedNum = AccountingEngine.parseFiniteDoubleOrNull(partialStr) ?: 0.0
                                    val isOverDue = isChecked && typedNum > pb.remainingDue + 0.005
                                    val isPartial = isChecked && (selectedBillAllocs[pb.txn.id] ?: 0.0) + 0.005 < pb.remainingDue
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(if (isChecked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 2.dp, vertical = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { togglePendingBill(pb, !isChecked) }
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Checkbox(
                                                    checked = isChecked,
                                                    onCheckedChange = { chk -> togglePendingBill(pb, chk) },
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    "${pb.txn.no.ifBlank { "Bill" }} • ${pb.txn.date} (${pb.ageDays}d)",
                                                    fontSize = 11.sp,
                                                    color = TextDark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "₹${fmtCleanNum(pb.remainingDue)}",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (pb.ageDays > 60) SaleRed else TextDark,
                                                maxLines = 1
                                            )
                                        }
                                        if (isChecked) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 2.dp, bottom = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("Settle ₹", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                                    Surface(
                                                        color = CardWhite,
                                                        shape = RoundedCornerShape(5.dp),
                                                        border = BorderStroke(1.dp, if (isOverDue) WarningOrange else BrandBlue.copy(alpha = 0.6f)),
                                                        modifier = Modifier.width(88.dp).height(28.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 6.dp)) {
                                                            androidx.compose.foundation.text.BasicTextField(
                                                                value = partialStr,
                                                                onValueChange = { txt -> updatePartialBillAmount(pb, txt) },
                                                                singleLine = true,
                                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                                textStyle = androidx.compose.ui.text.TextStyle(
                                                                    color = TextDark,
                                                                    fontSize = 11.5.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                ),
                                                                decorationBox = { inner ->
                                                                    if (partialStr.isEmpty()) Text("0", color = TextMuted, fontSize = 11.sp)
                                                                    inner()
                                                                },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                }
                                                if (isOverDue) {
                                                    Text("Max ₹${fmtCleanNum(pb.remainingDue)}", fontSize = 9.5.sp, color = WarningOrange, fontWeight = FontWeight.Bold)
                                                } else if (isPartial) {
                                                    Text(
                                                        "Full",
                                                        fontSize = 10.sp,
                                                        color = BrandBlue,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.clickable {
                                                            selectedBillAllocs[pb.txn.id] = pb.remainingDue
                                                            selectedBillAmtTexts[pb.txn.id] = fmtCleanNum(pb.remainingDue)
                                                            syncAmountFromSelectedBills()
                                                        }.padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (pendingBillsForParty.size > 4) {
                                Text(
                                    "Scroll inside list to view all ${pendingBillsForParty.size} pending bills",
                                    fontSize = 9.5.sp,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(when (type) { "Expense" -> "Expense Category / Note"; "Other Income" -> "Income Source / Note"; else -> "Remarks / Ref No." }) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = if (mode == "Split") AccountingEngine.round2(splitCashVal + splitBankVal) else (AccountingEngine.parseFiniteDoubleOrNull(amountText) ?: 0.0)
                    val pDisc = if (isPartyPayment) (AccountingEngine.parseFiniteDoubleOrNull(payDiscText) ?: 0.0).coerceAtLeast(0.0) else 0.0
                    if (!isNonPartyType && selectedParty == null) {
                        Toast.makeText(context, "Party select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (amt < 0.0 || pDisc < 0.0) {
                        Toast.makeText(context, "Amount / Discount negative nahi ho sakta", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (isPartyPayment && amt <= 0.0 && pDisc <= 0.0) {
                        Toast.makeText(context, "Amount ya Discount 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    } else if (!isPartyPayment && amt <= 0.0) {
                        Toast.makeText(context, "Amount 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (mode == "Bank / UPI" && amt > 0.005 && selectedBank == null) {
                        Toast.makeText(context, "Bank / UPI ke liye pehle Bank Account add/select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (mode == "Split" && splitBankVal > 0.005 && selectedBank == null) {
                        Toast.makeText(context, "Split Bank/UPI amount ke liye pehle Bank Account add/select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val effPayMode = if (mode == "Split" && amt <= 0.005 && isPartyPayment && pDisc > 0.0) "Cash" else mode
                    val effSplitCash = if (effPayMode == "Split" && amt > 0.005) splitCashVal else 0.0
                    val effSplitBank = if (effPayMode == "Split" && amt > 0.005) splitBankVal else 0.0
                    val effSplitBankName = if (effPayMode == "Split" && effSplitBank > 0.005) (selectedBank?.name ?: "") else ""
                    val finalDate = payDate.trim().ifBlank { today }
                    val p = selectedParty
                    val updatedParty = if (p != null && !isNonPartyType) {
                        val delta = if (type == "Payment-In") -(amt + pDisc) else (amt + pDisc)
                        p.copy(bal = p.bal + delta, lastDate = finalDate)
                    } else null
                    val basePayNote = if (pDisc > 0.0 || effSplitCash > 0.005 || effSplitBank > 0.005) {
                        encodeTxnNote(
                            TxnMeta(
                                userNote = note.trim(),
                                paymentDiscount = pDisc,
                                splitCashAmt = effSplitCash,
                                splitBankAmt = effSplitBank,
                                splitBankName = effSplitBankName
                            )
                        )
                    } else note.trim()
                    val allocTag = if (!isNonPartyType && selectedBillAllocs.isNotEmpty()) {
                        var budget = AccountingEngine.round2(amt + pDisc)
                        val finalAlloc = linkedMapOf<Long, Double>()
                        pendingBillsForParty.forEach { pb ->
                            val requested = (selectedBillAllocs[pb.txn.id] ?: 0.0).coerceIn(0.0, pb.remainingDue)
                            if (requested > 0.005 && budget > 0.005) {
                                val take = AccountingEngine.round2(minOf(requested, budget))
                                finalAlloc[pb.txn.id] = take
                                budget = AccountingEngine.round2(budget - take)
                            }
                        }
                        AccountingEngine.encodeBillAllocTag(finalAlloc)
                    } else ""
                    val encodedPayNote = listOf(basePayNote, allocTag).filter { it.isNotBlank() }.joinToString(" ")
                    onSave(
                        TxnEntity(
                            id = AccountingEngine.nextId(),
                            firmId = firmId,
                            type = type,
                            no = voucherNo.trim(),
                            date = finalDate,
                            partyId = if (isNonPartyType) 0L else (p?.id ?: 0L),
                            partyName = if (isNonPartyType) note.ifBlank { type } else (p?.name ?: ""),
                            total = amt,
                            paidAmt = amt,
                            balDue = 0.0,
                            payMode = effPayMode,
                            note = encodedPayNote,
                            bankName = when {
                                effPayMode == "Bank / UPI" -> selectedBank?.name ?: ""
                                effPayMode == "Split" && effSplitBank > 0.005 -> effSplitBankName
                                else -> ""
                            }
                        ),
                        updatedParty
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showPartyPicker) {
        PartySearchPickerDialog(
            title = if (type == "Payment-Out") "Select Supplier / Party" else "Select Customer / Party",
            parties = parties,
            selectedPartyId = selectedParty?.id,
            onSelect = { picked ->
                if (picked.id != selectedParty?.id) {
                    selectedParty = picked
                    amountText = ""
                    payDiscText = ""
                    splitCashText = ""
                    splitBankText = ""
                    splitTargetTotal = 0.0
                }
                showPartyPicker = false
            },
            onDismiss = { showPartyPicker = false }
        )
    }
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
    val txnSettings = remember { AppPrefs.getTransactionSettings(context) }
    val taxCfg = remember { AppPrefs.getTaxGstSettings(context) }
    val itemCfg = remember { AppPrefs.getItemSettings(context) }
    val gstActive = taxCfg.gstEnabled && !taxCfg.compositeScheme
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
        mutableStateOf(existingLine?.let { fmtVariantQty(it.qty) } ?: "1")
    }
    var unit by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.unit?.ifBlank { "Pcs" } ?: "Dzn")
    }
    var unitExpanded by remember { mutableStateOf(false) }

    var rateText by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.let { fmtRateUpTo4(it.rate) } ?: "")
    }
    var totalAmountText by remember(existingLine, formKey) {
        mutableStateOf(existingLine?.let { fmtCleanNum(it.total) } ?: "")
    }
    var totalIsFocused by remember(formKey) { mutableStateOf(false) }
    var totalAdjustMsg by remember(formKey) { mutableStateOf("") }
    var withTax by remember(existingLine, formKey) { mutableStateOf(isGstInclDefault) }
    var taxModeExpanded by remember { mutableStateOf(false) }

    var gstText by remember(existingLine, formKey) {
        mutableStateOf(if (!gstActive) "0" else existingLine?.let { fmtCleanNum(it.gst) } ?: "5")
    }
    var hsnText by remember(existingLine, formKey) { mutableStateOf(existingLine?.hsn ?: "") }
    var discPctText by remember(existingLine, formKey) {
        mutableStateOf(if ((existingLine?.discountPct ?: 0.0) > 0.0) existingLine?.discountPct?.let { fmtCleanNum(it) } ?: "" else "")
    }
    var description by remember(existingLine, formKey) { mutableStateOf(existingLine?.description ?: "") }
    var batchNo by remember(existingLine, formKey) { mutableStateOf(existingLine?.batchNo ?: "") }
    var mfgDate by remember(existingLine, formKey) { mutableStateOf(existingLine?.mfgDate ?: "") }
    var freeQtyText by remember(existingLine, formKey) { mutableStateOf(if ((existingLine?.freeQty ?: 0.0) > 0.0) existingLine?.freeQty?.let { fmtCleanNum(it) } ?: "" else "") }
    var freeVariantName by remember(existingLine, formKey) { mutableStateOf(existingLine?.freeVariantName?.trim().orEmpty()) }
    var countText by remember(existingLine, formKey) { mutableStateOf(existingLine?.countVal ?: "") }

    var customSizeInput by remember { mutableStateOf("") }
    var showAddSizeField by remember { mutableStateOf(false) }
    var showExtraTaxFields by remember { mutableStateOf(true) }

    val variantQtyMap = remember(existingLine, formKey) {
        mutableStateMapOf<String, Double>().apply {
            if (existingLine != null) {
                val savedMap = existingLine.variantQtys
                if (!savedMap.isNullOrEmpty()) {
                    savedMap.forEach { (k, v) -> if (v > 0.0) put(k, v) }
                } else if (existingLine.variantName.isNotBlank()) {
                    put(existingLine.variantName, existingLine.qty.coerceAtLeast(0.0))
                }
            }
        }
    }
    val variantQtyTextMap = remember(existingLine, formKey) {
        mutableStateMapOf<String, String>().apply {
            if (existingLine != null) {
                val savedMap = existingLine.variantQtys
                if (!savedMap.isNullOrEmpty()) {
                    savedMap.forEach { (k, v) -> if (v > 0.0) put(k, fmtVariantQty(v)) }
                } else if (existingLine.variantName.isNotBlank() && existingLine.qty > 0.0) {
                    put(existingLine.variantName, fmtVariantQty(existingLine.qty))
                }
            }
        }
    }
    val customSizeNames = remember(existingLine, formKey) {
        mutableStateListOf<String>().apply {
            existingLine?.variantQtys?.keys?.forEach { k -> if (k.isNotBlank()) add(k) }
            if (isEmpty() && existingLine != null && existingLine.variantName.isNotBlank()) {
                add(existingLine.variantName)
            }
        }
    }

    val itemVariants = remember(matchedItem?.id) {
        matchedItem?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    val allSizeOptions = remember(itemVariants, customSizeNames.toList()) {
        val names = itemVariants.map { it.name }.toMutableList()
        customSizeNames.forEach { sz ->
            if (names.none { it.equals(sz, ignoreCase = true) }) names.add(sz)
        }
        names
    }
    val hasVariantQtyMode = itemVariants.isNotEmpty() || variantQtyMap.any { it.value > 0.0 }
    val totalVariantQty = variantQtyMap.entries.filter { it.value > 0.0 }.sumOf { it.value }

    fun findLastPartyRate(itemId: Long): Double? {
        if (!itemCfg.partyWiseItemRate) return null
        val pid = selectedParty?.id ?: return null
        txns.filter { it.partyId == pid && it.type == type }.forEach { t ->
            val ls: List<BillLine> = AccountingEngine.safeParseBillLines(t.itemsJson)
            val match = ls.find { it.itemId == itemId }
            if (match != null && match.rate > 0) return match.rate
        }
        return null
    }

    fun defaultRateFor(it: ItemEntity): Double {
        val lastRate = findLastPartyRate(it.id)
        if (lastRate != null) return lastRate
        return if (type.startsWith("Sale") || type == "Delivery Challan" || type == "Quotation" || type == "Proforma Invoice" || type == "Sale Order") {
            if (itemCfg.wholesalePriceEnabled && isWholesaleDefault && it.wholeRate > 0) it.wholeRate else it.saleRate
        } else {
            it.purchRate
        }
    }

    val unitChoices = remember(matchedItem?.id) {
        val list = mutableListOf<String>()
        matchedItem?.let { m ->
            if (!m.unit.isNullOrBlank()) list.add(m.unit)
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
    val last5SalePrices = remember(matchedItem?.id, txns.size, txnSettings.showLast5SalePrices) {
        val mid = matchedItem?.id ?: return@remember emptyList<Pair<String, Double>>()
        if (!txnSettings.showLast5SalePrices) return@remember emptyList<Pair<String, Double>>()
        val out = mutableListOf<Pair<String, Double>>()
        txns.filter { it.type == "Sale" }.forEach { t ->
            val ls: List<BillLine> = AccountingEngine.safeParseBillLines(t.itemsJson)
            ls.find { it.itemId == mid && it.rate > 0.0 }?.let { match ->
                if (out.size < 5) out.add(t.date to match.rate)
            }
        }
        out
    }

    val qVal = if (totalVariantQty > 0.0) totalVariantQty else (AccountingEngine.parseFiniteDoubleOrNull(qtyText) ?: 0.0)
    val rVal = (AccountingEngine.parseFiniteDoubleOrNull(rateText) ?: 0.0).coerceAtLeast(0.0)
    val gVal = if (gstActive) (AccountingEngine.parseFiniteDoubleOrNull(gstText) ?: 0.0).coerceIn(0.0, 100.0) else 0.0
    val dPctVal = if (itemCfg.itemWiseDiscount) (AccountingEngine.parseFiniteDoubleOrNull(discPctText) ?: 0.0).coerceIn(0.0, 100.0) else 0.0
    val grossVal = qVal * rVal
    val dAmtVal = grossVal * (dPctVal / 100.0)
    val netBaseVal = (grossVal - dAmtVal).coerceAtLeast(0.0)
    val itemMrp = matchedItem?.let { AppPrefs.getItemMeta(context, it.id).mrp } ?: 0.0
    val mrpTaxBase = if (gstActive && itemCfg.calculateTaxOnMrp && itemMrp > 0.0) itemMrp * qVal else 0.0
    val rawNetBase = AccountingEngine.round2(netBaseVal)
    val taxableVal = when {
        !gstActive -> rawNetBase
        mrpTaxBase > 0.0 -> {
            val mrpTax = AccountingEngine.round2(mrpTaxBase - mrpTaxBase / (1.0 + gVal / 100.0))
            AccountingEngine.round2((rawNetBase - mrpTax).coerceAtLeast(0.0))
        }
        withTax -> AccountingEngine.round2(rawNetBase / (1.0 + gVal / 100.0))
        else -> rawNetBase
    }
    val taxVal = when {
        !gstActive -> 0.0
        mrpTaxBase > 0.0 -> AccountingEngine.round2(mrpTaxBase - mrpTaxBase / (1.0 + gVal / 100.0))
        withTax -> AccountingEngine.round2(rawNetBase - taxableVal)
        else -> AccountingEngine.round2(taxableVal * (gVal / 100.0))
    }
    val lineTotalVal = if (mrpTaxBase > 0.0) rawNetBase else AccountingEngine.round2(taxableVal + taxVal)

    val filteredInventory = remember(itemNameText, items) {
        if (itemNameText.isBlank()) items
        else items.filter {
            it.name.contains(itemNameText, ignoreCase = true) ||
                it.hsn.contains(itemNameText, ignoreCase = true) ||
                it.code.contains(itemNameText, ignoreCase = true)
        }
    }

    fun setVariantQty(sizeName: String, newQty: Double) {
        val clean = newQty.coerceAtLeast(0.0)
        if (clean > 0.0) variantQtyMap[sizeName] = clean else variantQtyMap.remove(sizeName)
        val sumQ = variantQtyMap.values.filter { it > 0.0 }.sum()
        if (sumQ > 0.0) qtyText = fmtVariantQty(sumQ)
        else if (itemVariants.isNotEmpty()) qtyText = "0"
        val orderedMap = linkedMapOf<String, Double>()
        allSizeOptions.forEach { nm ->
            val v = variantQtyMap[nm] ?: 0.0
            if (v > 0.0) orderedMap[nm] = v
        }
        variantQtyMap.forEach { (k, v) -> if (v > 0.0 && !orderedMap.containsKey(k)) orderedMap[k] = v }
        description = updateDescriptionWithVariantQtys(description, orderedMap)
        if (orderedMap.size == 1) {
            val vObj = itemVariants.find { it.name.equals(orderedMap.keys.first(), ignoreCase = true) }
            if (vObj != null) {
                val prefRate = if (isWholesaleDefault && vObj.wholeRate > 0.0) vObj.wholeRate else vObj.rate
                if (prefRate > 0.0) {
                    rateText = fmtRateUpTo4(prefRate)
                    totalAdjustMsg = ""
                }
            }
        }
    }

    val shownTotalText = if (totalIsFocused) totalAmountText else if (qVal > 0.0 && rVal > 0.0) fmtCleanNum(lineTotalVal) else ""

    fun applyReverseRateFromTotal(rawInput: String) {
        totalAmountText = rawInput
        if (rawInput.isBlank()) {
            totalAdjustMsg = ""
            return
        }
        val targetTotal = AccountingEngine.parseFiniteDoubleOrNull(rawInput)
        if (targetTotal == null || !targetTotal.isFinite() || targetTotal < 0.0) {
            totalAdjustMsg = ""
            return
        }
        val discFactor = 1.0 - (dPctVal / 100.0)
        if (qVal <= 0.0) {
            totalAdjustMsg = "Pehle Quantity (> 0) dalein"
            return
        }
        if (discFactor <= 0.0001) {
            totalAdjustMsg = "100% discount par reverse rate calc nahi hoga"
            return
        }
        val taxFactor = if (withTax) 1.0 else (1.0 + gVal / 100.0)
        val denom = qVal * discFactor * taxFactor
        if (!denom.isFinite() || denom <= 0.000001) {
            totalAdjustMsg = ""
            return
        }
        val newRate = targetTotal / denom
        if (!newRate.isFinite() || newRate < 0.0) {
            totalAdjustMsg = ""
            return
        }
        val safeRate = newRate.coerceAtMost(1e12)
        val formattedRate = try {
            fmtRateUpTo4(safeRate)
        } catch (_: Exception) {
            "%.2f".format(Locale.US, safeRate.coerceAtMost(999999999.0))
        }
        rateText = formattedRate
        totalAdjustMsg = "Rate auto-adjusted: ₹$formattedRate / $unit"
    }

    fun buildAndCommit(addAnother: Boolean) {
        val cleanName = itemNameText.trim()
        if (cleanName.isBlank()) {
            Toast.makeText(context, "Item Name enter ya select karein", Toast.LENGTH_SHORT).show()
            return
        }
        val activeVMap = linkedMapOf<String, Double>()
        allSizeOptions.forEach { nm ->
            val v = variantQtyMap[nm] ?: 0.0
            if (v > 0.0) activeVMap[nm] = v
        }
        variantQtyMap.forEach { (k, v) -> if (v > 0.0 && !activeVMap.containsKey(k)) activeVMap[k] = v }

        if (itemVariants.isNotEmpty() && activeVMap.isEmpty()) {
            Toast.makeText(context, "Is item me variants hain — kam se kam 1 variant ki quantity dalein", Toast.LENGTH_SHORT).show()
            return
        }
        val finalQty = if (activeVMap.isNotEmpty()) activeVMap.values.sum() else qVal
        if (finalQty <= 0.0) {
            Toast.makeText(context, "Quantity 0 se zyada honi chahiye", Toast.LENGTH_SHORT).show()
            return
        }
        val rawRateParsed = if (rateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(rateText)
        if (rawRateParsed == null || rawRateParsed < 0.0) {
            Toast.makeText(context, "Valid Rate (≥ 0) dalein", Toast.LENGTH_SHORT).show()
            return
        }
        if (gstActive && gstText.isNotBlank()) {
            val rawGstParsed = AccountingEngine.parseFiniteDoubleOrNull(gstText)
            if (rawGstParsed == null || !AccountingEngine.isValidGstPct(rawGstParsed)) {
                Toast.makeText(context, "GST % 0 se 100 ke beech hona chahiye", Toast.LENGTH_SHORT).show()
                return
            }
        }
        if (itemCfg.itemWiseDiscount && discPctText.isNotBlank()) {
            val rawDiscParsed = AccountingEngine.parseFiniteDoubleOrNull(discPctText)
            if (rawDiscParsed == null || rawDiscParsed !in 0.0..100.0) {
                Toast.makeText(context, "Discount % 0 se 100 ke beech hona chahiye", Toast.LENGTH_SHORT).show()
                return
            }
        }
        val m = matchedItem ?: items.find { it.name.trim().equals(cleanName, true) }
        val useSec = m != null && m.secUnit.isNotBlank() && m.conv > 0.0 && unit.equals(m.secUnit, ignoreCase = true)
        val baseQtyVal = if (useSec && m != null) finalQty / m.conv else finalQty
        val singleVariant = if (activeVMap.size == 1) activeVMap.keys.first() else ""
        val joinedVariants = activeVMap.keys.joinToString(", ")
        val finalName = if (singleVariant.isNotBlank() && !cleanName.endsWith("($singleVariant)")) {
            "$cleanName ($singleVariant)"
        } else {
            cleanName
        }

        val finalFreeQty = (AccountingEngine.parseFiniteDoubleOrNull(freeQtyText) ?: 0.0).coerceAtLeast(0.0)
        val resolvedFreeVariant = if (finalFreeQty > 0.0 && (itemVariants.isNotEmpty() || activeVMap.isNotEmpty())) {
            val picked = freeVariantName.trim()
            when {
                picked.isNotEmpty() -> picked
                activeVMap.size == 1 -> activeVMap.keys.first()
                activeVMap.size > 1 -> {
                    Toast.makeText(context, "Free Qty ke liye size/variant select karein", Toast.LENGTH_SHORT).show()
                    return
                }
                itemVariants.size == 1 -> itemVariants.first().name
                else -> {
                    Toast.makeText(context, "Free Qty ke liye size/variant select karein", Toast.LENGTH_SHORT).show()
                    return
                }
            }
        } else ""

        val finalDesc = if (activeVMap.isNotEmpty()) {
            updateDescriptionWithVariantQtys(description, activeVMap)
        } else description

        val line = BillLine(
            itemId = m?.id ?: 0L,
            name = finalName,
            unit = unit.trim().ifBlank { "Pcs" },
            qty = finalQty,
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
            description = finalDesc.trim(),
            selectedVariants = joinedVariants,
            batchNo = batchNo.trim(),
            mfgDate = mfgDate.trim(),
            variantQtys = if (activeVMap.isNotEmpty()) activeVMap else null,
            freeQty = finalFreeQty,
            countVal = countText.trim(),
            freeVariantName = if (finalFreeQty > 0.0 && resolvedFreeVariant.isNotBlank()) resolvedFreeVariant else null
        )
        onCommitLine(line, addAnother)
        if (addAnother) {
            formKey += 1
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = {
                        Text(
                            if (existingLine != null) "Edit Item in $type" else "Add Items to $type",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.5.sp,
                            letterSpacing = (-0.2).sp,
                            color = TextDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        IconButton(onClick = { showExtraTaxFields = !showExtraTaxFields }) {
                            Icon(Icons.Default.Settings, contentDescription = "Toggle GST/HSN/Disc", tint = if (showExtraTaxFields) primaryTone else TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = CardWhite, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { buildAndCommit(addAnother = true) },
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Save & New", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                        }
                        Button(
                            onClick = { buildAndCommit(addAnother = false) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (type.startsWith("Sale")) SaleRed else primaryTone,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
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
            // Top Form White Card
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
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
                                if (exact == null && matchedItem?.name?.equals(txt.trim(), ignoreCase = true) == false) {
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
                                        variantQtyMap.clear()
                                        variantQtyTextMap.clear()
                                        customSizeNames.clear()
                                        totalAmountText = ""
                                        totalAdjustMsg = ""
                                        freeVariantName = ""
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
                                            Text(itm.name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 2, lineHeight = 17.sp, overflow = TextOverflow.Ellipsis)
                                            val stkTag = if (itm.stock < 0.0) " (Negative)" else if (itm.stock == 0.0) " (Nil)" else ""
                                            Text(
                                                "Stk: ${fmtCleanNum(itm.stock)} ${itm.unit}$stkTag  •  ₹${fmtCleanNum(showRate)}${if (vc > 0) "  •  $vc Sizes" else ""}",
                                                fontSize = 11.sp,
                                                color = if (itm.stock <= 0.0) SaleRed else TextMuted,
                                                fontWeight = if (itm.stock <= 0.0) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        }
                                    },
                                    onClick = {
                                        matchedItem = itm
                                        itemNameText = itm.name
                                        unit = itm.unit.ifBlank { "Pcs" }
                                        rateText = fmtCleanNum(defaultRateFor(itm))
                                        gstText = if (gstActive) fmtCleanNum(itm.gst) else "0"
                                        hsnText = if (taxCfg.hsnSacEnabled && gstActive) itm.hsn else ""
                                        val iMeta = AppPrefs.getItemMeta(context, itm.id)
                                        withTax = if (type.startsWith("Purchase")) iMeta.purchTaxIncl else iMeta.saleTaxIncl
                                        if (iMeta.discOnSalePct > 0.0 && type.startsWith("Sale")) discPctText = fmtCleanNum(iMeta.discOnSalePct)
                                        variantQtyMap.clear()
                                        variantQtyTextMap.clear()
                                        customSizeNames.clear()
                                        val hasV = parseVariants(itm.variantsJson).isNotEmpty()
                                        qtyText = if (hasV) "0" else "1"
                                        totalAmountText = ""
                                        totalAdjustMsg = ""
                                        freeVariantName = ""
                                        description = updateDescriptionWithVariantQtys(description, emptyMap())
                                        itemDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Quantity + Unit Row
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = if (totalVariantQty > 0.0) fmtVariantQty(totalVariantQty) else qtyText,
                            onValueChange = { if (!hasVariantQtyMode) qtyText = cleanNumericTyping(qtyText, it) },
                            readOnly = hasVariantQtyMode && itemVariants.isNotEmpty(),
                            label = { Text(if (hasVariantQtyMode && itemVariants.isNotEmpty()) "Total Qty (Variants)" else "Quantity") },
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
                                            val curR = AccountingEngine.parseFiniteDoubleOrNull(rateText) ?: 0.0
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
                            onValueChange = { raw ->
                                val cleaned = raw.filter { it.isDigit() || it == '.' }
                                val dotCount = cleaned.count { it == '.' }
                                if (dotCount <= 1) {
                                    rateText = cleanNumericTyping(rateText, cleaned)
                                    totalAdjustMsg = ""
                                }
                            },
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

                    // Editable Item Total Amount (adjusts Unit Rate automatically with zero loop!)
                    OutlinedTextField(
                        value = shownTotalText,
                        onValueChange = { txt -> applyReverseRateFromTotal(txt) },
                        label = { Text("Item Total Amount (₹) — Edit to Adjust Rate") },
                        placeholder = { Text("Auto-calculated or enter target total") },
                        leadingIcon = { Text("₹", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
                        trailingIcon = {
                            if (totalIsFocused && totalAmountText.isNotBlank()) {
                                IconButton(onClick = { totalAmountText = ""; totalAdjustMsg = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear Total", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        supportingText = if (totalAdjustMsg.isNotBlank()) {
                            {
                                Text(
                                    totalAdjustMsg,
                                    color = if (totalAdjustMsg.startsWith("Rate")) SuccessGreen else WarningOrange,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SuccessGreen,
                            focusedLabelColor = SuccessGreen
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { fs ->
                                if (fs.isFocused && !totalIsFocused) {
                                    totalAmountText = if (qVal > 0.0 && rVal > 0.0) fmtCleanNum(lineTotalVal) else ""
                                }
                                totalIsFocused = fs.isFocused
                            }
                    )

                    if (txnSettings.freeItemQty || txnSettings.enableCountColumn) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            if (txnSettings.freeItemQty) {
                                OutlinedTextField(value = freeQtyText, onValueChange = { freeQtyText = cleanNumericTyping(freeQtyText, it) }, label = { Text("Free Qty (No Charge)") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            }
                            if (txnSettings.enableCountColumn) {
                                OutlinedTextField(value = countText, onValueChange = { countText = it }, label = { Text(txnSettings.countLabel.ifBlank { "Count" }) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                        val freeQtyPrev = (AccountingEngine.parseFiniteDoubleOrNull(freeQtyText) ?: 0.0).coerceAtLeast(0.0)
                        if (txnSettings.freeItemQty && freeQtyPrev > 0.0 && allSizeOptions.isNotEmpty()) {
                            val activeVarCount = variantQtyMap.count { it.value > 0.0 }
                            val needExplicitFreeSize = activeVarCount > 1 || (activeVarCount == 0 && allSizeOptions.size > 1)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Free Qty Size / Variant${if (needExplicitFreeSize) " *" else ""}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (needExplicitFreeSize && freeVariantName.isBlank()) WarningOrange else BrandBlue
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    allSizeOptions.forEach { sz ->
                                        val isSel = freeVariantName.equals(sz, ignoreCase = true) ||
                                            (freeVariantName.isBlank() && activeVarCount == 1 && (variantQtyMap[sz] ?: 0.0) > 0.0)
                                        FilterChip(
                                            selected = isSel,
                                            onClick = { freeVariantName = sz },
                                            label = { Text(sz, fontSize = 11.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (txnSettings.barcodeScanning) {
                        matchedItem?.takeIf { it.code.isNotBlank() }?.let { mi ->
                            Text("Barcode / Item Code: ${mi.code}", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Medium)
                        }
                    }
                    matchedItem?.takeIf { txnSettings.displayPurchasePrice && it.purchRate > 0.0 }?.let { mi ->
                        val estProfit = if (qVal > 0.0) taxableVal - (mi.purchRate * qVal) else 0.0
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Purchase Cost: ₹%.2f / ${mi.unit}".format(mi.purchRate), fontSize = 11.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                            if (txnSettings.showProfitWhileMakingSale && type.startsWith("Sale") && qVal > 0.0) {
                                Text("Est. Profit: ₹%.2f".format(estProfit), fontSize = 11.sp, color = if (estProfit >= 0.0) SuccessGreen else SaleRed, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (lastPartyRate != null) {
                        Text("Last rate for ${selectedParty?.name}: ₹%.2f".format(lastPartyRate), fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                    }
                    if (last5SalePrices.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Last Sale:", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                            last5SalePrices.forEach { (dt, rt) ->
                                AssistChip(onClick = { rateText = fmtRateUpTo4(rt); totalAdjustMsg = "" }, label = { Text("₹${fmtCleanNum(rt)} (${dt.takeLast(5)})", fontSize = 10.sp) })
                            }
                        }
                    }

                    // Live Line Calculation Preview
                    if (qVal > 0 && rVal > 0) {
                        Surface(color = primarySoft, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Taxable: ₹${"%.2f".format(Locale.US, taxableVal)}  •  GST ${AccountingEngine.formatGstPct(gVal)}: ₹${"%.2f".format(Locale.US, taxVal)}",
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

                    // VARIANT-WISE QUANTITY PICKER (maintains exact stock per variant on Sale / Purchase / Returns!)
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (totalVariantQty > 0.0) primaryTone.copy(alpha = 0.45f) else BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Variant Quantities${if (totalVariantQty > 0.0) " (Total: ${fmtVariantQty(totalVariantQty)} $unit)" else ""}",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandBlue
                                    )
                                    Text(
                                        "Har size/variant ki quantity dalein — exact variant stock auto maintain hoga",
                                        fontSize = 10.sp,
                                        color = TextMuted
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (totalVariantQty > 0.0) {
                                        TextButton(
                                            onClick = {
                                                variantQtyMap.clear()
                                                variantQtyTextMap.clear()
                                                if (itemVariants.isNotEmpty()) qtyText = "0"
                                                description = updateDescriptionWithVariantQtys(description, emptyMap())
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
                                val checkStockOut = type in listOf("Sale", "Delivery Challan", "Purchase Return")
                                allSizeOptions.forEach { sz ->
                                    val vObj = itemVariants.find { it.name.equals(sz, ignoreCase = true) }
                                    val curQ = variantQtyMap[sz] ?: 0.0
                                    val availStk = vObj?.stock ?: 0.0
                                    val exceeds = checkStockOut && vObj != null && curQ > availStk
                                    Surface(
                                        color = if (curQ > 0.0) BrandBlueLight else Color.White,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, if (exceeds) WarningOrange else if (curQ > 0.0) BrandBlue.copy(alpha = 0.5f) else Color(0xFFE2E8F0)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                                Text(sz, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    if (vObj != null) {
                                                        Text(
                                                            "Stk: ${fmtVariantQty(availStk)}",
                                                            fontSize = 10.5.sp,
                                                            color = if (availStk <= 0.0) SaleRed else SuccessGreen,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        if (vObj.rate > 0.0) {
                                                            Text("• ₹${fmtCleanNum(vObj.rate)}", fontSize = 10.5.sp, color = TextMuted)
                                                        }
                                                    } else {
                                                        Text("Custom size", fontSize = 10.sp, color = TextMuted)
                                                    }
                                                    if (exceeds) {
                                                        val afterBal = availStk - curQ
                                                        Text(
                                                            if (afterBal < 0.0) "→ ${fmtVariantQty(afterBal)} (Neg)" else "Low stock!",
                                                            fontSize = 10.sp,
                                                            color = if (afterBal < 0.0) SaleRed else WarningOrange,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                val curRawTxt = variantQtyTextMap[sz] ?: if (curQ > 0.0) fmtVariantQty(curQ) else ""
                                                Surface(
                                                    color = SurfaceTonal,
                                                    shape = RoundedCornerShape(9.dp),
                                                    border = BorderStroke(1.dp, BorderSubtle),
                                                    modifier = Modifier.size(36.dp).clickable {
                                                        val nextQ = (curQ - 1.0).coerceAtLeast(0.0)
                                                        if (nextQ > 0.0) variantQtyTextMap[sz] = fmtVariantQty(nextQ) else variantQtyTextMap.remove(sz)
                                                        setVariantQty(sz, nextQ)
                                                    }
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Default.Remove, null, tint = TextDark, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                                Surface(
                                                    color = CardWhite,
                                                    shape = RoundedCornerShape(9.dp),
                                                    border = BorderStroke(1.dp, BorderSubtle),
                                                    modifier = Modifier.width(78.dp).height(36.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                                        androidx.compose.foundation.text.BasicTextField(
                                                            value = curRawTxt,
                                                            onValueChange = { raw ->
                                                                val filtered = raw.filter { it.isDigit() || it == '.' }
                                                                if (filtered.count { it == '.' } <= 1) {
                                                                    val parts = filtered.split(".")
                                                                    if (parts.size <= 1 || parts[1].length <= 4) {
                                                                        val cleanTxt = cleanNumericTyping(curRawTxt, filtered)
                                                                        if (cleanTxt.isEmpty()) variantQtyTextMap.remove(sz) else variantQtyTextMap[sz] = cleanTxt
                                                                        val parsed = if (cleanTxt.isBlank() || cleanTxt == ".") 0.0 else (AccountingEngine.parseFiniteDoubleOrNull(cleanTxt) ?: 0.0)
                                                                        setVariantQty(sz, parsed)
                                                                    }
                                                                }
                                                            },
                                                            singleLine = true,
                                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                            textStyle = androidx.compose.ui.text.TextStyle(
                                                                color = TextDark,
                                                                fontSize = 12.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                                            ),
                                                            decorationBox = { inner ->
                                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                                                                    if (curRawTxt.isEmpty()) Text("0", color = TextMuted, fontSize = 12.5.sp)
                                                                    inner()
                                                                }
                                                            },
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    color = primaryTone,
                                                    shape = RoundedCornerShape(9.dp),
                                                    modifier = Modifier.size(36.dp).clickable {
                                                        val nextQ = (curQ + 1.0).coerceAtLeast(0.0)
                                                        variantQtyTextMap[sz] = fmtVariantQty(nextQ)
                                                        setVariantQty(sz, nextQ)
                                                    }
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    "Tip: Is item me koi saved variant nahi hai. Chahein to '+ Size' se custom size add karein.",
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
                                                if (customSizeNames.none { it.equals(sz, ignoreCase = true) } && itemVariants.none { it.name.equals(sz, ignoreCase = true) }) {
                                                    customSizeNames.add(sz)
                                                }
                                                if ((variantQtyMap[sz] ?: 0.0) <= 0.0) { variantQtyTextMap[sz] = "1"; setVariantQty(sz, 1.0) }
                                            }
                                            customSizeInput = ""
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                    ) { Text("Add", fontSize = 12.sp) }
                                }
                            }
                        }
                    }

                    if (itemCfg.descriptionEnabled) {
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text(itemCfg.descriptionLabel.ifBlank { "Description" }) },
                            placeholder = { Text("Selected sizes auto-show here (e.g. Sizes: 60, 65, 70)") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    AnimatedVisibility(visible = showExtraTaxFields && (itemCfg.itemWiseDiscount || (gstActive && (itemCfg.itemWiseTax || taxCfg.hsnSacEnabled)))) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (itemCfg.itemWiseDiscount) OutlinedTextField(
                                value = discPctText,
                                onValueChange = { discPctText = it },
                                label = { Text("Disc %") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            if (gstActive && itemCfg.itemWiseTax) OutlinedTextField(
                                value = gstText,
                                onValueChange = { gstText = it },
                                label = { Text("GST %") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            if (gstActive && taxCfg.hsnSacEnabled) OutlinedTextField(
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

            if (itemCfg.showBatchField) Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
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
                            IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, mfgDate) { picked -> mfgDate = picked } }) {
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
        containerColor = CardWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Transportation Details", fontSize = 17.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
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
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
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
    godowns: List<GodownEntity> = emptyList(),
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
    val genSettings = remember { AppPrefs.getGeneralSettings(context) }
    val txnSettings = remember { AppPrefs.getTransactionSettings(context) }
    val printSettings = remember { AppPrefs.getInvoicePrintSettings(context) }
    val taxCfg = remember { AppPrefs.getTaxGstSettings(context) }
    val gstActive = taxCfg.gstEnabled && !taxCfg.compositeScheme
    val firmPrefixes = remember(firm.id) { AppPrefs.getFirmPrefixes(context, firm.id) }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    val nowTimeStr = remember(editingTxn?.id) { SimpleDateFormat("hh:mm a", Locale.US).format(Date()) }

    val initialMeta = remember(editingTxn?.id) {
        parseTxnMeta(editingTxn?.note ?: "", initialParty?.state ?: firm.state)
    }
    val initialTransport = remember(editingTxn?.id) {
        parseTransportDetails(editingTxn?.transport ?: "")
    }

    var isViewMode by remember(editingTxn?.id, startInViewMode) {
        mutableStateOf(startInViewMode && editingTxn != null)
    }

    var selectedParty by remember(editingTxn?.id, initialParty?.id) {
        mutableStateOf(
            editingTxn?.let { et -> parties.find { it.id == et.partyId } ?: parties.find { et.partyName.isNotBlank() && it.name.equals(et.partyName, ignoreCase = true) } }
                ?: initialParty
                ?: parties.firstOrNull()
        )
    }

    var showPartyPicker by remember { mutableStateOf(false) }

    var invNo by remember(editingTxn?.id) {
        val customPfx = firmPrefixes.prefixFor(type).trim()
        val effPfx = customPfx.ifBlank { if (type == "Sale") firm.invPrefix else "" }
        mutableStateOf(editingTxn?.no ?: if (effPfx.isNotBlank()) "$effPfx$nextNo" else nextNo)
    }
    var billDate by remember(editingTxn?.id) { mutableStateOf(editingTxn?.date?.ifBlank { today } ?: today) }
    var dueDate by remember(editingTxn?.id) {
        val defaultDue = if (editingTxn == null && txnSettings.defaultPaymentTermsDays > 0) {
            val c = Calendar.getInstance()
            c.add(Calendar.DAY_OF_YEAR, txnSettings.defaultPaymentTermsDays)
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
        } else ""
        mutableStateOf(editingTxn?.dueDate?.ifBlank { defaultDue } ?: defaultDue)
    }
    var ewayBillNo by remember(editingTxn?.id) { mutableStateOf(initialMeta.ewayBillNo) }
    var billingName by remember(editingTxn?.id) { mutableStateOf(initialMeta.billingName) }
    var poNumber by remember(editingTxn?.id) { mutableStateOf(initialMeta.poNumber) }
    var poDate by remember(editingTxn?.id) { mutableStateOf(initialMeta.poDate) }
    var txnTime by remember(editingTxn?.id) { mutableStateOf(initialMeta.txnTime.ifBlank { if (txnSettings.addTimeOnTransactions) nowTimeStr else "" }) }
    var reverseCharge by remember(editingTxn?.id) { mutableStateOf(editingTxn?.let { initialMeta.reverseCharge } ?: txnSettings.reverseCharge) }
    var addField1 by remember(editingTxn?.id) { mutableStateOf(initialMeta.addField1) }
    var addField2 by remember(editingTxn?.id) { mutableStateOf(initialMeta.addField2) }
    var billTaxPctText by remember(editingTxn?.id) { mutableStateOf(if (initialMeta.billTaxPct > 0.0) fmtCleanNum(initialMeta.billTaxPct) else "") }
    val tcsTdsEligibleType = type in setOf("Sale", "Sale Return", "Purchase", "Purchase Return")
    var tcsPctText by remember(editingTxn?.id) {
        val defTcs = if (editingTxn == null && tcsTdsEligibleType && taxCfg.tcsEnabled && taxCfg.tcsDefaultPct > 0.0) fmtCleanNum(taxCfg.tcsDefaultPct) else ""
        mutableStateOf(if (initialMeta.tcsPct > 0.0) fmtCleanNum(initialMeta.tcsPct) else defTcs)
    }
    var tdsPctText by remember(editingTxn?.id) {
        val defTds = if (editingTxn == null && tcsTdsEligibleType && taxCfg.tdsEnabled && taxCfg.tdsDefaultPct > 0.0) fmtCleanNum(taxCfg.tdsDefaultPct) else ""
        mutableStateOf(if (initialMeta.tdsPct > 0.0) fmtCleanNum(initialMeta.tdsPct) else defTds)
    }
    var userNote by remember(editingTxn?.id) { mutableStateOf(AccountingEngine.stripInternalTags(initialMeta.userNote)) }
    val hasExplicitCopiesTag = remember(editingTxn?.id, editingTxn?.note) {
        editingTxn?.note?.contains("[COPIES:") == true
    }
    var copies by remember(editingTxn?.id) {
        mutableStateOf(
            if (editingTxn != null && hasExplicitCopiesTag) initialMeta.copies.ifBlank { printSettings.defaultCopies.ifBlank { "Original" } }
            else printSettings.defaultCopies.ifBlank { "Original" }
        )
    }
    var copiesExpanded by remember { mutableStateOf(false) }
    var stateOfSupply by remember(editingTxn?.id) {
        mutableStateOf(
            initialMeta.stateOfSupply.ifBlank {
                selectedParty?.state?.ifBlank { firm.state } ?: firm.state
            }
        )
    }
    LaunchedEffect(parties, editingTxn?.id) {
        if (selectedParty == null && parties.isNotEmpty()) {
            val chosen = editingTxn?.let { et -> parties.find { it.id == et.partyId } ?: parties.find { et.partyName.isNotBlank() && it.name.equals(et.partyName, ignoreCase = true) } }
                ?: initialParty
                ?: parties.firstOrNull()
            selectedParty = chosen
            if (editingTxn == null && initialMeta.stateOfSupply.isBlank() && chosen != null && chosen.state.isNotBlank()) {
                stateOfSupply = chosen.state
            }
        }
    }
    var stateExpanded by remember { mutableStateOf(false) }
    val isLegacyUntaggedStockTxn = editingTxn != null &&
        editingTxn.type !in AccountingEngine.NON_POSTING_TYPES &&
        initialMeta.godownName.isBlank()
    var selectedGodown by remember(editingTxn?.id, godowns) {
        mutableStateOf(
            when {
                isLegacyUntaggedStockTxn -> ""
                initialMeta.godownName.isNotBlank() -> initialMeta.godownName
                else -> godowns.firstOrNull()?.name.orEmpty()
            }
        )
    }
    var godownExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(godowns, editingTxn?.id) {
        if (editingTxn == null && selectedGodown.isBlank() && godowns.isNotEmpty()) {
            selectedGodown = godowns.first().name
        }
    }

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
        mutableStateOf(if (initialMeta.billDiscAmt > 0.0) fmtCleanNum(initialMeta.billDiscAmt) else "")
    }
    var extraChargeText by remember(editingTxn?.id) {
        mutableStateOf(if ((editingTxn?.extraCharge ?: 0.0) != 0.0) editingTxn?.extraCharge?.let { fmtCleanNum(it) } ?: "" else "")
    }
    var autoRoundOff by remember(editingTxn?.id) {
        mutableStateOf(editingTxn?.let { it.roundOff != 0.0 } ?: txnSettings.roundOffEnabled)
    }
    var receivedChecked by remember(editingTxn?.id) {
        mutableStateOf(if (editingTxn != null) editingTxn.paidAmt > 0.0 else (txnSettings.cashSaleByDefault && type == "Sale"))
    }
    var paidText by remember(editingTxn?.id) {
        mutableStateOf(if ((editingTxn?.paidAmt ?: 0.0) > 0.0) editingTxn?.paidAmt?.let { fmtCleanNum(it) } ?: "" else "")
    }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showDupInvConfirm by remember { mutableStateOf(false) }
    var pendingDupShareMode by remember { mutableStateOf<String?>(null) }
    var showPinGuardFor by remember { mutableStateOf<String?>(null) }
    var showAskShareChooser by remember { mutableStateOf(false) }
    val savedAppPin = remember { AppPrefs.getPin(context) }
    var payMode by remember(editingTxn?.id) { mutableStateOf(editingTxn?.payMode ?: "Cash") }
    var payModeExpanded by remember { mutableStateOf(false) }
    val origBankName = remember(editingTxn?.id) {
        editingTxn?.let { et -> initialMeta.splitBankName.ifBlank { et.bankName }.trim() }.orEmpty()
    }
    val origBankMissing = origBankName.isNotBlank() && banks.none { it.name.equals(origBankName, ignoreCase = true) }
    var selectedBank by remember(editingTxn?.id) {
        mutableStateOf(
            if (origBankName.isNotBlank()) banks.find { it.name.equals(origBankName, ignoreCase = true) }
            else banks.firstOrNull()
        )
    }
    LaunchedEffect(banks) {
        val cur = selectedBank
        selectedBank = if (cur != null) {
            banks.find { it.id == cur.id }
        } else if (origBankName.isNotBlank()) {
            banks.find { it.name.equals(origBankName, ignoreCase = true) }
        } else {
            banks.firstOrNull()
        }
    }
    var bankExpanded by remember { mutableStateOf(false) }
    var splitCashText by remember(editingTxn?.id) {
        mutableStateOf(if (initialMeta.splitCashAmt > 0.005) fmtCleanNum(initialMeta.splitCashAmt) else "")
    }
    var splitBankText by remember(editingTxn?.id) {
        mutableStateOf(if (initialMeta.splitBankAmt > 0.005) fmtCleanNum(initialMeta.splitBankAmt) else "")
    }

    var includeBankSign by remember { mutableStateOf(AppPrefs.getDefaultIncludeBankSign(context)) }
    var pdfTemplate by remember { mutableStateOf(AppPrefs.getDefaultInvoiceTemplate(context)) }
    var fitSinglePage by remember { mutableStateOf(AppPrefs.getDefaultFitSinglePage(context)) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showQuickPartyDialog by remember { mutableStateOf(false) }

    val lines = remember(editingTxn?.id) {
        mutableStateListOf<BillLine>().apply {
            if (editingTxn != null) {
                addAll(AccountingEngine.safeParseBillLines(editingTxn.itemsJson))
            }
        }
    }

    var showAddItemScreen by remember { mutableStateOf(false) }
    var editingLineIndex by remember { mutableStateOf<Int?>(null) }

    val isInterState = AccountingEngine.isInterStateGst(
        firmState = firm.state,
        firmGstin = firm.gstin,
        supplyState = stateOfSupply,
        partyGstin = selectedParty?.gstin.orEmpty()
    )

    val itemsTotal = AccountingEngine.round2(lines.sumOf { it.total })
    val billDiscAmtVal = AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(billDiscAmtText) ?: 0.0).coerceIn(0.0, itemsTotal))
    val billDiscPctVal = if (itemsTotal > 0) (billDiscAmtVal / itemsTotal * 100.0) else (AccountingEngine.parseFiniteDoubleOrNull(billDiscPctText) ?: 0.0)
    val afterDisc = AccountingEngine.round2((itemsTotal - billDiscAmtVal).coerceAtLeast(0.0))
    val billTaxPctVal = if (txnSettings.transactionWiseTax) (AccountingEngine.parseFiniteDoubleOrNull(billTaxPctText) ?: 0.0).coerceAtLeast(0.0) else 0.0
    val grossTaxableForBillTax = AccountingEngine.round2(lines.sumOf { it.taxable })
    val discFactorForBillTax = if (itemsTotal > 0.0) (afterDisc / itemsTotal).coerceIn(0.0, 1.0) else 1.0
    val netTaxableForBillTax = AccountingEngine.round2(grossTaxableForBillTax * discFactorForBillTax)
    val billTaxExtra = AccountingEngine.round2(netTaxableForBillTax * (billTaxPctVal / 100.0))
    val extraCharge = AccountingEngine.round2(AccountingEngine.parseFiniteDoubleOrNull(extraChargeText) ?: 0.0)
    val tcsPctVal = if (tcsTdsEligibleType && (taxCfg.tcsEnabled || initialMeta.tcsPct > 0.0)) (AccountingEngine.parseFiniteDoubleOrNull(tcsPctText) ?: 0.0).coerceIn(0.0, 50.0) else 0.0
    val tdsPctVal = if (tcsTdsEligibleType && (taxCfg.tdsEnabled || initialMeta.tdsPct > 0.0)) (AccountingEngine.parseFiniteDoubleOrNull(tdsPctText) ?: 0.0).coerceIn(0.0, 50.0) else 0.0
    val tcsAmtVal = AccountingEngine.round2((afterDisc + billTaxExtra) * (tcsPctVal / 100.0))
    val tdsAmtVal = AccountingEngine.round2((afterDisc + billTaxExtra) * (tdsPctVal / 100.0))
    val rawGrandTotal = AccountingEngine.round2((afterDisc + billTaxExtra + extraCharge + tcsAmtVal - tdsAmtVal).coerceAtLeast(0.0))
    val roundUnit = txnSettings.roundOffTo.coerceAtLeast(1).toDouble()
    val roundedTotal = if (autoRoundOff) {
        AccountingEngine.round2(
            when (txnSettings.roundOffMethod) {
                "Upward" -> kotlin.math.ceil(rawGrandTotal / roundUnit) * roundUnit
                "Downward" -> kotlin.math.floor(rawGrandTotal / roundUnit) * roundUnit
                else -> round(rawGrandTotal / roundUnit) * roundUnit
            }
        )
    } else rawGrandTotal
    val roundOffVal = AccountingEngine.round2(roundedTotal - rawGrandTotal)
    val splitCashVal = if (payMode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitCashText) ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val splitBankVal = if (payMode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitBankText) ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val autoCashPaid = payMode != "Split" && editingTxn == null && txnSettings.cashSaleByDefault && type == "Sale" && receivedChecked && (AccountingEngine.parseFiniteDoubleOrNull(paidText) ?: 0.0) == 0.0
    val paidAmt = AccountingEngine.round2(
        when {
            payMode == "Split" -> splitCashVal + splitBankVal
            autoCashPaid -> roundedTotal
            receivedChecked -> (AccountingEngine.parseFiniteDoubleOrNull(paidText) ?: 0.0).coerceAtLeast(0.0)
            else -> 0.0
        }
    )
    val balDue = AccountingEngine.round2((roundedTotal - paidAmt).coerceAtLeast(0.0))

    fun buildCurrentTxnEntity(): TxnEntity {
        val p = selectedParty
        val encodedNote = encodeTxnNote(
            TxnMeta(
                userNote = userNote,
                ewayBillNo = ewayBillNo,
                stateOfSupply = stateOfSupply,
                copies = copies,
                billDiscPct = billDiscPctVal,
                billDiscAmt = billDiscAmtVal,
                billingName = billingName,
                poNumber = poNumber,
                poDate = poDate,
                txnTime = txnTime,
                reverseCharge = reverseCharge,
                addField1 = addField1,
                addField2 = addField2,
                extraChargeLabel = if (extraCharge != 0.0) txnSettings.additionalChargeLabel else "",
                billTaxPct = billTaxPctVal,
                tcsPct = tcsPctVal,
                tcsAmt = tcsAmtVal,
                tdsPct = tdsPctVal,
                tdsAmt = tdsAmtVal,
                godownName = selectedGodown,
                splitCashAmt = if (payMode == "Split") splitCashVal else 0.0,
                splitBankAmt = if (payMode == "Split") splitBankVal else 0.0,
                splitBankName = if (payMode == "Split" && splitBankVal > 0.005) (selectedBank?.name ?: if (origBankMissing) origBankName else "") else ""
            )
        )
        val gstinSnap = if (p != null) p.gstin else AccountingEngine.parsePartyGstinTag(editingTxn?.note.orEmpty())
        val finalNote = if (gstinSnap.isNotBlank()) AccountingEngine.encodePartyGstinTag(encodedNote, gstinSnap) else encodedNote
        val effSavedBank = selectedBank?.name ?: if (origBankMissing) origBankName else ""
        return TxnEntity(
            id = editingTxn?.id ?: AccountingEngine.nextId(),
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
            note = finalNote,
            itemsJson = Gson().toJson(lines),
            dueDate = dueDate.trim(),
            transport = formatTransportDetails(transportDetails),
            extraCharge = extraCharge,
            roundOff = roundOffVal,
            isInterState = isInterState,
            bankName = if (payMode == "Bank / UPI" || (payMode == "Split" && splitBankVal > 0.005)) effSavedBank else ""
        )
    }

    val printingBank = remember(banks, firm.id) {
        val pid = AppPrefs.getPrintingBankId(context, firm.id)
        banks.find { it.id == pid }
    }

    val normalizedInvNo = invNo.trim()
    val duplicateInvTxn = remember(normalizedInvNo, type, editingTxn?.id, txns) {
        if (normalizedInvNo.isBlank() || type !in INVOICE_VOUCHER_TYPES) null
        else txns.firstOrNull { t ->
            t.id != editingTxn?.id &&
                t.type == type &&
                t.no.trim().equals(normalizedInvNo, ignoreCase = true)
        }
    }

    fun commitSave(afterShareMode: String? = null) {
        val txnToSave = buildCurrentTxnEntity()
        val p = selectedParty ?: return
        val nonImpacting = type in listOf("Quotation", "Proforma Invoice", "Sale Order", "Purchase Order")
        val balDelta = if (nonImpacting) 0.0 else AccountingEngine.partyBalanceDelta(txnToSave)
        val updatedParty = if (nonImpacting) null else p.copy(bal = p.bal + balDelta, lastDate = billDate.ifBlank { today })
        onSave(txnToSave, updatedParty, emptyList())
        if (afterShareMode == null && txnSettings.enableInvoicePreview && txnToSave.type in INVOICE_VOUCHER_TYPES) {
            NativeExportUtils.shareOrPrintInvoice(context, firm, txnToSave, p, printingBank, includeBankSign, pdfTemplate, fitSinglePage)
        }
        if (afterShareMode == "A4") {
            NativeExportUtils.generateInvoicePdf(context, firm, txnToSave, includeBankSign, p.shipAddr, pdfTemplate, printingBank, fitSinglePage, p)
        } else if (afterShareMode == "80mm") {
            NativeExportUtils.generateThermalReceiptPdf(context, firm, txnToSave, printingBank, p)
        }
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
        val needsInvoiceBank = (payMode == "Bank / UPI" && paidAmt > 0.005) || (payMode == "Split" && splitBankVal > 0.005)
        if (needsInvoiceBank && selectedBank == null && !origBankMissing) {
            Toast.makeText(context, "Bank / UPI ke liye pehle Bank Account add/select karein", Toast.LENGTH_SHORT).show()
            return
        }
        if (duplicateInvTxn != null) {
            pendingDupShareMode = afterShareMode
            showDupInvConfirm = true
            return
        }
        commitSave(afterShareMode)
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

    val creditExceeded = selectedParty?.let { sp -> sp.creditLimit > 0 && type == "Sale" && (sp.bal + balDue) > sp.creditLimit } == true
    val titleText = when (type) {
        "Quotation" -> "Estimate / Quotation"
        "Sale Order", "Purchase Order", "Delivery Challan" -> type
        else -> type
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = {
                            if (!isViewMode && genSettings.warnUnsavedChanges && lines.isNotEmpty()) showUnsavedDialog = true
                            else onBack()
                        }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = { Text(titleText, fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (isViewMode && editingTxn != null) {
                        IconButton(onClick = {
                            if (txnSettings.shareTxnAs == "Ask Every Time") showAskShareChooser = true
                            else NativeExportUtils.shareOrPrintInvoice(context, firm, buildCurrentTxnEntity(), selectedParty, printingBank, includeBankSign, pdfTemplate, fitSinglePage)
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = TextDark)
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
                                        NativeExportUtils.generateInvoicePdf(context, firm, buildCurrentTxnEntity(), includeBankSign, selectedParty?.shipAddr ?: "", pdfTemplate, printingBank, fitSinglePage, selectedParty)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Print / Share 80mm Thermal") },
                                    leadingIcon = { Icon(Icons.Default.Print, null, tint = SuccessGreen) },
                                    onClick = {
                                        showMoreMenu = false
                                        NativeExportUtils.generateThermalReceiptPdf(context, firm, buildCurrentTxnEntity(), printingBank, selectedParty)
                                    }
                                )
                                if (onConvertTxn != null && type in listOf("Delivery Challan", "Quotation", "Proforma Invoice", "Sale Order")) {
                                    val convRef = AccountingEngine.parseConvertedToRef(editingTxn.note)
                                    DropdownMenuItem(
                                        text = { Text(if (convRef != null) "Convert Again (Already → $convRef)" else "Convert to Sale Invoice") },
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
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = CardWhite, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    if (isViewMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { if (txnSettings.passcodeForEditDelete && savedAppPin.isNotBlank()) showPinGuardFor = "delete" else confirmDelete = true },
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = SaleRedLight, contentColor = SaleRed),
                                border = BorderStroke(1.dp, SaleRed.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Delete", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            Button(
                                onClick = { if (txnSettings.passcodeForEditDelete && savedAppPin.isNotBlank()) showPinGuardFor = "edit" else isViewMode = false },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Edit", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { if (editingTxn != null) confirmDelete = true else onBack() },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (editingTxn != null) SaleRedLight else SurfaceTonal,
                                    contentColor = if (editingTxn != null) SaleRed else TextDark
                                ),
                                border = BorderStroke(1.dp, if (editingTxn != null) SaleRed.copy(alpha = 0.3f) else BorderSubtle),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text(if (editingTxn != null) "Delete" else "Cancel", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Button(
                                onClick = { triggerSave(null) },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1.2f).height(48.dp)
                            ) {
                                Text("Save", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Box {
                                Surface(
                                    color = primarySoft,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable { showMoreMenu = true }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Save Options", tint = primaryTone)
                                    }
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
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).imePadding().fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Invoice No. | Date Header Card
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (txnSettings.showInvoiceNumber) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Invoice No.", fontSize = 11.sp, color = TextMuted)
                                    if (isViewMode) {
                                        Text(invNo.ifBlank { "-" }, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    } else {
                                        androidx.compose.foundation.text.BasicTextField(
                                            value = invNo,
                                            onValueChange = { invNo = it },
                                            singleLine = true,
                                            textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                Box(modifier = Modifier.width(1.dp).height(34.dp).background(Color(0xFFE2E8F0)))
                            }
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
                        if (!isViewMode) {
                            duplicateInvTxn?.let { dup ->
                                Surface(
                                    color = Color(0xFFFEF3C7),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp)
                                ) {
                                    Text(
                                        "Duplicate $type No. \"$normalizedInvNo\" pehle se saved hai (${dup.partyName.ifBlank { dup.date }}).",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF92400E),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Party Balance + Customer Name * + E-Way Bill No.
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        selectedParty?.let { p ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${stateOfSupply.ifBlank { p.state }.substringAfter("-", p.state)} • ${if (isInterState) "IGST" else "CGST+SGST"}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isInterState) BrandBlue else SuccessGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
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
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedTextField(
                                    value = selectedParty?.name?.uppercase(Locale.US) ?: "Select Party",
                                    onValueChange = {},
                                    readOnly = true,
                                    singleLine = true,
                                    label = { Text(if (type.startsWith("Purchase")) "Supplier Name *" else "Customer Name *") },
                                    trailingIcon = {
                                        if (!isViewMode) {
                                            Icon(Icons.Default.Search, contentDescription = "Search Party", tint = BrandBlue, modifier = Modifier.size(19.dp))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!isViewMode) {
                                    Spacer(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clickable { showPartyPicker = true }
                                    )
                                }
                            }
                            if (!isViewMode) {
                                Surface(
                                    color = primarySoft,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f)),
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable { showQuickPartyDialog = true }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.PersonAdd, contentDescription = "Add Party", tint = primaryTone, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }

                        if (creditExceeded && !isViewMode) {
                            Surface(color = SaleRedLight, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, SaleRed.copy(alpha = 0.3f)), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    selectedParty?.let { sp -> "Credit Limit Alert: New balance ₹%.0f exceeds limit ₹%.0f!".format(sp.bal + balDue, sp.creditLimit) } ?: "",
                                    color = SaleRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        if (txnSettings.billingNameOfParties) {
                            OutlinedTextField(value = billingName, onValueChange = { if (!isViewMode) billingName = it }, readOnly = isViewMode, label = { Text("Billing Name (Optional Override)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        if (txnSettings.poDetailsOfCustomer) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(value = poNumber, onValueChange = { if (!isViewMode) poNumber = it }, readOnly = isViewMode, label = { Text("Buyer PO No.") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = poDate, onValueChange = { if (!isViewMode) poDate = it }, readOnly = isViewMode, label = { Text("PO Date") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                        if (gstActive && txnSettings.ewayBillNoEnabled) {
                            OutlinedTextField(value = ewayBillNo, onValueChange = { if (!isViewMode) ewayBillNo = it }, readOnly = isViewMode, label = { Text("E-Way Bill No.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        if (txnSettings.addTimeOnTransactions && txnTime.isNotBlank()) {
                            Text("Time: $txnTime", fontSize = 11.sp, color = TextMuted)
                        }
                        if (gstActive && txnSettings.reverseCharge) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = !isViewMode) { reverseCharge = !reverseCharge }) {
                                Checkbox(checked = reverseCharge, onCheckedChange = { if (!isViewMode) reverseCharge = it }, enabled = !isViewMode)
                                Text("Reverse Charge Applicable (RCM)", fontSize = 12.sp, color = TextDark)
                            }
                        }
                        if (txnSettings.additionalFieldsEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(value = addField1, onValueChange = { if (!isViewMode) addField1 = it }, readOnly = isViewMode, label = { Text(txnSettings.additionalField1Label.ifBlank { "Field 1" }) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = addField2, onValueChange = { if (!isViewMode) addField2 = it }, readOnly = isViewMode, label = { Text(txnSettings.additionalField2Label.ifBlank { "Field 2" }) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 3. Executive "Billed Items | Rate incl. tax v" Banner + Item Cards + "+ Add Items" Button
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Tonal Executive Banner
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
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
                                        modifier = Modifier.size(22.dp).clip(CircleShape).background(primaryTone),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            if (billedItemsExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Billed Items${if (lines.isNotEmpty()) " (${lines.size})" else ""}",
                                        color = primaryTone,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp
                                    )
                                }

                                if (txnSettings.allowInclusiveTaxToggle) Box {
                                    Surface(
                                        color = CardWhite,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                                        modifier = Modifier.clickable(enabled = !isViewMode) { taxDropdownExpanded = true }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                if (isGstIncl) "Rate incl. tax" else "Rate excl. tax",
                                                color = primaryTone,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (!isViewMode) {
                                                Icon(Icons.Default.ArrowDropDown, null, tint = primaryTone, modifier = Modifier.size(16.dp))
                                            }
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
                                                val itCfg = AppPrefs.getItemSettings(context); lines.indices.forEach { i -> val mrp = AppPrefs.getItemMeta(context, lines[i].itemId).mrp; lines[i] = recalculateLineForTaxMode(lines[i], true, mrp, itCfg.calculateTaxOnMrp) }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Rate excl. tax (Without GST)") },
                                            onClick = {
                                                isGstIncl = false
                                                taxDropdownExpanded = false
                                                val itCfg = AppPrefs.getItemSettings(context); lines.indices.forEach { i -> val mrp = AppPrefs.getItemMeta(context, lines[i].itemId).mrp; lines[i] = recalculateLineForTaxMode(lines[i], false, mrp, itCfg.calculateTaxOnMrp) }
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
                                        val taxTag = if (isInterState) "IGST@${AccountingEngine.formatGstPct(l.gst)}" else "CGST+SGST@${AccountingEngine.formatGstPct(l.gst)}"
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
                                                        Surface(color = CardWhite, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFFE2E8F0))) {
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
                                                            IconButton(modifier = Modifier.size(40.dp), onClick = { lines.removeAt(idx) }) {
                                                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SaleRed, modifier = Modifier.size(16.dp))
                                                            }
                                                        }
                                                    }
                                                }

                                                // Show multi-selected sizes / description cleanly right under title!
                                                if (!l.description.isNullOrBlank()) {
                                                    Text(
                                                        l.description,
                                                        fontSize = 11.5.sp,
                                                        fontStyle = FontStyle.Italic,
                                                        color = BrandBlue,
                                                        lineHeight = 15.sp
                                                    )
                                                }
                                                if (l.freeQty > 0.0 || !l.countVal.isNullOrBlank()) {
                                                    Text(buildString {
                                                        if (l.freeQty > 0.0) append("Free Qty: ${fmtCleanNum(l.freeQty)} ${l.unit}${if (!l.freeVariantName.isNullOrBlank()) " (${l.freeVariantName})" else ""}")
                                                        if (l.freeQty > 0.0 && !l.countVal.isNullOrBlank()) append(" • ")
                                                        if (!l.countVal.isNullOrBlank()) append("${txnSettings.countLabel.ifBlank { "Count" }}: ${l.countVal}")
                                                    }, fontSize = 10.5.sp, color = SuccessGreen, fontWeight = FontWeight.Medium)
                                                }
                                                if (!l.batchNo.isNullOrBlank() || !l.mfgDate.isNullOrBlank()) {
                                                    Text(
                                                        buildString {
                                                            if (!l.batchNo.isNullOrBlank()) append("Batch: ${l.batchNo}")
                                                            if (!l.batchNo.isNullOrBlank() && !l.mfgDate.isNullOrBlank()) append(" • ")
                                                            if (!l.mfgDate.isNullOrBlank()) append("Mfg: ${l.mfgDate}")
                                                        },
                                                        fontSize = 10.5.sp,
                                                        color = TextMuted
                                                    )
                                                }

                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Item Subtotal", fontSize = 12.sp, color = TextMuted)
                                                    Text(
                                                        "${fmtQtyNum(l.qty)} ${l.unit} x %.2f = ₹ %.2f".format(unitTaxableRate, l.taxable),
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
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(20.dp).clip(CircleShape).background(primaryTone),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("Add Items", color = primaryTone, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }

            if (txnSettings.showProfitWhileMakingSale && type == "Sale" && lines.isNotEmpty()) {
                item {
                    val estProfit = lines.sumOf { l ->
                        val cost = items.find { it.id == l.itemId }?.purchRate ?: 0.0
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        l.taxable - (cost * qBase)
                    } - billDiscAmtVal
                    Surface(color = if (estProfit >= 0.0) SuccessLight else SaleRedLight, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, (if (estProfit >= 0.0) SuccessGreen else SaleRed).copy(alpha = 0.3f)), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Est. Profit on this Sale", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (estProfit >= 0.0) SuccessGreen else SaleRed)
                            Text("₹ %.2f".format(estProfit), fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = if (estProfit >= 0.0) SuccessGreen else SaleRed)
                        }
                    }
                }
            }

            // 4. Discount & Charges + Total Amount + Received + Balance Due Card
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Discount & Charges", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)

                            // Discount % <-> ₹ two-way synced row
                            if (txnSettings.transactionWiseDiscount || billDiscAmtVal > 0.0) Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Discount", fontSize = 13.5.sp, color = TextDark, modifier = Modifier.width(66.dp))
                                // % input box
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.8f)),
                                    color = CardWhite,
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
                                            androidx.compose.foundation.text.BasicTextField(
                                                value = billDiscPctText,
                                                onValueChange = { txt ->
                                                    if (!isViewMode) {
                                                        val clean = cleanNumericTyping(billDiscPctText, txt)
                                                        billDiscPctText = clean
                                                        val pct = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceIn(0.0, 100.0)
                                                        billDiscAmtText = if (pct > 0.0) fmtCleanNum(itemsTotal * pct / 100.0) else ""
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
                                    color = CardWhite,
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
                                                        val clean = cleanNumericTyping(billDiscAmtText, txt)
                                                        billDiscAmtText = clean
                                                        val amt = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceAtLeast(0.0)
                                                        billDiscPctText = if (amt > 0.0 && itemsTotal > 0) "%.1f".format(Locale.US, (amt / itemsTotal * 100.0).coerceAtMost(100.0)) else ""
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

                            if (txnSettings.transactionWiseTax) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Extra Bill Tax (%)", fontSize = 13.sp, color = TextDark)
                                    OutlinedTextField(value = billTaxPctText, onValueChange = { if (!isViewMode) billTaxPctText = cleanNumericTyping(billTaxPctText, it) }, readOnly = isViewMode, singleLine = true, placeholder = { Text("0%", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(120.dp))
                                }
                                val gstLinesCount = lines.count { it.gst > 0.005 }
                                if (billTaxPctVal > 0.0 && gstLinesCount > 0) {
                                    Surface(
                                        color = Color(0xFFFEF3C7),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            "Note: Extra Bill Tax (${fmtCleanNum(billTaxPctVal)}%) taxable value (₹%.2f) par lag raha hai — $gstLinesCount item par pehle se GST laga hai, double tax check kar lein.".format(Locale.US, netTaxableForBillTax),
                                            fontSize = 11.sp,
                                            color = Color(0xFF92400E),
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                            if ((taxCfg.tcsEnabled && tcsTdsEligibleType && !isViewMode) || tcsAmtVal > 0.0) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("TCS (+₹ %.2f)".format(tcsAmtVal), fontSize = 13.sp, color = TextDark)
                                        OutlinedTextField(value = tcsPctText, onValueChange = { if (!isViewMode) tcsPctText = cleanNumericTyping(tcsPctText, it) }, readOnly = isViewMode, singleLine = true, placeholder = { Text("%", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(105.dp))
                                    }
                                    Text("On bill value (incl. GST & bill discount)", fontSize = 10.sp, color = TextMuted)
                                }
                            }
                            if ((taxCfg.tdsEnabled && tcsTdsEligibleType && !isViewMode) || tdsAmtVal > 0.0) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("TDS (-₹ %.2f)".format(tdsAmtVal), fontSize = 13.sp, color = WarningOrange)
                                        OutlinedTextField(value = tdsPctText, onValueChange = { if (!isViewMode) tdsPctText = cleanNumericTyping(tdsPctText, it) }, readOnly = isViewMode, singleLine = true, placeholder = { Text("%", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(105.dp))
                                    }
                                    Text("On bill value (incl. GST & bill discount)", fontSize = 10.sp, color = TextMuted)
                                }
                            }
                            if ((txnSettings.additionalChargesEnabled && !isViewMode) || extraCharge != 0.0) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(txnSettings.additionalChargeLabel.ifBlank { "Packing / Freight" }, fontSize = 13.sp, color = TextDark)
                                    OutlinedTextField(
                                        value = extraChargeText,
                                        onValueChange = { if (!isViewMode) extraChargeText = cleanNumericTyping(extraChargeText, it) },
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
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceTonal)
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
                                        if (payMode == "Split") {
                                            if (receivedChecked) {
                                                splitCashText = fmtCleanNum(roundedTotal)
                                                splitBankText = ""
                                                paidText = fmtCleanNum(roundedTotal)
                                            } else {
                                                splitCashText = ""
                                                splitBankText = ""
                                                paidText = ""
                                            }
                                        } else {
                                            paidText = if (receivedChecked) fmtCleanNum(roundedTotal) else ""
                                        }
                                    }
                                ) {
                                    Checkbox(
                                        checked = receivedChecked,
                                        onCheckedChange = { checked ->
                                            if (!isViewMode) {
                                                receivedChecked = checked
                                                if (payMode == "Split") {
                                                    if (checked) {
                                                        splitCashText = fmtCleanNum(roundedTotal)
                                                        splitBankText = ""
                                                        paidText = fmtCleanNum(roundedTotal)
                                                    } else {
                                                        splitCashText = ""
                                                        splitBankText = ""
                                                        paidText = ""
                                                    }
                                                } else {
                                                    paidText = if (checked) fmtCleanNum(roundedTotal) else ""
                                                }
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
                                            val clean = cleanNumericTyping(paidText, txt)
                                            paidText = clean
                                            receivedChecked = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0) > 0.0
                                        }
                                    },
                                    readOnly = isViewMode || payMode == "Split",
                                    singleLine = true,
                                    placeholder = { Text("0.0", color = TextMuted, fontSize = 13.sp) },
                                    leadingIcon = { Text("₹", color = TextMuted, fontSize = 13.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(140.dp)
                                )
                            }
                            Surface(
                                color = if (balDue > 0.005) WarningLight else SuccessLight,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, (if (balDue > 0.005) WarningOrange else SuccessGreen).copy(alpha = 0.3f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Balance Due", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (balDue > 0.005) WarningOrange else SuccessGreen)
                                    Text("₹ %.2f".format(balDue), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = if (balDue > 0.005) WarningOrange else SuccessGreen)
                                }
                            }
                        }
                    }
                }
            }

            // 5. Payment Type, No. of copies, State of Supply, Transportation Details
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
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
                                    listOf("Cash", "Bank / UPI", "Split", "Cheque").forEach { m ->
                                        DropdownMenuItem(
                                            text = { Text(if (m == "Split") "Split (Cash + Bank/UPI)" else m) },
                                            onClick = {
                                                if (m == "Split" && payMode != "Split" && splitCashText.isBlank() && splitBankText.isBlank()) {
                                                    val curPaid = AccountingEngine.parseFiniteDoubleOrNull(paidText) ?: 0.0
                                                    if (curPaid > 0.0) {
                                                        if (payMode == "Bank / UPI") splitBankText = fmtCleanNum(curPaid)
                                                        else splitCashText = fmtCleanNum(curPaid)
                                                    }
                                                }
                                                payMode = m
                                                payModeExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (payMode == "Split") {
                            Surface(
                                color = SurfaceTonal,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("Split Payment Breakdown", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                        if (!isViewMode && roundedTotal > 0.0) {
                                            Text(
                                                "Fill Rest in Bank",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = SuccessGreen,
                                                modifier = Modifier.clickable {
                                                    val rem = AccountingEngine.round2((roundedTotal - splitCashVal).coerceAtLeast(0.0))
                                                    splitBankText = if (rem > 0.0) fmtCleanNum(rem) else ""
                                                    val nextPaid = AccountingEngine.round2(splitCashVal + rem)
                                                    paidText = if (nextPaid > 0.0) fmtCleanNum(nextPaid) else ""
                                                    receivedChecked = nextPaid > 0.0
                                                }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedTextField(
                                            value = splitCashText,
                                            onValueChange = { raw ->
                                                if (!isViewMode) {
                                                    val clean = cleanNumericTyping(splitCashText, raw)
                                                    splitCashText = clean
                                                    val tot = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0) + splitBankVal
                                                    paidText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                                    receivedChecked = tot > 0.0
                                                }
                                            },
                                            readOnly = isViewMode,
                                            singleLine = true,
                                            label = { Text("Cash (₹)") },
                                            placeholder = { Text("0") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = splitBankText,
                                            onValueChange = { raw ->
                                                if (!isViewMode) {
                                                    val clean = cleanNumericTyping(splitBankText, raw)
                                                    splitBankText = clean
                                                    val tot = splitCashVal + (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0)
                                                    paidText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                                    receivedChecked = tot > 0.0
                                                }
                                            },
                                            readOnly = isViewMode,
                                            singleLine = true,
                                            label = { Text("Bank / UPI (₹)") },
                                            placeholder = { Text("0") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        "Total Paid: ₹ %.2f  (Cash ₹ %.2f + Bank ₹ %.2f)".format(Locale.US, splitCashVal + splitBankVal, splitCashVal, splitBankVal),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextMuted
                                    )
                                }
                            }
                        }

                        if ((payMode == "Bank / UPI" || payMode == "Split") && banks.isNotEmpty()) {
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
                            if (selectedBank == null && origBankMissing && (payMode == "Bank / UPI" || (payMode == "Split" && splitBankVal > 0.005))) {
                                Text(
                                    "Purana bank \"$origBankName\" delete ho chuka hai — naya bank chunein (warna \"$origBankName\" preserve rahega).",
                                    fontSize = 11.sp,
                                    color = WarningOrange,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else if (payMode == "Bank / UPI" || (payMode == "Split" && splitBankVal > 0.005)) {
                            Text(
                                if (origBankMissing) "Bank \"$origBankName\" delete ho chuka hai aur abhi koi naya bank add nahi hai — \"$origBankName\" preserve rahega."
                                else "Abhi koi Bank Account add nahi hai — Drawer → Bank Accounts me Bank add karein ya Cash chunein.",
                                fontSize = 11.sp,
                                color = if (origBankMissing) WarningOrange else SaleRed,
                                fontWeight = FontWeight.SemiBold
                            )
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

                        if (gstActive && txnSettings.stateOfSupplyEnabled) Row(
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

                        if (godowns.isNotEmpty() || selectedGodown.isNotBlank() || isLegacyUntaggedStockTxn) {
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Godown / Store", fontSize = 13.5.sp, color = TextMuted)
                                if (isLegacyUntaggedStockTxn) {
                                    Text("Legacy (Untracked)", fontSize = 12.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                } else {
                                    Box {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clickable(enabled = !isViewMode && godowns.isNotEmpty()) { godownExpanded = true }.padding(vertical = 4.dp)
                                        ) {
                                            Text(
                                                selectedGodown.ifBlank { "Select Godown" },
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = TextDark
                                            )
                                            if (!isViewMode && godowns.isNotEmpty()) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                        }
                                        DropdownMenu(expanded = godownExpanded, onDismissRequest = { godownExpanded = false }) {
                                            godowns.forEach { g ->
                                                DropdownMenuItem(text = { Text(g.name) }, onClick = { selectedGodown = g.name; godownExpanded = false })
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color(0xFFF1F5F9))

                        if (txnSettings.transportationDetailsEnabled) Surface(
                            color = SurfaceTonal,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isViewMode) { showTransportSheet = true }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.LocalShipping, contentDescription = null, tint = primaryTone, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Transportation Details", color = primaryTone, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    val tSummary = formatTransportDetails(transportDetails)
                                    if (tSummary.isNotBlank()) {
                                        Text(tSummary, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    } else if (!isViewMode) {
                                        Text("Tap to add transport, vehicle, NAG or location", fontSize = 10.5.sp, color = TextMuted)
                                    }
                                }
                                if (!isViewMode) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // 6. Optional Due Date & Note
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dueDate,
                            onValueChange = { if (!isViewMode) dueDate = it },
                            readOnly = isViewMode,
                            label = { Text("Due Date (Optional)") },
                            singleLine = true,
                            trailingIcon = {
                                if (!isViewMode) {
                                    IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, dueDate.ifBlank { today }) { picked -> dueDate = picked } }) {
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

    if (showPartyPicker && !isViewMode) {
        PartySearchPickerDialog(
            title = if (type.startsWith("Purchase")) "Select Supplier / Party" else "Select Customer / Party",
            parties = parties,
            selectedPartyId = selectedParty?.id,
            onSelect = { p ->
                selectedParty = p
                if (p.state.isNotBlank()) stateOfSupply = p.state
                showPartyPicker = false
            },
            onDismiss = { showPartyPicker = false },
            onQuickAddParty = {
                showPartyPicker = false
                showQuickPartyDialog = true
            }
        )
    }

    if (showQuickPartyDialog) {
        AddEditPartyDialog(
            firmId = firm.id,
            existing = null,
            defaultState = firm.state.ifBlank { "09-Uttar Pradesh" },
            firmGstin = firm.gstin,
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
                        listOf("Boxed", "Traditional", "Tally", "Classic", "Compact").forEach { tpl ->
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

    if (showAskShareChooser) {
        AlertDialog(
            onDismissRequest = { showAskShareChooser = false },
            title = { Text("Share Invoice As", fontWeight = FontWeight.Bold) },
            text = { Text("Kaunse format me share karna chahte hain?") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        showAskShareChooser = false
                        NativeExportUtils.shareInvoiceTextSummary(context, firm, buildCurrentTxnEntity(), selectedParty)
                    }) { Text("Text Summary") }
                    Button(onClick = {
                        showAskShareChooser = false
                        NativeExportUtils.generateInvoicePdf(context, firm, buildCurrentTxnEntity(), includeBankSign, selectedParty?.shipAddr ?: "", pdfTemplate, printingBank, fitSinglePage, selectedParty)
                    }) { Text("PDF") }
                }
            },
            dismissButton = { TextButton(onClick = { showAskShareChooser = false }) { Text("Cancel") } }
        )
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("Unsaved Changes", fontWeight = FontWeight.Bold) },
            text = { Text("Is bill me items add kiye gaye hain. Bina save kiye bahar nikalna chahte hain?") },
            confirmButton = { Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = { showUnsavedDialog = false; onBack() }) { Text("Discard & Exit") } },
            dismissButton = { TextButton(onClick = { showUnsavedDialog = false }) { Text("Stay") } }
        )
    }
    val dupInvForDialog = duplicateInvTxn
    if (showDupInvConfirm && dupInvForDialog != null) {
        AlertDialog(
            onDismissRequest = { showDupInvConfirm = false },
            title = { Text("Duplicate Invoice No.?", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Text("$type No. \"$normalizedInvNo\" pehle se save hai (${dupInvForDialog.partyName.ifBlank { "-" }}, ${formatDisplayDateSlash(dupInvForDialog.date)}). Kya phir bhi isi number par save karna chahte hain?")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = WarningOrange),
                    onClick = {
                        val mode = pendingDupShareMode
                        showDupInvConfirm = false
                        pendingDupShareMode = null
                        commitSave(mode)
                    }
                ) { Text("Save Anyway") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDupInvConfirm = false
                    pendingDupShareMode = null
                }) { Text("Change Number") }
            }
        )
    }
    showPinGuardFor?.let { action ->
        PinVerifyDialog(
            expectedPin = savedAppPin,
            actionLabel = if (action == "delete") "Invoice Delete" else "Invoice Edit",
            onVerified = { showPinGuardFor = null; if (action == "delete") confirmDelete = true else isViewMode = false },
            onDismiss = { showPinGuardFor = null }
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
