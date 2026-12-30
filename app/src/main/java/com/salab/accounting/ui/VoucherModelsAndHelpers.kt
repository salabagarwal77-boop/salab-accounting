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

internal fun updateDescriptionWithVariantQtys(currentDesc: String, qtyMap: Map<String, Double>): String {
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

internal fun recalculateLineForTaxMode(line: BillLine, isGstIncl: Boolean, itemMrp: Double = 0.0, useMrpTax: Boolean = false): BillLine {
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

internal fun fmtCleanNum(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    return if (sv % 1.0 == 0.0) "%.0f".format(Locale.US, sv) else "%.2f".format(Locale.US, sv)
}

internal fun fmtQtyNum(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    val dec = AppPrefs.cachedQtyDecimalPlaces.coerceIn(0, 4)
    if (sv % 1.0 == 0.0 || dec == 0) return "%.0f".format(Locale.US, sv)
    return "%.${dec}f".format(Locale.US, sv).trimEnd('0').trimEnd('.')
}

internal fun fmtVariantQty(v: Double): String {
    val sv = safeNum(v).coerceIn(-1e11, 1e11)
    if (sv % 1.0 == 0.0) return "%.0f".format(Locale.US, sv)
    return "%.4f".format(Locale.US, sv).trimEnd('0').trimEnd('.')
}

internal fun fmtRateUpTo4(v: Double): String {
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

