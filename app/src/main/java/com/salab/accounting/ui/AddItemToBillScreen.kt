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
import com.salab.accounting.features.billingpack.CompoundUnitHelper
import com.salab.accounting.features.billingpack.LastRateMemory
import com.salab.accounting.features.billingpack.SaleHistoryCandidate
import com.salab.accounting.features.barcode.BarcodeItemCandidate
import com.salab.accounting.features.barcode.BarcodeLogic
import com.salab.accounting.features.barcode.BarcodeScannerSheet
import com.salab.accounting.features.barcode.BarcodeVariantCandidate
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.round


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
    var showBarcodeScanner by remember { mutableStateOf(false) }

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
    val lastPartyRateDetail = remember(matchedItem?.id, selectedParty?.id, txns.size, type) {
        val mid = matchedItem?.id ?: return@remember null
        val pid = selectedParty?.id ?: return@remember null
        val candidates = txns.flatMap { t ->
            if (t.partyId != pid || t.type != type) emptyList()
            else AccountingEngine.safeParseBillLines(t.itemsJson).map { bl ->
                SaleHistoryCandidate(t.id, t.partyId, t.type, t.date, t.no, bl.itemId, bl.rate, bl.qty, bl.unit)
            }
        }
        LastRateMemory.findLatestForPartyItem(candidates, pid, mid, type)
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (txnSettings.barcodeScanning) {
                                        IconButton(onClick = { showBarcodeScanner = true }) {
                                            Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan Barcode", tint = BrandBlue, modifier = Modifier.size(20.dp))
                                        }
                                    }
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
                                                val convRate = CompoundUnitHelper.convertRateBetweenUnits(
                                                    currentRate = curR,
                                                    fromUnit = unit,
                                                    toUnit = u,
                                                    primaryUnit = m.unit,
                                                    secondaryUnit = m.secUnit,
                                                    convFactor = m.conv
                                                )
                                                rateText = fmtRateUpTo4(convRate)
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
                        matchedItem?.let { mi ->
                            val selVarObj = variantQtyMap.entries.firstOrNull { it.value > 0.0 }?.key?.let { vNm -> itemVariants.find { it.name.equals(vNm, true) } }
                            val activeBc = selVarObj?.barcode?.trim()?.takeIf { it.isNotEmpty() } ?: mi.code.trim()
                            if (activeBc.isNotEmpty()) Text("${if (selVarObj != null && !selVarObj.barcode.isNullOrBlank()) "Barcode (${selVarObj.name})" else "Barcode / Item Code"}: $activeBc", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Medium)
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
                    if (!hasVariantQtyMode) {
                        val qtyHint = matchedItem?.let { m ->
                            CompoundUnitHelper.formatLooseQtyHint(qVal, unit, m.unit, m.secUnit, m.conv)
                        }.orEmpty()
                        if (qtyHint.isNotBlank()) {
                            Text("Unit conversion: $qtyHint", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Qty:", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                            CompoundUnitHelper.quickQtyPresets(unit).forEach { qPreset ->
                                AssistChip(
                                    onClick = { qtyText = CompoundUnitHelper.fmtCompact(qPreset) },
                                    label = { Text(CompoundUnitHelper.fmtCompact(qPreset), fontSize = 10.5.sp) }
                                )
                            }
                        }
                    }
                    if (lastPartyRateDetail != null) {
                        val dtShort = lastPartyRateDetail.date.takeLast(5)
                        AssistChip(
                            onClick = { rateText = fmtRateUpTo4(lastPartyRateDetail.rate); totalAdjustMsg = "" },
                            label = {
                                Text(
                                    "Last ${selectedParty?.name?.take(12)}: ₹${fmtCleanNum(lastPartyRateDetail.rate)} (${CompoundUnitHelper.fmtCompact(lastPartyRateDetail.qty)} ${lastPartyRateDetail.unit}, $dtShort)",
                                    fontSize = 10.5.sp,
                                    color = SuccessGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        )
                    } else if (lastPartyRate != null) {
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

    if (showBarcodeScanner) {
        BarcodeScannerSheet(
            title = "Scan Item Barcode",
            onCodeScanned = { codeScanned ->
                showBarcodeScanner = false
                val candidates = items.map { itm -> BarcodeItemCandidate(itm.id, itm.code, parseVariants(itm.variantsJson).map { v -> BarcodeVariantCandidate(v.name, v.barcode.orEmpty()) }) }
                val match = BarcodeLogic.resolveItemOrVariantBarcodeMatch(codeScanned, candidates)
                val hit = match?.let { m -> items.find { it.id == m.itemId } }
                if (hit != null && match != null) {
                    val vars = parseVariants(hit.variantsJson); val matchedVar = match.variantName.takeIf { it.isNotBlank() }?.let { vn -> vars.find { it.name.equals(vn, true) } }
                    matchedItem = hit; itemNameText = hit.name; unit = hit.unit.ifBlank { "Pcs" }
                    val isSaleDoc = type.startsWith("Sale") || type == "Delivery Challan" || type == "Quotation" || type == "Proforma Invoice" || type == "Sale Order"
                    val vRate = if (matchedVar != null && isSaleDoc) {
                        val pref = if (isWholesaleDefault && matchedVar.wholeRate > 0.0) matchedVar.wholeRate else matchedVar.rate
                        val alt = if (isWholesaleDefault && matchedVar.rate > 0.0) matchedVar.rate else matchedVar.wholeRate
                        when {
                            pref > 0.0 -> pref
                            alt > 0.0 -> alt
                            else -> defaultRateFor(hit)
                        }
                    } else {
                        defaultRateFor(hit)
                    }
                    rateText = fmtCleanNum(vRate); gstText = if (gstActive) fmtCleanNum(hit.gst) else "0"; hsnText = if (taxCfg.hsnSacEnabled && gstActive) hit.hsn else ""
                    val iMeta = AppPrefs.getItemMeta(context, hit.id); withTax = if (type.startsWith("Purchase")) iMeta.purchTaxIncl else iMeta.saleTaxIncl
                    if (iMeta.discOnSalePct > 0.0 && type.startsWith("Sale")) discPctText = fmtCleanNum(iMeta.discOnSalePct)
                    variantQtyMap.clear(); variantQtyTextMap.clear(); customSizeNames.clear()
                    if (matchedVar != null) { variantQtyMap[matchedVar.name] = 1.0; variantQtyTextMap[matchedVar.name] = "1"; qtyText = "1"; description = updateDescriptionWithVariantQtys(description, mapOf(matchedVar.name to 1.0)); Toast.makeText(context, "Matched: ${hit.name} (${matchedVar.name})", Toast.LENGTH_SHORT).show() }
                    else { qtyText = if (vars.isNotEmpty()) "0" else "1"; description = updateDescriptionWithVariantQtys(description, emptyMap()); Toast.makeText(context, "Matched: ${hit.name}", Toast.LENGTH_SHORT).show() }
                    totalAmountText = ""; totalAdjustMsg = ""; freeVariantName = ""; itemDropdownExpanded = false
                } else {
                    itemNameText = codeScanned
                    itemDropdownExpanded = true
                    Toast.makeText(context, "Code $codeScanned kisi item se match nahi hua", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showBarcodeScanner = false }
        )
    }
}
