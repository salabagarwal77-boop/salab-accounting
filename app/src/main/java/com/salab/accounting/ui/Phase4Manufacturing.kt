package com.salab.accounting.ui

import android.widget.Toast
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

data class BomMaterial(val itemId: Long, val name: String, val unit: String, val qty: Double, val rate: Double)
data class BomExtraCost(val name: String, val amount: Double)

fun parseBomMaterials(json: String): List<BomMaterial> = try {
    val type = object : TypeToken<List<BomMaterial>>() {}.type
    Gson().fromJson<List<BomMaterial>>(json, type) ?: emptyList()
} catch (_: Exception) { emptyList() }

fun parseBomExtras(json: String): List<BomExtraCost> = try {
    val type = object : TypeToken<List<BomExtraCost>>() {}.type
    Gson().fromJson<List<BomExtraCost>>(json, type) ?: emptyList()
} catch (_: Exception) { emptyList() }

private fun fmtMfgNum(v: Double): String {
    return if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v)
    else "%.3f".format(Locale.US, v).trimEnd('0').trimEnd('.')
}

private fun fmtMfgAmt(v: Double): String {
    return if (v % 1.0 == 0.0) "₹ %.0f".format(Locale.US, v)
    else "₹ %.2f".format(Locale.US, v)
}

private val MfgPeachBg = Color(0xFFFFF4E6)

// ---------- MANUFACTURING HUB SHEET (BOM FORMULAS + HISTORY WITH EDIT & VARIANT!) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManufacturingSheet(
    firmId: Long,
    firm: FirmEntity? = null,
    items: List<ItemEntity>,
    boms: List<BomEntity>,
    productions: List<ProductionEntity>,
    banks: List<BankEntity> = emptyList(),
    txns: List<TxnEntity> = emptyList(),
    initialFgItemId: Long? = null,
    initialVariantName: String = "",
    startInProduce: Boolean = false,
    startInBomEditor: Boolean = false,
    initialEditingProd: ProductionEntity? = null,
    onBack: () -> Unit,
    onSaveBom: (BomEntity) -> Unit,
    onDeleteBom: (BomEntity) -> Unit,
    onDeduplicateBoms: (() -> Unit)? = null,
    onProduceBatch: (
        bom: BomEntity,
        qtyProduced: Double,
        matsBatch: List<BomMaterial>,
        extrasBatch: List<BomExtraCost>,
        date: String,
        variantName: String,
        payMode: String,
        bankName: String,
        note: String,
        alsoUpdateBom: Boolean
    ) -> Unit,
    onUpdateProduction: (
        oldProd: ProductionEntity,
        bom: BomEntity,
        qtyProduced: Double,
        matsBatch: List<BomMaterial>,
        extrasBatch: List<BomExtraCost>,
        date: String,
        variantName: String,
        payMode: String,
        bankName: String,
        note: String
    ) -> Unit,
    onDeleteProduction: (ProductionEntity) -> Unit
) {
    val context = LocalContext.current
    val openingRates = remember(items) {
        AppPrefs.getOpeningPurchRatesMap(context, items)
    }
    val liveRmRates = remember(items, txns, productions, openingRates) {
        AccountingEngine.computeRawMaterialCostRates(items, txns, productions, openingRates)
    }
    var selectedSubTab by remember { mutableStateOf("boms") }

    var showBomEditor by remember(startInBomEditor, initialFgItemId) { mutableStateOf(startInBomEditor) }
    var editingBom by remember { mutableStateOf<BomEntity?>(null) }
    var bomEditorPreselectFgId by remember(initialFgItemId) { mutableStateOf(initialFgItemId) }
    var bomEditorPreselectVariant by remember(initialVariantName) { mutableStateOf(initialVariantName) }

    var showProduceScreen by remember(startInProduce, initialEditingProd?.id) {
        mutableStateOf(startInProduce || initialEditingProd != null)
    }
    var producingBom by remember { mutableStateOf<BomEntity?>(null) }
    var producePreselectFgId by remember(initialFgItemId) { mutableStateOf(initialFgItemId) }
    var producePreselectVariant by remember(initialVariantName) { mutableStateOf(initialVariantName) }
    var editingProd by remember(initialEditingProd?.id) { mutableStateOf<ProductionEntity?>(initialEditingProd) }
    var deletingProd by remember { mutableStateOf<ProductionEntity?>(null) }
    var deletingBom by remember { mutableStateOf<BomEntity?>(null) }

    if (showBomEditor) {
        BomFormulaEditorScreen(
            firmId = firmId,
            items = items,
            allBoms = boms,
            liveRmRates = liveRmRates,
            existingBom = editingBom,
            preselectFgId = bomEditorPreselectFgId,
            preselectVariant = bomEditorPreselectVariant,
            onBack = {
                showBomEditor = false
                editingBom = null
                if (startInBomEditor) onBack()
            },
            onDelete = editingBom?.let { target ->
                {
                    onDeleteBom(target)
                    showBomEditor = false
                    editingBom = null
                    if (startInBomEditor) onBack()
                }
            },
            onSave = { savedBom ->
                onSaveBom(savedBom)
                Toast.makeText(context, if (editingBom == null) "BOM Formula Saved!" else "BOM Formula Updated!", Toast.LENGTH_SHORT).show()
                showBomEditor = false
                editingBom = null
                if (startInBomEditor) onBack()
            }
        )
        return
    }

    if (showProduceScreen) {
        ManufacturingProduceScreen(
            firmId = firmId,
            firm = firm,
            items = items,
            boms = boms,
            liveRmRates = liveRmRates,
            banks = banks,
            initialBom = producingBom,
            initialFgItemId = producePreselectFgId ?: producingBom?.fgId ?: editingProd?.fgId,
            initialVariantName = producePreselectVariant.ifBlank { producingBom?.variantName ?: "" },
            editingProduction = editingProd,
            onBack = {
                showProduceScreen = false
                producingBom = null
                editingProd = null
                if (startInProduce || initialEditingProd != null) onBack()
            },
            onEditBomFormula = { fgId, vName, matchBom ->
                showProduceScreen = false
                producingBom = null
                editingProd = null
                editingBom = matchBom
                bomEditorPreselectFgId = fgId
                bomEditorPreselectVariant = vName
                showBomEditor = true
            },
            onConfirmProduce = { bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoSaveBom ->
                val curEdit = editingProd
                if (curEdit != null) {
                    onUpdateProduction(curEdit, bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note)
                    Toast.makeText(context, "Manufacturing Batch Updated!", Toast.LENGTH_SHORT).show()
                } else {
                    onProduceBatch(bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoSaveBom)
                }
                showProduceScreen = false
                producingBom = null
                editingProd = null
                if (startInProduce || initialEditingProd != null) onBack()
            }
        )
        return
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("Manufacturing & BOM", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    TextButton(onClick = {
                        if (items.isEmpty()) {
                            Toast.makeText(context, "Pehle Items tab me Finished Good aur Raw Materials add karein", Toast.LENGTH_SHORT).show()
                        } else {
                            editingBom = null
                            bomEditorPreselectFgId = null
                            bomEditorPreselectVariant = ""
                            showBomEditor = true
                        }
                    }) {
                        Icon(Icons.Default.Add, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                        Text("Formula", color = BrandBlue, fontWeight = FontWeight.Bold)
                    }
                }
            )
        },
        floatingActionButton = {
            if (items.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    containerColor = SaleRed,
                    contentColor = Color.White,
                    onClick = {
                        producingBom = boms.firstOrNull()
                        producePreselectFgId = boms.firstOrNull()?.fgId ?: items.first().id
                        producePreselectVariant = boms.firstOrNull()?.variantName ?: ""
                        editingProd = null
                        showProduceScreen = true
                    }
                ) {
                    Icon(Icons.Default.PrecisionManufacturing, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Manufacture", fontWeight = FontWeight.Bold)
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabPill("BOM Formulas (${boms.size})", selectedSubTab == "boms", Modifier.weight(1f)) { selectedSubTab = "boms" }
                TabPill("History (${productions.size})", selectedSubTab == "history", Modifier.weight(1f)) { selectedSubTab = "history" }
            }
            Spacer(Modifier.height(10.dp))

            if (selectedSubTab == "boms") {
                val duplicateBoms = remember(boms) { AccountingEngine.findDuplicateBoms(boms) }
                if (boms.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Koi BOM formula nahi hai. Upar '+ Formula' dabayein.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (duplicateBoms.isNotEmpty() && onDeduplicateBoms != null) {
                            item(key = "dup_bom_banner") {
                                Surface(
                                    color = WarningOrange.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${duplicateBoms.size} duplicate variant BOM mile",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = WarningOrange,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            onClick = onDeduplicateBoms
                                        ) {
                                            Text("Clean Duplicates", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = SaleRed)
                                        }
                                    }
                                }
                            }
                        }
                        items(boms, key = { it.id }) { b ->
                            val mats = parseBomMaterials(b.materialsJson)
                            val extras = parseBomExtras(b.extraListJson)
                            val batchCost = mats.sumOf { it.qty * it.rate } + extras.sumOf { it.amount }
                            val unitCost = if (b.outQty > 0) batchCost / b.outQty else batchCost
                            val liveBatchCost = mats.sumOf { m ->
                                val lr = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates)
                                m.qty * lr
                            } + extras.sumOf { it.amount }
                            val liveUnitCost = if (b.outQty > 0) liveBatchCost / b.outQty else liveBatchCost
                            val fgItm = items.find { it.id == b.fgId }
                            val unitLbl = fgItm?.unit ?: "Unit"
                            Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(b.fgName, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                                Surface(
                                                    color = if (b.variantName.isNotBlank()) BrandBlueLight else BgLight,
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        if (b.variantName.isNotBlank()) b.variantName else "Common",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (b.variantName.isNotBlank()) BrandBlue else TextMuted,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                "Out: ${fmtMfgNum(b.outQty)} $unitLbl • ${mats.size} RM • ${extras.size} Add. Cost",
                                                fontSize = 11.sp,
                                                color = TextMuted
                                            )
                                            Text(
                                                "Batch: ${fmtMfgAmt(batchCost)}  •  Unit Cost: ${fmtMfgAmt(unitCost)}",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = SuccessGreen
                                            )
                                            if (kotlin.math.abs(liveUnitCost - unitCost) > 0.01) {
                                                val saleR = fgItm?.saleRate ?: 0.0
                                                val marginStr = if (saleR > 0.0) " • Est. Margin: ${fmtMfgAmt(saleR - liveUnitCost)}" else ""
                                                Text(
                                                    "Avg RM Cost: ${fmtMfgAmt(liveUnitCost)} / $unitLbl$marginStr",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = BrandBlue
                                                )
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(modifier = Modifier.size(34.dp), onClick = {
                                                producingBom = b
                                                producePreselectFgId = b.fgId
                                                producePreselectVariant = b.variantName
                                                editingProd = null
                                                showProduceScreen = true
                                            }) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = "Manufacture", tint = SuccessGreen)
                                            }
                                            IconButton(modifier = Modifier.size(34.dp), onClick = {
                                                editingBom = b
                                                bomEditorPreselectFgId = b.fgId
                                                bomEditorPreselectVariant = b.variantName
                                                showBomEditor = true
                                            }) {
                                                Icon(Icons.Default.Edit, contentDescription = "Edit Formula", tint = BrandBlue, modifier = Modifier.size(19.dp))
                                            }
                                            IconButton(modifier = Modifier.size(34.dp), onClick = { deletingBom = b }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed, modifier = Modifier.size(19.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (productions.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Abhi koi production entry nahi hui.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(productions, key = { it.id }) { p ->
                            val oh = AccountingEngine.parseProdOverhead(p)
                            val pv = AccountingEngine.parseProdVariant(p)
                            val payM = AccountingEngine.parseProdPayMode(p)
                            Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                "${p.fgName} (+${fmtMfgNum(p.qtyProduced)})",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                color = TextDark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (pv.isNotBlank()) {
                                                Surface(color = BrandBlueLight, shape = RoundedCornerShape(6.dp)) {
                                                    Text(pv, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = BrandBlue, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                }
                                            }
                                        }
                                        Text(
                                            "${formatDisplayDateSlash(p.date)} • Unit: ${fmtMfgAmt(p.unitCost)}${if (oh > 0.01) " • OH: ${fmtMfgAmt(oh)}" else ""}${if (payM != "Cost Only") " ($payM)" else ""}",
                                            fontSize = 11.sp,
                                            color = TextMuted
                                        )
                                        Text("Total: ${fmtMfgAmt(p.totalCost)}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = SuccessGreen)
                                    }
                                    Row {
                                        IconButton(modifier = Modifier.size(34.dp), onClick = {
                                            val fgMatch = items.find { it.id == p.fgId }
                                            val bomMatch = boms.find { it.id == p.bomId }
                                            NativeExportUtils.generateProductionSlipPdf(context, firm, p, fgMatch, bomMatch)
                                        }) {
                                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Production Slip PDF", tint = SuccessGreen, modifier = Modifier.size(19.dp))
                                        }
                                        IconButton(modifier = Modifier.size(34.dp), onClick = {
                                            editingProd = p
                                            producingBom = boms.find { it.id == p.bomId }
                                            producePreselectFgId = p.fgId
                                            producePreselectVariant = pv
                                            showProduceScreen = true
                                        }) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit Batch", tint = BrandBlue, modifier = Modifier.size(19.dp))
                                        }
                                        IconButton(modifier = Modifier.size(34.dp), onClick = { deletingProd = p }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Rollback Production", tint = SaleRed, modifier = Modifier.size(19.dp))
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

    deletingBom?.let { b ->
        AlertDialog(
            onDismissRequest = { deletingBom = null },
            title = { Text("Delete BOM Formula?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("\"${b.fgName}${if (b.variantName.isNotBlank()) " (${b.variantName})" else ""}\" formula delete hoga. Purani production history safe rahegi.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                    onDeleteBom(b)
                    deletingBom = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingBom = null }) { Text("Cancel") } }
        )
    }

    deletingProd?.let { prod ->
        val pv = AccountingEngine.parseProdVariant(prod)
        AlertDialog(
            onDismissRequest = { deletingProd = null },
            title = { Text("Delete & Rollback Batch?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("${prod.fgName}${if (pv.isNotBlank()) " ($pv)" else ""} (+${fmtMfgNum(prod.qtyProduced)}) reverse hoga: Finished Good stock ghatega aur saare Raw Materials wapas add ho jayenge.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        onDeleteProduction(prod)
                        deletingProd = null
                    }
                ) { Text("Rollback & Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingProd = null }) { Text("Cancel") } }
        )
    }
}

// ---------- FULL-SCREEN CREATE / EDIT BOM FORMULA SCREEN (VARIANT-WISE + COPY SHORTCUT!) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BomFormulaEditorScreen(
    firmId: Long,
    items: List<ItemEntity>,
    allBoms: List<BomEntity>,
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    existingBom: BomEntity? = null,
    preselectFgId: Long? = null,
    preselectVariant: String = "",
    onBack: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (BomEntity) -> Unit
) {
    val context = LocalContext.current
    var selectedFg by remember(existingBom?.id, preselectFgId) {
        mutableStateOf(
            existingBom?.let { eb -> items.find { it.id == eb.fgId } }
                ?: preselectFgId?.let { id -> items.find { it.id == id } }
                ?: items.firstOrNull()
        )
    }
    var fgExp by remember { mutableStateOf(false) }

    val fgVariants = remember(selectedFg?.id) {
        selectedFg?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    var selectedVariant by remember(existingBom?.id, preselectVariant, selectedFg?.id) {
        mutableStateOf(
            when {
                existingBom != null && existingBom.fgId == selectedFg?.id -> existingBom.variantName
                preselectVariant.isNotBlank() -> preselectVariant
                else -> ""
            }
        )
    }

    val matchedExistingBom = remember(allBoms, selectedFg?.id, selectedVariant) {
        val fgId = selectedFg?.id ?: return@remember null
        val cleanV = selectedVariant.trim()
        allBoms.find { it.fgId == fgId && it.variantName.trim().equals(cleanV, ignoreCase = true) }
    }
    val effectiveTargetBom = existingBom ?: matchedExistingBom

    var outQtyText by remember(existingBom?.id) { mutableStateOf(existingBom?.let { fmtMfgNum(it.outQty) } ?: "1") }

    val mats = remember(existingBom?.id) {
        mutableStateListOf<BomMaterial>().apply {
            existingBom?.let { addAll(parseBomMaterials(it.materialsJson)) }
        }
    }
    val extras = remember(existingBom?.id) {
        mutableStateListOf<BomExtraCost>().apply {
            existingBom?.let { addAll(parseBomExtras(it.extraListJson)) }
        }
    }

    fun applyBomIntoEditor(b: BomEntity?) {
        if (b != null) {
            outQtyText = fmtMfgNum(b.outQty)
            mats.clear(); mats.addAll(parseBomMaterials(b.materialsJson))
            extras.clear(); extras.addAll(parseBomExtras(b.extraListJson))
        } else {
            outQtyText = "1"
            mats.clear()
            extras.clear()
        }
    }

    LaunchedEffect(existingBom?.id, preselectFgId, preselectVariant) {
        if (existingBom == null) {
            val fgId = selectedFg?.id
            if (fgId != null) {
                val hit = allBoms.find { it.fgId == fgId && it.variantName.trim().equals(selectedVariant.trim(), true) }
                if (hit != null) applyBomIntoEditor(hit)
            }
        }
    }

    var showAddRmDialog by remember { mutableStateOf(false) }
    var editingRmIdx by remember { mutableStateOf<Int?>(null) }
    var showAddExtraDialog by remember { mutableStateOf(false) }
    var editingExtraIdx by remember { mutableStateOf<Int?>(null) }
    var showCopyFromMenu by remember { mutableStateOf(false) }

    val rmCostSum = mats.sumOf { it.qty * it.rate }
    val exCostSum = extras.sumOf { it.amount }
    val totalBatchCost = rmCostSum + exCostSum
    val outQtyVal = (outQtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(0.001)
    val unitCost = totalBatchCost / outQtyVal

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
                        if (effectiveTargetBom == null) "New BOM Formula" else "Edit BOM Formula",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                },
                actions = {
                    if (allBoms.isNotEmpty()) {
                        Box {
                            TextButton(onClick = { showCopyFromMenu = true }) {
                                Text("Copy BOM", color = BrandBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            DropdownMenu(expanded = showCopyFromMenu, onDismissRequest = { showCopyFromMenu = false }) {
                                allBoms.filter { it.id != existingBom?.id }.forEach { other ->
                                    DropdownMenuItem(
                                        text = { Text("${other.fgName}${if (other.variantName.isNotBlank()) " (${other.variantName})" else ""}") },
                                        onClick = {
                                            showCopyFromMenu = false
                                            mats.clear(); mats.addAll(parseBomMaterials(other.materialsJson))
                                            extras.clear(); extras.addAll(parseBomExtras(other.extraListJson))
                                            outQtyText = fmtMfgNum(other.outQty)
                                            Toast.makeText(context, "Copied formula!", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }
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
                            .clickable { if (onDelete != null) onDelete() else onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (onDelete != null) "Delete" else "Cancel",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = if (onDelete != null) SaleRed else TextDark
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.4f)
                            .fillMaxHeight()
                            .background(BrandBlue)
                            .clickable {
                                val fg = selectedFg
                                if (fg == null) {
                                    Toast.makeText(context, "Finished Good select karein", Toast.LENGTH_SHORT).show()
                                } else {
                                    val targetId = if (existingBom != null && existingBom.fgId == fg.id && existingBom.variantName.trim().equals(selectedVariant.trim(), true)) {
                                        existingBom.id
                                    } else {
                                        matchedExistingBom?.id ?: existingBom?.id ?: AccountingEngine.nextId()
                                    }
                                    onSave(
                                        BomEntity(
                                            id = targetId,
                                            firmId = firmId,
                                            fgId = fg.id,
                                            fgName = fg.name,
                                            variantName = selectedVariant.trim(),
                                            outQty = outQtyVal,
                                            materialsJson = Gson().toJson(mats.toList()),
                                            extraListJson = Gson().toJson(extras.toList())
                                        )
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (effectiveTargetBom == null) "Save Formula" else "Update Formula", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Finished Good & Variant Card
            Surface(color = Color.White, shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExposedDropdownMenuBox(expanded = fgExp, onExpandedChange = { fgExp = !fgExp }) {
                        OutlinedTextField(
                            value = selectedFg?.name ?: "Select Finished Good",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Finished Good Item *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fgExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = fgExp, onDismissRequest = { fgExp = false }) {
                            items.forEach { itm ->
                                DropdownMenuItem(
                                    text = { Text(itm.name) },
                                    onClick = {
                                        selectedFg = itm
                                        selectedVariant = ""
                                        fgExp = false
                                        if (existingBom == null) {
                                            val hit = allBoms.find { it.fgId == itm.id && it.variantName.isBlank() }
                                            applyBomIntoEditor(hit)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    if (fgVariants.isNotEmpty()) {
                        Text("Variant / Size (har variant ka sirf 1 BOM formula rahega)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val hasCommonBom = allBoms.any { it.fgId == selectedFg?.id && it.variantName.isBlank() }
                            FilterChip(
                                selected = selectedVariant.isBlank(),
                                onClick = {
                                    selectedVariant = ""
                                    if (existingBom == null) {
                                        val exact = allBoms.find { it.fgId == selectedFg?.id && it.variantName.isBlank() }
                                        applyBomIntoEditor(exact)
                                    }
                                },
                                label = { Text(if (hasCommonBom) "Common / All ✓" else "Common / All", fontSize = 11.5.sp) }
                            )
                            fgVariants.forEach { v ->
                                val hasVarBom = allBoms.any { it.fgId == selectedFg?.id && it.variantName.trim().equals(v.name.trim(), true) }
                                FilterChip(
                                    selected = selectedVariant.equals(v.name, true),
                                    onClick = {
                                        selectedVariant = v.name
                                        val exact = allBoms.find { it.fgId == selectedFg?.id && it.variantName.trim().equals(v.name.trim(), true) }
                                        if (existingBom == null || exact != null) {
                                            applyBomIntoEditor(exact)
                                        }
                                    },
                                    label = { Text(if (hasVarBom) "${v.name} ✓" else v.name, fontSize = 11.5.sp) }
                                )
                            }
                        }
                    }
                    if (matchedExistingBom != null && (existingBom == null || existingBom.id != matchedExistingBom.id)) {
                        Surface(color = BrandBlueLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Is item + variant ka BOM pehle se bana hai — Save karne par wahi formula update hoga (duplicate nahi banega).",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BrandBlue,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = outQtyText,
                        onValueChange = { outQtyText = it },
                        label = { Text("Output Quantity (${selectedFg?.unit ?: "Unit"})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Warm Summary Banner (matches 1000179882.jpg)
            Surface(color = MfgPeachBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Raw Materials", fontSize = 11.sp, color = TextMuted)
                            Text(fmtMfgAmt(rmCostSum), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        }
                        Text("+", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Additional Cost", fontSize = 11.sp, color = TextMuted)
                            Text(fmtMfgAmt(exCostSum), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        }
                        Text("=", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("Total Cost", fontSize = 11.sp, color = TextMuted)
                            Text(fmtMfgAmt(totalBatchCost), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                        }
                    }
                    Text("Unit Cost: ${fmtMfgAmt(unitCost)} / ${selectedFg?.unit ?: "Unit"}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = SuccessGreen)
                    if (mats.isNotEmpty() && liveRmRates.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            AssistChip(
                                onClick = {
                                    val updated = mats.map { m ->
                                        m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates))
                                    }
                                    mats.clear()
                                    mats.addAll(updated)
                                    Toast.makeText(context, "BOM rates synced to Moving Avg Rate", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("Sync Avg Rate", fontSize = 10.5.sp) }
                            )
                            AssistChip(
                                onClick = {
                                    val updated = mats.map { m ->
                                        m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "LATEST", liveRmRates))
                                    }
                                    mats.clear()
                                    mats.addAll(updated)
                                    Toast.makeText(context, "BOM rates synced to Latest Purchase Rate", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("Latest Rate", fontSize = 10.5.sp) }
                            )
                        }
                    }
                }
            }

            // Raw Material Cards
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Raw Material (${mats.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                    Text("For ${fmtMfgNum(outQtyVal)} ${selectedFg?.unit ?: "Unit"} ${selectedFg?.name ?: ""}${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(
                    color = BrandBlueLight,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clickable { editingRmIdx = null; showAddRmDialog = true }
                ) {
                    Text("+ Add More", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }

            if (mats.isEmpty()) {
                Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Koi raw material add nahi hai. '+ Add More' dabayein.", fontSize = 12.sp, color = TextMuted, modifier = Modifier.padding(16.dp))
                }
            } else {
                mats.forEachIndexed { idx, m ->
                    MfgRawMaterialCard(
                        mat = m,
                        onEdit = { editingRmIdx = idx; showAddRmDialog = true },
                        onDelete = { mats.removeAt(idx) }
                    )
                }
            }

            // Additional Cost Cards
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Additional Cost (${extras.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                    Text("For ${fmtMfgNum(outQtyVal)} ${selectedFg?.unit ?: "Unit"} ${selectedFg?.name ?: ""}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(
                    color = BrandBlueLight,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clickable { editingExtraIdx = null; showAddExtraDialog = true }
                ) {
                    Text("+ Add More", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }

            if (extras.isEmpty()) {
                Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Labour, Stitching ya Packing jaisi additional cost '+ Add More' se add karein.", fontSize = 12.sp, color = TextMuted, modifier = Modifier.padding(16.dp))
                }
            } else {
                extras.forEachIndexed { idx, ex ->
                    MfgExtraCostCard(
                        extra = ex,
                        onEdit = { editingExtraIdx = idx; showAddExtraDialog = true },
                        onDelete = { extras.removeAt(idx) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showAddRmDialog) {
        AddEditRawMaterialDialog(
            items = items,
            liveRmRates = liveRmRates,
            existing = editingRmIdx?.let { mats.getOrNull(it) },
            onDismiss = { showAddRmDialog = false; editingRmIdx = null },
            onSave = { updated ->
                val idx = editingRmIdx
                if (idx != null && idx in mats.indices) mats[idx] = updated else mats.add(updated)
                showAddRmDialog = false
                editingRmIdx = null
            }
        )
    }

    if (showAddExtraDialog) {
        AddEditExtraCostDialog(
            existing = editingExtraIdx?.let { extras.getOrNull(it) },
            onDismiss = { showAddExtraDialog = false; editingExtraIdx = null },
            onSave = { updated ->
                val idx = editingExtraIdx
                if (idx != null && idx in extras.indices) extras[idx] = updated else extras.add(updated)
                showAddExtraDialog = false
                editingExtraIdx = null
            }
        )
    }
}

// ---------- FULL-SCREEN MANUFACTURING PRODUCE / EDIT BATCH SCREEN (MATCHES 1000179882.jpg & 1000179883.jpg!) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManufacturingProduceScreen(
    firmId: Long,
    firm: FirmEntity? = null,
    items: List<ItemEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    initialBom: BomEntity? = null,
    initialFgItemId: Long? = null,
    initialVariantName: String = "",
    editingProduction: ProductionEntity? = null,
    onBack: () -> Unit,
    onEditBomFormula: (fgId: Long, variantName: String, matchingBom: BomEntity?) -> Unit,
    onConfirmProduce: (
        bom: BomEntity,
        qtyProduced: Double,
        matsBatch: List<BomMaterial>,
        extrasBatch: List<BomExtraCost>,
        date: String,
        variantName: String,
        payMode: String,
        bankName: String,
        note: String,
        alsoUpdateBom: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var pendingRmWarning by remember { mutableStateOf<Pair<List<String>, () -> Unit>?>(null) }

    var selectedFg by remember(editingProduction?.id, initialFgItemId, initialBom?.id) {
        mutableStateOf(
            editingProduction?.let { ep -> items.find { it.id == ep.fgId } }
                ?: initialBom?.let { b -> items.find { it.id == b.fgId } }
                ?: initialFgItemId?.let { id -> items.find { it.id == id } }
                ?: items.firstOrNull()
        )
    }
    var fgExp by remember { mutableStateOf(false) }

    val fgVariants = remember(selectedFg?.id) {
        selectedFg?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    var selectedVariant by remember(editingProduction?.id, selectedFg?.id, initialVariantName) {
        mutableStateOf(
            when {
                editingProduction != null -> AccountingEngine.parseProdVariant(editingProduction)
                initialVariantName.isNotBlank() -> initialVariantName
                fgVariants.isNotEmpty() -> fgVariants.first().name
                else -> ""
            }
        )
    }

    fun pickMatchingBom(fgId: Long?, vName: String): BomEntity? {
        if (fgId == null) return null
        val cands = boms.filter { it.fgId == fgId }
        val cleanV = vName.trim()
        return if (cleanV.isNotBlank()) {
            // Strict exact variant match only — never mix Common/All or another variant's BOM!
            cands.find { it.variantName.trim().equals(cleanV, true) }
        } else {
            cands.find { it.variantName.isBlank() } ?: cands.firstOrNull()
        }
    }

    var activeBom by remember(editingProduction?.id, selectedFg?.id, selectedVariant, boms.size) {
        mutableStateOf(
            if (editingProduction != null) boms.find { it.id == editingProduction.bomId } ?: pickMatchingBom(selectedFg?.id, selectedVariant)
            else if (initialBom != null && initialBom.fgId == selectedFg?.id && initialBom.variantName.trim().equals(selectedVariant.trim(), true)) initialBom
            else pickMatchingBom(selectedFg?.id, selectedVariant)
        )
    }

    var qtyText by remember(editingProduction?.id) {
        mutableStateOf(
            editingProduction?.let { fmtMfgNum(it.qtyProduced) }
                ?: activeBom?.let { fmtMfgNum(it.outQty) }
                ?: "1"
        )
    }
    var dateIso by remember(editingProduction?.id) {
        mutableStateOf(editingProduction?.date?.ifBlank { today } ?: today)
    }
    var unit by remember(selectedFg?.id) { mutableStateOf(selectedFg?.unit?.ifBlank { "Box" } ?: "Box") }
    var payMode by remember(editingProduction?.id) {
        mutableStateOf(editingProduction?.let { AccountingEngine.parseProdPayMode(it) } ?: "Cost Only")
    }
    var payModeTouched by remember(editingProduction?.id) { mutableStateOf(editingProduction != null) }
    var selectedBank by remember(editingProduction?.id, banks.size) {
        val savedBank = editingProduction?.let { AccountingEngine.parseProdBankName(it) } ?: ""
        mutableStateOf(banks.find { it.name.equals(savedBank, true) } ?: banks.firstOrNull())
    }
    var bankExp by remember { mutableStateOf(false) }
    var alsoUpdateBom by remember { mutableStateOf(false) }
    var rmRateMode by remember(editingProduction?.id) {
        mutableStateOf(if (editingProduction != null) "SAVED" else "WEIGHTED_AVG")
    }

    // Per-unit raw materials & extras so changing Manufacturing Quantity scales every card live!
    var baseOutQty by remember { mutableStateOf(1.0) }
    val baseMats = remember { mutableStateListOf<BomMaterial>() }
    val baseExtras = remember { mutableStateListOf<BomExtraCost>() }

    fun loadFromBom(bom: BomEntity?) {
        baseMats.clear()
        baseExtras.clear()
        if (bom != null) {
            baseOutQty = bom.outQty.coerceAtLeast(0.001)
            val parsedMats = parseBomMaterials(bom.materialsJson).map { m ->
                if (rmRateMode == "LATEST" || rmRateMode == "WEIGHTED_AVG") {
                    m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, rmRateMode, liveRmRates))
                } else m
            }
            baseMats.addAll(parsedMats)
            baseExtras.addAll(parseBomExtras(bom.extraListJson))
        } else {
            baseOutQty = 1.0
        }
        if (!payModeTouched) {
            payMode = if (baseExtras.any { it.amount > 0.005 }) "Cash" else "Cost Only"
        }
    }

    LaunchedEffect(editingProduction?.id, selectedFg?.id, selectedVariant, boms.size) {
        if (editingProduction != null) {
            val savedMats = AccountingEngine.parseProdMatsSnapshot(editingProduction)
            val savedExtras = AccountingEngine.parseProdExtrasSnapshot(editingProduction)
            if (savedMats.isNotEmpty() || savedExtras.isNotEmpty()) {
                baseOutQty = editingProduction.qtyProduced.coerceAtLeast(0.001)
                baseMats.clear(); baseMats.addAll(savedMats)
                baseExtras.clear(); baseExtras.addAll(savedExtras)
            } else {
                loadFromBom(activeBom)
            }
        } else {
            val matched = pickMatchingBom(selectedFg?.id, selectedVariant)
            activeBom = matched
            loadFromBom(matched)
        }
    }

    var showRmDialog by remember { mutableStateOf(false) }
    var editingRmIdx by remember { mutableStateOf<Int?>(null) }
    var showExtraDialog by remember { mutableStateOf(false) }
    var editingExtraIdx by remember { mutableStateOf<Int?>(null) }

    val qtyProducedVal = qtyText.toDoubleOrNull() ?: 0.0
    val displayFactor = if (qtyProducedVal > 0.0) qtyProducedVal / baseOutQty else 1.0
    val scaledMats = baseMats.map { m -> m.copy(qty = m.qty * displayFactor) }
    val scaledExtras = baseExtras.map { ex -> ex.copy(amount = ex.amount * displayFactor) }

    val rmTotalCost = scaledMats.sumOf { it.qty * it.rate }
    val exTotalCost = scaledExtras.sumOf { it.amount }
    val grandTotalCost = rmTotalCost + exTotalCost
    val unitCostVal = if (qtyProducedVal > 0.0) grandTotalCost / qtyProducedVal else grandTotalCost

    Scaffold(
        containerColor = Color(0xFFF3F6FA),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                },
                title = {
                    Text(
                        if (editingProduction != null) "Edit Manufacturing" else "Manufacturing",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = TextDark
                    )
                },
                actions = {
                    editingProduction?.let { ep ->
                        IconButton(onClick = {
                            NativeExportUtils.shareProductionSlipText(context, firm, ep, selectedFg, activeBom)
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share Production Slip", tint = SuccessGreen)
                        }
                        IconButton(onClick = {
                            NativeExportUtils.generateProductionSlipPdf(context, firm, ep, selectedFg, activeBom)
                        }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Production Slip PDF", tint = BrandBlue)
                        }
                    }
                    selectedFg?.let { fg ->
                        IconButton(onClick = { onEditBomFormula(fg.id, selectedVariant, activeBom) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit BOM Formula", tint = BrandBlue)
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    onClick = {
                        val fg = selectedFg
                        if (fg == null) {
                            Toast.makeText(context, "Finished Good select karein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (qtyProducedVal <= 0.0) {
                            Toast.makeText(context, "Manufacturing Quantity enter karein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (fgVariants.isNotEmpty() && selectedVariant.isBlank()) {
                            Toast.makeText(context, "Variant / Size select karein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (exTotalCost > 0.009 && payMode == "Bank / UPI" && selectedBank == null) {
                            Toast.makeText(context, "Pehle Bank Account select/add karein ya Cash chunein", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val bomToUse = activeBom?.copy(
                            fgId = fg.id,
                            fgName = fg.name,
                            variantName = selectedVariant
                        ) ?: BomEntity(
                            id = 0L,
                            firmId = firmId,
                            fgId = fg.id,
                            fgName = fg.name,
                            variantName = selectedVariant,
                            outQty = qtyProducedVal,
                            materialsJson = Gson().toJson(scaledMats),
                            extraListJson = Gson().toJson(scaledExtras)
                        )
                        val proceedAction = {
                            onConfirmProduce(
                                bomToUse,
                                qtyProducedVal,
                                scaledMats,
                                scaledExtras,
                                dateIso.ifBlank { today },
                                selectedVariant,
                                payMode,
                                if (payMode == "Bank / UPI") (selectedBank?.name ?: "") else "",
                                "",
                                alsoUpdateBom
                            )
                        }
                        val oldUsedMap = editingProduction?.let { ep ->
                            AccountingEngine.parseProdUsedList(ep.note)
                                .filter { !it.isFg && it.itemId != 0L }
                                .groupBy { it.itemId }
                                .mapValues { (_, list) -> list.sumOf { it.qty } }
                        } ?: emptyMap()
                        val warnings = scaledMats.mapNotNull { sm ->
                            if (sm.itemId == 0L || sm.qty <= 0.0) null
                            else {
                                val rmItem = items.find { it.id == sm.itemId }
                                val avail = (rmItem?.stock ?: 0.0) + (oldUsedMap[sm.itemId] ?: 0.0)
                                val after = avail - sm.qty
                                if (avail <= 0.0 || after < -0.0001) {
                                    "${rmItem?.name ?: sm.name}: Avail ${fmtMfgNum(avail)} → After ${fmtMfgNum(after)} ${rmItem?.unit ?: sm.unit}"
                                } else null
                            }
                        }
                        if (warnings.isNotEmpty()) {
                            pendingRmWarning = warnings to proceedAction
                        } else {
                            proceedAction()
                        }
                    }
                ) {
                    Text(
                        if (editingProduction != null) "Update Manufacturing" else "Manufacture",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top White Section: Item Heading, Variant Selector, Quantity, Unit, Date (matches 1000179882.jpg!)
            Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Manufacturing ${selectedFg?.name?.uppercase() ?: ""}${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDark
                    )

                    if (editingProduction == null && items.size > 1) {
                        ExposedDropdownMenuBox(expanded = fgExp, onExpandedChange = { fgExp = !fgExp }) {
                            OutlinedTextField(
                                value = selectedFg?.name ?: "Select Finished Good",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Finished Good Item") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fgExp) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = fgExp, onDismissRequest = { fgExp = false }) {
                                items.forEach { itm ->
                                    DropdownMenuItem(text = { Text(itm.name) }, onClick = {
                                        selectedFg = itm
                                        unit = itm.unit.ifBlank { "Box" }
                                        val vars = parseVariants(itm.variantsJson)
                                        selectedVariant = vars.firstOrNull()?.name ?: ""
                                        val matched = pickMatchingBom(itm.id, selectedVariant)
                                        activeBom = matched
                                        loadFromBom(matched)
                                        fgExp = false
                                    })
                                }
                            }
                        }
                    }

                    // Variant Selector Chips (shows live variant stock so manufacturing always adds to right variant!)
                    if (fgVariants.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Select Variant / Size to Manufacture *", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                fgVariants.forEach { v ->
                                    val isSel = selectedVariant.equals(v.name, true)
                                    FilterChip(
                                        selected = isSel,
                                        onClick = {
                                            selectedVariant = v.name
                                            if (editingProduction == null) {
                                                val matched = pickMatchingBom(selectedFg?.id, v.name)
                                                activeBom = matched
                                                loadFromBom(matched)
                                            }
                                        },
                                        label = { Text("${v.name} (Stk: ${fmtMfgNum(v.stock)})", fontSize = 11.5.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal) }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Manufacturing Quantity") },
                        placeholder = { Text("Enter batch qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { },
                            readOnly = true,
                            label = { Text("Unit") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = formatDisplayDateSlash(dateIso),
                            onValueChange = { },
                            readOnly = true,
                            label = { Text("Date") },
                            trailingIcon = {
                                IconButton(onClick = { showAndroidDatePicker(context, dateIso) { picked -> dateIso = picked } }) {
                                    Icon(Icons.Default.CalendarToday, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            },
                            modifier = Modifier.weight(1.2f).clickable {
                                showAndroidDatePicker(context, dateIso) { picked -> dateIso = picked }
                            }
                        )
                    }
                }
            }

            // Warm Peach Summary Banner (matches 1000179882.jpg!)
            Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                Surface(color = MfgPeachBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Raw Materials", fontSize = 11.5.sp, color = TextMuted)
                                Text(fmtMfgAmt(rmTotalCost), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                if (baseMats.isNotEmpty() && liveRmRates.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        FilterChip(
                                            selected = rmRateMode == "WEIGHTED_AVG",
                                            onClick = {
                                                rmRateMode = "WEIGHTED_AVG"
                                                val updated = baseMats.map { m ->
                                                    m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates))
                                                }
                                                baseMats.clear()
                                                baseMats.addAll(updated)
                                            },
                                            label = { Text("Auto Avg", fontSize = 9.5.sp) }
                                        )
                                        FilterChip(
                                            selected = rmRateMode == "LATEST",
                                            onClick = {
                                                rmRateMode = "LATEST"
                                                val updated = baseMats.map { m ->
                                                    m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "LATEST", liveRmRates))
                                                }
                                                baseMats.clear()
                                                baseMats.addAll(updated)
                                            },
                                            label = { Text("Latest Rate", fontSize = 9.5.sp) }
                                        )
                                    }
                                }
                            }
                            Text("+", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Additional Cost", fontSize = 11.5.sp, color = TextMuted)
                                Text(fmtMfgAmt(exTotalCost), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                            }
                            Text("=", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text("Total Cost", fontSize = 11.5.sp, color = TextMuted)
                                Text(fmtMfgAmt(grandTotalCost), fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                            }
                        }
                        Text(
                            "Unit MFG Cost: ${fmtMfgAmt(unitCostVal)} / $unit${run { val cb = activeBom; if (cb == null) "  •  No saved BOM (manual batch)" else if (cb.variantName.isNotBlank()) "  •  Variant BOM: ${cb.variantName}" else "  •  Common BOM" }}",
                            fontSize = 11.sp,
                            color = SuccessGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Raw Material (N) Section
            Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Raw Material (${scaledMats.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                        Text(
                            "For ${fmtMfgNum(qtyProducedVal.coerceAtLeast(1.0))} $unit ${selectedFg?.name?.uppercase() ?: ""}${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}",
                            fontSize = 11.5.sp,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = BrandBlueLight,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable { editingRmIdx = null; showRmDialog = true }
                    ) {
                        Text("+ Add More", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }

                if (scaledMats.isEmpty()) {
                    Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Koi raw material add nahi hai. '+ Add More' se raw material dalein.", fontSize = 12.sp, color = TextMuted, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    scaledMats.forEachIndexed { idx, sm ->
                        MfgRawMaterialCard(
                            mat = sm,
                            onEdit = { editingRmIdx = idx; showRmDialog = true },
                            onDelete = { baseMats.removeAt(idx) }
                        )
                    }
                }
            }

            // Additional Cost (N) Section + Payment Type dropdown (matches 1000179883.jpg!)
            Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Additional Cost (${scaledExtras.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                        Text(
                            "For ${fmtMfgNum(qtyProducedVal.coerceAtLeast(1.0))} $unit ${selectedFg?.name?.uppercase() ?: ""}",
                            fontSize = 11.5.sp,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = BrandBlueLight,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable { editingExtraIdx = null; showExtraDialog = true }
                    ) {
                        Text("+ Add More", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }

                // Prominent Labour / Additional Cost Payment Mode Card (Cash / Bank / Cost Only)
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFDBEAFE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Labour / Additional Cost Payment From",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDark
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "Cash" to "Cash",
                                "Bank / UPI" to "Bank / UPI",
                                "Cost Only" to "Cost Only (Unpaid)"
                            ).forEach { (pmKey, pmLabel) ->
                                FilterChip(
                                    selected = payMode == pmKey,
                                    onClick = {
                                        payModeTouched = true
                                        payMode = pmKey
                                    },
                                    label = {
                                        Text(
                                            pmLabel,
                                            fontSize = 12.sp,
                                            fontWeight = if (payMode == pmKey) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                )
                            }
                        }
                        if (payMode == "Bank / UPI") {
                            if (banks.isNotEmpty()) {
                                ExposedDropdownMenuBox(expanded = bankExp, onExpandedChange = { bankExp = !bankExp }) {
                                    OutlinedTextField(
                                        value = selectedBank?.name ?: "Select Bank",
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Paid From Bank Account *") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = bankExp, onDismissRequest = { bankExp = false }) {
                                        banks.forEach { b ->
                                            DropdownMenuItem(text = { Text(b.name) }, onClick = { selectedBank = b; bankExp = false })
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    "Abhi koi Bank Account add nahi hai — Drawer → Bank Accounts me bank add karein ya Cash select karein.",
                                    fontSize = 11.5.sp,
                                    color = SaleRed,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        val impactHint = when {
                            exTotalCost <= 0.009 -> "Upar '+ Add More' se Labour ya Additional Cost amount dalein."
                            payMode == "Cash" -> "Cash In-Hand se ${fmtMfgAmt(exTotalCost)} minus hoga (Mfg Overhead entry)."
                            payMode == "Bank / UPI" -> "${selectedBank?.name ?: "Selected Bank"} se ${fmtMfgAmt(exTotalCost)} minus hoga."
                            else -> "Sirf Unit MFG Cost me judega — Cash ya Bank balance kam nahi hoga."
                        }
                        Text(
                            impactHint,
                            fontSize = 11.sp,
                            color = if (exTotalCost > 0.009 && payMode != "Cost Only") SuccessGreen else TextMuted,
                            fontWeight = if (exTotalCost > 0.009 && payMode != "Cost Only") FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }

                if (scaledExtras.isNotEmpty()) {
                    scaledExtras.forEachIndexed { idx, ex ->
                        MfgExtraCostCard(
                            extra = ex,
                            onEdit = { editingExtraIdx = idx; showExtraDialog = true },
                            onDelete = { baseExtras.removeAt(idx) }
                        )
                    }
                }

                if (editingProduction == null && activeBom != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { alsoUpdateBom = !alsoUpdateBom },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = alsoUpdateBom, onCheckedChange = { alsoUpdateBom = it })
                        Text("Ye changes saved BOM formula me bhi save karein", fontSize = 11.5.sp, color = TextMuted)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showRmDialog) {
        val currentEditScaled = editingRmIdx?.let { scaledMats.getOrNull(it) }
        AddEditRawMaterialDialog(
            items = items,
            liveRmRates = liveRmRates,
            existing = currentEditScaled,
            onDismiss = { showRmDialog = false; editingRmIdx = null },
            onSave = { updatedBatchRm ->
                val f = displayFactor.coerceAtLeast(0.001)
                val normalizedRm = updatedBatchRm.copy(qty = updatedBatchRm.qty / f)
                val idx = editingRmIdx
                if (idx != null && idx in baseMats.indices) baseMats[idx] = normalizedRm else baseMats.add(normalizedRm)
                showRmDialog = false
                editingRmIdx = null
            }
        )
    }

    pendingRmWarning?.let { (warnLines, proceed) ->
        AlertDialog(
            onDismissRequest = { pendingRmWarning = null },
            title = { Text("Low / Zero Raw Material Warning", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Is batch se yeh raw materials 0 ya negative stock me ja rahe hain:", fontSize = 12.5.sp, color = TextDark)
                    warnLines.forEach { w ->
                        Text("• $w", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SaleRed)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Kya aap phir bhi batch save karna chahte hain? Applied rate snapshot batch cost me lock rahega.", fontSize = 11.sp, color = TextMuted)
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = WarningOrange),
                    onClick = {
                        pendingRmWarning = null
                        proceed()
                    }
                ) { Text("Proceed Anyway") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRmWarning = null }) { Text("Cancel") }
            }
        )
    }

    if (showExtraDialog) {
        val currentEditScaled = editingExtraIdx?.let { scaledExtras.getOrNull(it) }
        AddEditExtraCostDialog(
            existing = currentEditScaled,
            onDismiss = { showExtraDialog = false; editingExtraIdx = null },
            onSave = { updatedBatchEx ->
                val f = displayFactor.coerceAtLeast(0.001)
                val normalizedEx = updatedBatchEx.copy(amount = updatedBatchEx.amount / f)
                val idx = editingExtraIdx
                if (idx != null && idx in baseExtras.indices) baseExtras[idx] = normalizedEx else baseExtras.add(normalizedEx)
                if (!payModeTouched && baseExtras.any { it.amount > 0.005 }) {
                    payMode = "Cash"
                }
                showExtraDialog = false
                editingExtraIdx = null
            }
        )
    }
}

// ---------- SHARED CLEAN CARDS & DIALOGS (MATCHING 1000179882.jpg & 1000179883.jpg!) ----------

@Composable
private fun MfgRawMaterialCard(
    mat: BomMaterial,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(mat.name.uppercase(), fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 6.dp))
                IconButton(modifier = Modifier.size(26.dp), onClick = onDelete) {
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
        }
    }
}

@Composable
private fun MfgExtraCostCard(
    extra: BomExtraCost,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEdit)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(extra.name, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 6.dp))
                IconButton(modifier = Modifier.size(26.dp), onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Cost", tint = TextMuted, modifier = Modifier.size(20.dp))
                }
            }
            Column {
                Text("Estimated Cost", fontSize = 11.5.sp, color = TextMuted)
                Text(fmtMfgAmt(extra.amount), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddEditRawMaterialDialog(
    items: List<ItemEntity>,
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    existing: BomMaterial?,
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
    var exp by remember { mutableStateOf(false) }
    var qtyText by remember(existing) { mutableStateOf(existing?.let { fmtMfgNum(it.qty) } ?: "1") }
    var rateText by remember(existing) {
        mutableStateOf(existing?.let { fmtMfgNum(it.rate) } ?: selItem?.let { fmtMfgNum(bestRateFor(it)) } ?: "0")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Raw Material" else "Edit Raw Material", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = exp, onExpandedChange = { exp = !exp }) {
                    OutlinedTextField(
                        value = selItem?.name ?: "Select Item",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Raw Material Item") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = exp) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = exp, onDismissRequest = { exp = false }) {
                        items.forEach { itm ->
                            val dispRate = bestRateFor(itm)
                            DropdownMenuItem(
                                text = { Text("${itm.name} (Stk: ${fmtMfgNum(itm.stock)} ${itm.unit} • ₹${fmtMfgNum(dispRate)})") },
                                onClick = {
                                    selItem = itm
                                    rateText = fmtMfgNum(dispRate)
                                    exp = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it },
                    label = { Text("Qty Required (${selItem?.unit ?: "Unit"})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("Purchase Rate (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                val liveInfo = selItem?.let { liveRmRates[it.id] }
                if (liveInfo != null && (liveInfo.latestRate > 0.0 || liveInfo.weightedAvgRate > 0.0)) {
                    Text(
                        "Moving Avg: ${fmtMfgAmt(liveInfo.weightedAvgRate)}  •  Latest Purchase: ${fmtMfgAmt(liveInfo.latestRate)}",
                        fontSize = 11.sp,
                        color = SuccessGreen,
                        fontWeight = FontWeight.Medium
                    )
                }
                val q = qtyText.toDoubleOrNull() ?: 0.0
                val r = rateText.toDoubleOrNull() ?: 0.0
                Text("Estimated Cost: ${fmtMfgAmt(q * r)}", fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                val itm = selItem
                val q = qtyText.toDoubleOrNull() ?: 0.0
                val r = rateText.toDoubleOrNull() ?: 0.0
                if (itm != null && q > 0.0) {
                    onSave(BomMaterial(itm.id, itm.name, itm.unit, q, r))
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddEditExtraCostDialog(
    existing: BomExtraCost?,
    onDismiss: () -> Unit,
    onSave: (BomExtraCost) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "Labour Charge") }
    var amtText by remember(existing) { mutableStateOf(existing?.let { fmtMfgNum(it.amount) } ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Additional Cost" else "Edit Additional Cost", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Cost Name (e.g. Labour Charge)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Estimated Cost (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                val a = amtText.toDoubleOrNull() ?: 0.0
                if (name.isNotBlank() && a >= 0.0) {
                    onSave(BomExtraCost(name.trim(), a))
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
