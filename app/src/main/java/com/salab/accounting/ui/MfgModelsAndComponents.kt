package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import com.salab.accounting.data.GodownEntity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BankEntity
import com.salab.accounting.data.BomEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.NativeExportUtils
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*


data class BomMaterial(
    val itemId: Long,
    val name: String,
    val unit: String,
    val qty: Double,
    val rate: Double,
    val variantName: String? = null
)
data class BomExtraCost(
    val name: String,
    val amount: Double,
    val payMode: String? = null,
    val bankName: String? = null
)

internal val mfgGson = Gson()
private val bomMaterialListType = object : TypeToken<List<BomMaterial>>() {}.type
private val bomExtraCostListType = object : TypeToken<List<BomExtraCost>>() {}.type

fun parseBomMaterials(json: String): List<BomMaterial> = try {
    mfgGson.fromJson<List<BomMaterial>>(json, bomMaterialListType) ?: emptyList()
} catch (_: Exception) { emptyList() }

fun parseBomExtras(json: String): List<BomExtraCost> = try {
    mfgGson.fromJson<List<BomExtraCost>>(json, bomExtraCostListType) ?: emptyList()
} catch (_: Exception) { emptyList() }

internal fun fmtMfgNum(v: Double): String = AccountingEngine.formatQtyCompact4(v)

internal fun rmRateKey(m: BomMaterial): String =
    "${m.itemId}_${m.variantName?.trim().orEmpty().lowercase(Locale.US)}"

internal fun fmtMfgAmt(v: Double): String {
    return if (v % 1.0 == 0.0) "₹ %.0f".format(Locale.US, v)
    else "₹ %.2f".format(Locale.US, v)
}

internal fun sanitizeMfgDecimalInput(oldValue: String, newValue: String): String {
    val filtered = newValue.filter { it.isDigit() || it == '.' }
    if (filtered.count { it == '.' } > 1) return oldValue
    return cleanNumericTyping(oldValue, filtered)
}

internal val MfgPeachBg = Color(0xFFFFF4E6)

internal data class BomProductGroup(
    val key: String,
    val fgId: Long,
    val fgName: String,
    val unitLbl: String,
    val saleRate: Double,
    val boms: List<BomEntity>
)

internal fun bomGroupKey(fgId: Long, fgName: String): String =
    if (fgId > 0L) "id_$fgId" else "nm_${fgName.trim().lowercase(Locale.US)}"

internal fun isSelfRefMaterial(matItemId: Long, matName: String, fgItemId: Long?, fgItemName: String): Boolean {
    if (fgItemId != null && fgItemId > 0L && matItemId == fgItemId) return true
    val cleanFg = fgItemName.trim()
    val cleanMat = matName.trim()
    return cleanFg.isNotEmpty() && cleanMat.isNotEmpty() && cleanFg.equals(cleanMat, ignoreCase = true) && (fgItemId == null || fgItemId <= 0L || matItemId <= 0L)
}

internal fun groupBomsByProduct(
    boms: List<BomEntity>,
    items: List<ItemEntity>,
    query: String = "",
    prioritizeFgId: Long? = null,
    prioritizeKey: String? = null
): List<BomProductGroup> {
    if (boms.isEmpty()) return emptyList()
    val itemById = items.associateBy { it.id }
    val q = query.trim().lowercase(Locale.US)
    val grouped = linkedMapOf<String, MutableList<BomEntity>>()
    val names = mutableMapOf<String, String>()
    val fgIds = mutableMapOf<String, Long>()

    boms.forEach { b ->
        val canonicalName = itemById[b.fgId]?.name?.takeIf { it.isNotBlank() } ?: b.fgName.ifBlank { "Unnamed Product" }
        val key = bomGroupKey(b.fgId, canonicalName)
        val vLabel = b.variantName.trim().ifBlank { "Common" }
        val matches = q.isEmpty() ||
            canonicalName.lowercase(Locale.US).contains(q) ||
            b.fgName.lowercase(Locale.US).contains(q) ||
            vLabel.lowercase(Locale.US).contains(q)
        if (matches) {
            grouped.getOrPut(key) { mutableListOf() }.add(b)
            names.putIfAbsent(key, canonicalName)
            fgIds.putIfAbsent(key, b.fgId)
        }
    }

    return grouped.entries.map { (key, list) ->
        val fgId = fgIds[key] ?: 0L
        val fgItm = itemById[fgId]
        val sortedList = list.sortedWith { a, b ->
            val va = a.variantName.trim()
            val vb = b.variantName.trim()
            when {
                va.isEmpty() && vb.isEmpty() -> a.id.compareTo(b.id)
                va.isEmpty() -> -1
                vb.isEmpty() -> 1
                else -> {
                    val c = NativeExportUtils.compareSizeNames(va, vb)
                    if (c != 0) c else a.id.compareTo(b.id)
                }
            }
        }
        BomProductGroup(
            key = key,
            fgId = fgId,
            fgName = names[key] ?: "Unnamed Product",
            unitLbl = fgItm?.unit?.ifBlank { "Unit" } ?: "Unit",
            saleRate = fgItm?.saleRate ?: 0.0,
            boms = sortedList
        )
    }.sortedWith { g1, g2 ->
        val p1 = (prioritizeKey != null && g1.key == prioritizeKey) || (prioritizeFgId != null && prioritizeFgId > 0L && g1.fgId == prioritizeFgId)
        val p2 = (prioritizeKey != null && g2.key == prioritizeKey) || (prioritizeFgId != null && prioritizeFgId > 0L && g2.fgId == prioritizeFgId)
        when {
            p1 && !p2 -> -1
            !p1 && p2 -> 1
            else -> g1.fgName.compareTo(g2.fgName, ignoreCase = true)
        }
    }
}

internal data class ProdProductGroup(
    val key: String,
    val fgId: Long,
    val fgName: String,
    val unitLbl: String,
    val totalQty: Double,
    val totalCost: Double,
    val productions: List<ProductionEntity>
)

internal fun groupProductionsByProduct(
    productions: List<ProductionEntity>,
    items: List<ItemEntity>,
    query: String = ""
): List<ProdProductGroup> {
    if (productions.isEmpty()) return emptyList()
    val itemById = items.associateBy { it.id }
    val q = query.trim().lowercase(Locale.US)
    val grouped = linkedMapOf<String, MutableList<ProductionEntity>>()
    val names = mutableMapOf<String, String>()
    val fgIds = mutableMapOf<String, Long>()

    productions.forEach { p ->
        val canonicalName = itemById[p.fgId]?.name?.takeIf { it.isNotBlank() } ?: p.fgName.ifBlank { "Unnamed Product" }
        val key = bomGroupKey(p.fgId, canonicalName)
        val pv = AccountingEngine.parseProdVariant(p)
        val gdn = AccountingEngine.parseProdGodownName(p.note)
        val matches = q.isEmpty() ||
            canonicalName.lowercase(Locale.US).contains(q) ||
            p.fgName.lowercase(Locale.US).contains(q) ||
            pv.lowercase(Locale.US).contains(q) ||
            gdn.lowercase(Locale.US).contains(q) ||
            p.date.lowercase(Locale.US).contains(q)
        if (matches) {
            grouped.getOrPut(key) { mutableListOf() }.add(p)
            names.putIfAbsent(key, canonicalName)
            fgIds.putIfAbsent(key, p.fgId)
        }
    }

    return grouped.entries.map { (key, list) ->
        val fgId = fgIds[key] ?: 0L
        val fgItm = itemById[fgId]
        val sortedList = list.sortedWith(compareByDescending<ProductionEntity> { it.date }.thenByDescending { it.id })
        ProdProductGroup(
            key = key,
            fgId = fgId,
            fgName = names[key] ?: "Unnamed Product",
            unitLbl = fgItm?.unit?.ifBlank { "Unit" } ?: "Unit",
            totalQty = sortedList.sumOf { it.qtyProduced },
            totalCost = sortedList.sumOf { it.totalCost },
            productions = sortedList
        )
    }.sortedByDescending { grp ->
        val top = grp.productions.firstOrNull()
        "${top?.date.orEmpty()}_${top?.id?.toString()?.padStart(20, '0').orEmpty()}"
    }
}


// ---------- SHARED CLEAN CARDS & DIALOGS (MATCHING 1000179882.jpg & 1000179883.jpg!) ----------

@Composable
internal fun MfgRawMaterialCard(
    mat: BomMaterial,
    liveRateInfo: AccountingEngine.LiveRmRate? = null,
    isRateLocked: Boolean = false,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(mat.name.uppercase() + (mat.variantName?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark, lineHeight = 18.sp, modifier = Modifier.weight(1f).padding(end = 6.dp))
                IconButton(modifier = Modifier.size(38.dp), onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove RM", tint = TextMuted, modifier = Modifier.size(20.dp))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Qty Required", fontSize = 11.5.sp, color = TextMuted)
                    Text("${fmtMfgNum(mat.qty)} ${mat.unit}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Purchase Rate", fontSize = 11.5.sp, color = TextMuted)
                    Text(fmtMfgAmt(mat.rate), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Estimated Cost", fontSize = 11.5.sp, color = TextMuted)
                    Text(fmtMfgAmt(mat.qty * mat.rate), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                }
            }
            if (liveRateInfo != null && liveRateInfo.hasCostHistory && liveRateInfo.weightedAvgRate > 0.0) {
                val isAvg = kotlin.math.abs(mat.rate - liveRateInfo.weightedAvgRate) <= 0.01
                val isLatest = !isAvg && kotlin.math.abs(mat.rate - liveRateInfo.latestRate) <= 0.01
                val badgeText = when {
                    isRateLocked -> "Manual (Locked)  •  Avg: ${fmtMfgAmt(liveRateInfo.weightedAvgRate)}  •  Latest: ${fmtMfgAmt(liveRateInfo.latestRate)}"
                    isAvg && kotlin.math.abs(liveRateInfo.latestRate - liveRateInfo.weightedAvgRate) > 0.01 ->
                        "Moving Avg (Auto)  •  Latest: ${fmtMfgAmt(liveRateInfo.latestRate)}"
                    isAvg -> "Moving Avg (Auto)"
                    isLatest -> "Latest Purchase  •  Avg: ${fmtMfgAmt(liveRateInfo.weightedAvgRate)}"
                    else -> "Manual  •  Avg: ${fmtMfgAmt(liveRateInfo.weightedAvgRate)}  •  Latest: ${fmtMfgAmt(liveRateInfo.latestRate)}"
                }
                Text(
                    badgeText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isRateLocked) WarningOrange else if (isAvg) SuccessGreen else BrandBlue
                )
            }
        }
    }
}

@Composable
internal fun MfgExtraCostCard(
    extra: BomExtraCost,
    fallbackPayMode: String = "",
    fallbackBankName: String = "",
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val hasExplicit = !extra.payMode.isNullOrBlank()
    val effMode = if (hasExplicit || fallbackPayMode.isNotBlank()) {
        AccountingEngine.resolveExtraPayMode(extra, fallbackPayMode.ifBlank { "Cost Only" })
    } else ""
    val effBank = if (effMode == "Bank / UPI") {
        AccountingEngine.resolveExtraBankName(extra, fallbackBankName, fallbackPayMode.ifBlank { "Bank / UPI" })
    } else ""
    val (pillBg, pillFg, pillText) = when (effMode) {
        "Cash" -> Triple(SuccessLight, SuccessGreen, "Cash")
        "Bank / UPI" -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary,
            if (effBank.isNotBlank()) "Bank: $effBank" else "Bank / UPI"
        )
        "Cost Only" -> Triple(SurfaceTonal, Color(0xFF475569), "Cost Only")
        else -> Triple(SurfaceTonal, TextMuted, "Default on batch")
    }
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(extra.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark, lineHeight = 18.sp, modifier = Modifier.weight(1f).padding(end = 6.dp))
                IconButton(modifier = Modifier.size(38.dp), onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Cost", tint = TextMuted, modifier = Modifier.size(20.dp))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("Estimated Cost", fontSize = 11.5.sp, color = TextMuted)
                    Text(fmtMfgAmt(extra.amount), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                }
                Surface(color = pillBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        pillText,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddEditRawMaterialDialog(
    items: List<ItemEntity>,
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    existing: BomMaterial?,
    fgItemId: Long? = null,
    fgItemName: String = "",
    onDismiss: () -> Unit,
    onSave: (BomMaterial) -> Unit
) {
    fun bestRateFor(itm: ItemEntity?): Double {
        if (itm == null) return 0.0
        return AccountingEngine.resolveLiveRmRate(itm.id, itm.purchRate, "WEIGHTED_AVG", liveRmRates)
    }
    var selItem by remember(existing) {
        mutableStateOf(
            existing?.let { ex -> items.find { it.id == ex.itemId } } ?: items.firstOrNull()
        )
    }
    var showRmPicker by remember { mutableStateOf(false) }
    val selItemVariants = remember(selItem?.id) {
        selItem?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    val existingVar = existing?.variantName
    var selVariantName by remember(existing, selItem?.id) {
        mutableStateOf(
            when {
                !existingVar.isNullOrBlank() && selItem?.id == existing?.itemId -> existingVar
                selItemVariants.size == 1 -> selItemVariants.first().name
                else -> ""
            }
        )
    }
    var useSecUnit by remember(existing, selItem?.id) { mutableStateOf(false) }
    val hasSecUnit = selItem?.let { it.secUnit.isNotBlank() && it.conv.isFinite() && it.conv > 0.0 } == true
    val activeUnitLabel = if (useSecUnit && hasSecUnit) selItem?.secUnit.orEmpty() else (selItem?.unit ?: "Unit")
    var qtyText by remember(existing) { mutableStateOf(existing?.let { fmtMfgNum(it.qty) } ?: "1") }
    var rateText by remember(existing) {
        mutableStateOf(existing?.let { fmtMfgNum(it.rate) } ?: selItem?.let { fmtMfgNum(bestRateFor(it)) } ?: "0")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Raw Material" else "Edit Raw Material", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = selItem?.name ?: "Select Item",
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Raw Material Item") },
                        trailingIcon = { Icon(Icons.Default.Search, contentDescription = "Search Raw Material", tint = BrandBlue, modifier = Modifier.size(19.dp)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { showRmPicker = true }
                    )
                }
                val isSelfSelected = selItem?.let { isSelfRefMaterial(it.id, it.name, fgItemId, fgItemName) } == true
                if (isSelfSelected) {
                    Surface(
                        color = WarningOrange.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Warning: Yeh Finished Good khud Raw Material ke roop me selected hai (self-reference / circular stock)!",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDark,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                if (selItemVariants.isNotEmpty()) {
                    Text("RM Variant / Size (stock sync ke liye)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selItemVariants.size > 1) {
                            FilterChip(
                                selected = selVariantName.isBlank(),
                                onClick = { selVariantName = "" },
                                label = { Text("Common / Unassigned", fontSize = 10.5.sp) }
                            )
                        }
                        selItemVariants.forEach { v ->
                            FilterChip(
                                selected = selVariantName.equals(v.name, true),
                                onClick = { selVariantName = v.name },
                                label = { Text("${v.name} (${fmtMfgNum(v.stock)})", fontSize = 10.5.sp) }
                            )
                        }
                    }
                }
                val curItmSec = selItem
                if (curItmSec != null && hasSecUnit) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            "Entry Unit (1 ${curItmSec.unit} = ${fmtMfgNum(curItmSec.conv)} ${curItmSec.secUnit})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = BrandBlue
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !useSecUnit,
                                onClick = {
                                    if (useSecUnit) {
                                        val cq = AccountingEngine.parseFiniteDoubleOrNull(qtyText)
                                        val cr = AccountingEngine.parseFiniteDoubleOrNull(rateText)
                                        val (bq, br) = AccountingEngine.convertRmSecondaryToBase(cq ?: 0.0, cr ?: 0.0, curItmSec.conv, true)
                                        if (cq != null) qtyText = fmtMfgNum(bq)
                                        if (cr != null) rateText = fmtMfgNum(br)
                                        useSecUnit = false
                                    }
                                },
                                label = { Text(curItmSec.unit, fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = useSecUnit,
                                onClick = {
                                    if (!useSecUnit) {
                                        val cq = AccountingEngine.parseFiniteDoubleOrNull(qtyText)
                                        val cr = AccountingEngine.parseFiniteDoubleOrNull(rateText)
                                        if (cq != null) qtyText = fmtMfgNum(cq * curItmSec.conv)
                                        if (cr != null) rateText = fmtMfgNum(cr / curItmSec.conv)
                                        useSecUnit = true
                                    }
                                },
                                label = { Text(curItmSec.secUnit, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = sanitizeMfgDecimalInput(qtyText, it) },
                    label = { Text("Qty Required ($activeUnitLabel)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = sanitizeMfgDecimalInput(rateText, it) },
                    label = { Text("Purchase Rate (₹ / $activeUnitLabel)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                val liveInfo = selItem?.let { liveRmRates[it.id] }
                if (liveInfo != null && (liveInfo.latestRate > 0.0 || liveInfo.weightedAvgRate > 0.0)) {
                    val unitDiv = if (useSecUnit && curItmSec != null && hasSecUnit) curItmSec.conv else 1.0
                    val dispAvg = liveInfo.weightedAvgRate / unitDiv
                    val dispLatest = liveInfo.latestRate / unitDiv
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(
                            onClick = { rateText = fmtMfgNum(dispAvg) },
                            label = { Text("Avg: ${fmtMfgAmt(dispAvg)}/$activeUnitLabel", fontSize = 10.5.sp, color = SuccessGreen) }
                        )
                        AssistChip(
                            onClick = { rateText = fmtMfgNum(dispLatest) },
                            label = { Text("Latest: ${fmtMfgAmt(dispLatest)}/$activeUnitLabel", fontSize = 10.5.sp, color = BrandBlue) }
                        )
                    }
                }
                val qRawPrev = AccountingEngine.parseFiniteDoubleOrNull(qtyText) ?: 0.0
                val rRawPrev = AccountingEngine.parseFiniteDoubleOrNull(rateText) ?: 0.0
                if (useSecUnit && curItmSec != null && hasSecUnit && qRawPrev > 0.0) {
                    val (bQtyPrev, bRatePrev) = AccountingEngine.convertRmSecondaryToBase(qRawPrev, rRawPrev, curItmSec.conv, true)
                    Text(
                        "Saves as: ${fmtMfgNum(bQtyPrev)} ${curItmSec.unit} @ ${fmtMfgAmt(bRatePrev)}/${curItmSec.unit}",
                        fontSize = 10.5.sp,
                        color = TextMuted,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text("Estimated Cost: ${fmtMfgAmt(if ((qRawPrev * rRawPrev).isFinite()) qRawPrev * rRawPrev else 0.0)}", fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.sp)
            }
        },
        confirmButton = {
            val rmCtx = LocalContext.current
            Button(onClick = {
                val itm = selItem
                if (itm == null) {
                    Toast.makeText(rmCtx, "Raw Material select karein", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val q = AccountingEngine.parseFiniteDoubleOrNull(qtyText)
                if (q == null || q <= 0.0) {
                    Toast.makeText(rmCtx, "Valid Qty Required (> 0) dalein", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val r = if (rateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(rateText)
                if (r == null || r < 0.0) {
                    Toast.makeText(rmCtx, "Valid Purchase Rate (≥ 0) dalein", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val (baseQ, baseR) = AccountingEngine.convertRmSecondaryToBase(q, r, itm.conv, useSecUnit && hasSecUnit)
                if (!(q * r).isFinite() || !baseQ.isFinite() || !baseR.isFinite() || baseQ <= 0.0) {
                    Toast.makeText(rmCtx, "Converted qty/rate bahut zyada ya invalid hai", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                onSave(BomMaterial(itm.id, itm.name, itm.unit, baseQ, baseR, variantName = selVariantName.trim().takeIf { it.isNotBlank() }))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showRmPicker) {
        val rmSwitchCtx = LocalContext.current
        MfgItemSearchPickerDialog(
            title = "Select Raw Material",
            items = items,
            selectedItemId = selItem?.id,
            subtitleFor = { itm ->
                val dispRate = bestRateFor(itm)
                val vc = parseVariants(itm.variantsJson).size
                buildList {
                    add("Stk: ${fmtMfgNum(itm.stock)} ${itm.unit.ifBlank { "Unit" }}")
                    add("₹${fmtMfgNum(dispRate)}")
                    if (vc > 0) add("$vc Sizes")
                }.joinToString(" • ")
            },
            warningFor = { itm ->
                if (isSelfRefMaterial(itm.id, itm.name, fgItemId, fgItemName)) "Same as Finished Good (self-RM)"
                else null
            },
            onSelect = { itm ->
                val prevId = selItem?.id
                val wasSecUnit = useSecUnit
                selItem = itm
                rateText = fmtMfgNum(bestRateFor(itm))
                if (itm.id != prevId && wasSecUnit) {
                    qtyText = "1"
                    Toast.makeText(rmSwitchCtx, "Unit badalne par Qty 1 ${itm.unit.ifBlank { "Unit" }} par reset ho gayi", Toast.LENGTH_SHORT).show()
                }
                showRmPicker = false
            },
            onDismiss = { showRmPicker = false }
        )
    }
}

@Composable
internal fun MfgItemSearchPickerDialog(
    title: String,
    items: List<ItemEntity>,
    selectedItemId: Long?,
    subtitleFor: (ItemEntity) -> String,
    warningFor: ((ItemEntity) -> String?)? = null,
    onSelect: (ItemEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(items, query) {
        val q = query.trim()
        if (q.isEmpty()) items.sortedBy { it.name.lowercase(Locale.US) }
        else items.filter { itm ->
            itm.name.contains(q, ignoreCase = true) ||
                itm.hsn.contains(q, ignoreCase = true) ||
                itm.code.contains(q, ignoreCase = true)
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
                Text("${filtered.size}/${items.size}", fontSize = 11.5.sp, color = TextMuted)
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
                    placeholder = { Text("Search name, HSN, code...", fontSize = 13.sp) },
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
                            if (items.isEmpty()) "Abhi koi item add nahi hai." else "No item matched \"$query\"",
                            fontSize = 12.5.sp,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { itm ->
                            val isSel = itm.id == selectedItemId
                            val sub = subtitleFor(itm)
                            val warn = warningFor?.invoke(itm)
                            Surface(
                                color = if (isSel) BrandBlueLight else BgLight,
                                shape = RoundedCornerShape(10.dp),
                                border = if (isSel) BorderStroke(1.2.dp, BrandBlue) else null,
                                modifier = Modifier.fillMaxWidth().clickable { onSelect(itm) }
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        itm.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) BrandBlue else TextDark,
                                        maxLines = 2,
                                        lineHeight = 17.sp,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (sub.isNotBlank()) {
                                        Text(
                                            sub,
                                            fontSize = 10.5.sp,
                                            color = if (itm.stock <= 0.0) SaleRed else TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (!warn.isNullOrBlank()) {
                                        Text(
                                            "Warning: $warn",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = WarningOrange
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddEditExtraCostDialog(
    existing: BomExtraCost?,
    banks: List<BankEntity> = emptyList(),
    defaultPayMode: String = "Cash",
    defaultBankName: String = "",
    helperNote: String = "",
    onDismiss: () -> Unit,
    onSave: (BomExtraCost) -> Unit
) {
    val context = LocalContext.current
    var name by remember(existing) { mutableStateOf(existing?.name ?: "Labour Charge") }
    var amtText by remember(existing) { mutableStateOf(existing?.let { fmtMfgNum(it.amount) } ?: "") }
    var selMode by remember(existing, defaultPayMode) {
        val init = existing?.payMode?.takeIf { it in listOf("Cash", "Bank / UPI", "Cost Only") }
            ?: defaultPayMode.takeIf { it in listOf("Cash", "Bank / UPI", "Cost Only") }
            ?: "Cash"
        mutableStateOf(init)
    }
    val targetBankName = remember(existing, defaultBankName) {
        existing?.bankName?.trim().orEmpty().ifBlank { defaultBankName.trim() }
    }
    var selBank by remember(existing, defaultBankName) {
        mutableStateOf(
            if (targetBankName.isNotBlank()) banks.find { it.name.equals(targetBankName, true) }
            else banks.firstOrNull()
        )
    }
    LaunchedEffect(banks) {
        val cur = selBank
        selBank = if (cur != null) {
            banks.find { it.id == cur.id }
        } else if (targetBankName.isNotBlank()) {
            banks.find { it.name.equals(targetBankName, true) }
        } else {
            banks.firstOrNull()
        }
    }
    var bankMenuExp by remember { mutableStateOf(false) }

    val parsedAmt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Additional Cost" else "Edit Additional Cost", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Cost Name (e.g. Labour Charge)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amtText,
                    onValueChange = { amtText = sanitizeMfgDecimalInput(amtText, it) },
                    label = { Text("Estimated Cost (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = Color(0xFFF1F5F9))
                Text("Payment From", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "Cash" to "Cash",
                        "Bank / UPI" to "Bank / UPI",
                        "Cost Only" to "Cost Only"
                    ).forEach { (k, lbl) ->
                        FilterChip(
                            selected = selMode == k,
                            onClick = { selMode = k },
                            label = { Text(lbl, fontSize = 11.5.sp, fontWeight = if (selMode == k) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }
                if (selMode == "Bank / UPI") {
                    if (banks.isNotEmpty()) {
                        ExposedDropdownMenuBox(expanded = bankMenuExp, onExpandedChange = { bankMenuExp = !bankMenuExp }) {
                            OutlinedTextField(
                                value = selBank?.name ?: "Select Bank",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Paid From Bank Account *") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankMenuExp) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = bankMenuExp, onDismissRequest = { bankMenuExp = false }) {
                                banks.forEach { b ->
                                    DropdownMenuItem(text = { Text(b.name) }, onClick = { selBank = b; bankMenuExp = false })
                                }
                            }
                        }
                        if (selBank == null && targetBankName.isNotBlank() && banks.none { it.name.equals(targetBankName, true) }) {
                            Text(
                                "Purana bank \"$targetBankName\" delete ho chuka hai — naya bank account select karein.",
                                fontSize = 11.sp,
                                color = WarningOrange,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Text(
                            "Abhi koi Bank Account add nahi hai — Drawer → Bank Accounts me Bank add karein ya Cash chunein.",
                            fontSize = 11.sp,
                            color = SaleRed,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                val impactLine = when (selMode) {
                    "Cash" -> if (parsedAmt > 0.009) "Cash In-Hand se ${fmtMfgAmt(parsedAmt)} minus hoga." else "Manufacturing par Cash In-Hand se minus hoga."
                    "Bank / UPI" -> if (parsedAmt > 0.009) "${selBank?.name ?: "Selected Bank"} se ${fmtMfgAmt(parsedAmt)} minus hoga." else "Manufacturing par selected Bank se minus hoga."
                    else -> "Sirf Unit MFG Cost me judega — Cash/Bank kam nahi hoga."
                }
                Text(
                    impactLine,
                    fontSize = 11.sp,
                    color = if (selMode == "Bank / UPI" && banks.isEmpty()) SaleRed else if (selMode != "Cost Only") SuccessGreen else TextMuted,
                    fontWeight = if (selMode != "Cost Only") FontWeight.SemiBold else FontWeight.Normal
                )
                if (helperNote.isNotBlank()) {
                    Text(helperNote, fontSize = 10.sp, color = TextMuted)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val a = if (amtText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(amtText)
                if (name.isBlank() || a == null || a < 0.0) {
                    Toast.makeText(context, "Cost Name aur valid amount (≥ 0) dalein", Toast.LENGTH_SHORT).show()
                } else if (selMode == "Bank / UPI" && selBank == null) {
                    Toast.makeText(context, "Pehle Bank Account add/select karein ya Cash chunein", Toast.LENGTH_SHORT).show()
                } else {
                    onSave(
                        BomExtraCost(
                            name = name.trim(),
                            amount = a,
                            payMode = selMode,
                            bankName = if (selMode == "Bank / UPI") selBank?.name else null
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
