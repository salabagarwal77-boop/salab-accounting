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

private data class BomProductGroup(
    val key: String,
    val fgId: Long,
    val fgName: String,
    val unitLbl: String,
    val saleRate: Double,
    val boms: List<BomEntity>
)

private fun bomGroupKey(fgId: Long, fgName: String): String =
    if (fgId > 0L) "id_$fgId" else "nm_${fgName.trim().lowercase(Locale.US)}"

private fun isSelfRefMaterial(matItemId: Long, matName: String, fgItemId: Long?, fgItemName: String): Boolean {
    if (fgItemId != null && fgItemId > 0L && matItemId == fgItemId) return true
    val cleanFg = fgItemName.trim()
    val cleanMat = matName.trim()
    return cleanFg.isNotEmpty() && cleanMat.isNotEmpty() && cleanFg.equals(cleanMat, ignoreCase = true) && (fgItemId == null || fgItemId <= 0L || matItemId <= 0L)
}

private fun groupBomsByProduct(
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

private data class ProdProductGroup(
    val key: String,
    val fgId: Long,
    val fgName: String,
    val unitLbl: String,
    val totalQty: Double,
    val totalCost: Double,
    val productions: List<ProductionEntity>
)

private fun groupProductionsByProduct(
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
    godowns: List<GodownEntity> = emptyList(),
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
        alsoUpdateBom: Boolean,
        godownName: String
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
        note: String,
        godownName: String
    ) -> Unit,
    onDeleteProduction: (ProductionEntity) -> Unit
) {
    val context = LocalContext.current
    val openingRates = remember(items) {
        AppPrefs.getOpeningPurchRatesMap(context, items)
    }
    val liveRmRates = remember(items, txns, productions, openingRates, boms) {
        AccountingEngine.computeRawMaterialCostRates(items, txns, productions, openingRates, boms)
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
    var pendingPinAction by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    fun runWithPinGuard(actionLabel: String, action: () -> Unit) {
        val pin = AppPrefs.getPin(context)
        val needPin = AppPrefs.getTransactionSettings(context).passcodeForEditDelete && pin.isNotBlank()
        if (needPin) pendingPinAction = actionLabel to action else action()
    }

    pendingPinAction?.let { (lbl, act) ->
        PinVerifyDialog(
            expectedPin = AppPrefs.getPin(context),
            actionLabel = lbl,
            onVerified = {
                pendingPinAction = null
                act()
            },
            onDismiss = { pendingPinAction = null }
        )
    }

    if (showBomEditor) {
        BomFormulaEditorScreen(
            firmId = firmId,
            items = items,
            allBoms = boms,
            banks = banks,
            liveRmRates = liveRmRates,
            existingBom = editingBom,
            preselectFgId = bomEditorPreselectFgId,
            preselectVariant = bomEditorPreselectVariant,
            onBack = {
                showBomEditor = false
                editingBom = null
                if (startInBomEditor) onBack()
            },
            onDelete = { target ->
                runWithPinGuard("Delete BOM Formula") {
                    onDeleteBom(target)
                    showBomEditor = false
                    editingBom = null
                    if (startInBomEditor) onBack()
                }
            },
            onSave = { savedBom ->
                onSaveBom(savedBom)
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
            godowns = godowns,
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
                val doOpen = {
                    showProduceScreen = false
                    producingBom = null
                    editingProd = null
                    editingBom = matchBom
                    bomEditorPreselectFgId = fgId
                    bomEditorPreselectVariant = vName
                    showBomEditor = true
                }
                if (matchBom != null) runWithPinGuard("Edit BOM Formula", doOpen) else doOpen()
            },
            onConfirmProduce = { bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoSaveBom, gdnName ->
                val curEdit = editingProd
                if (curEdit != null) {
                    onUpdateProduction(curEdit, bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, gdnName)
                } else {
                    onProduceBatch(bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoSaveBom, gdnName)
                }
                showProduceScreen = false
                producingBom = null
                editingProd = null
                if (startInProduce || initialEditingProd != null) onBack()
            }
        )
        return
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
                    title = { Text("Manufacturing & BOM", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.24f)),
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (items.isEmpty()) {
                                        Toast.makeText(context, "Pehle Items tab me Finished Good aur Raw Materials add karein", Toast.LENGTH_SHORT).show()
                                    } else {
                                        editingBom = null
                                        bomEditorPreselectFgId = null
                                        bomEditorPreselectVariant = ""
                                        showBomEditor = true
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = primaryTone, modifier = Modifier.size(16.dp))
                                Text("Formula", color = primaryTone, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            if (items.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    containerColor = SaleRed,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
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
        Column(modifier = Modifier.padding(padding).imePadding().fillMaxSize().padding(12.dp)) {
            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TabPill("BOM Formulas (${boms.size})", selectedSubTab == "boms", Modifier.weight(1f)) { selectedSubTab = "boms" }
                    TabPill("History (${productions.size})", selectedSubTab == "history", Modifier.weight(1f)) { selectedSubTab = "history" }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (selectedSubTab == "boms") {
                val duplicateBoms = remember(boms) { AccountingEngine.findDuplicateBoms(boms) }
                var bomSearch by remember { mutableStateOf("") }
                val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }
                val bomGroups = remember(boms, items, bomSearch) {
                    groupBomsByProduct(boms, items, bomSearch)
                }
                val isFiltering = bomSearch.isNotBlank()
                val allExpanded = bomGroups.isNotEmpty() && bomGroups.all { g -> expandedGroups[g.key] == true }

                if (boms.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Koi BOM formula nahi hai. Upar '+ Formula' dabayein.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    OutlinedTextField(
                        value = bomSearch,
                        onValueChange = { bomSearch = it },
                        placeholder = { Text("Search product or size/variant...", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (bomSearch.isNotEmpty()) {
                                IconButton(onClick = { bomSearch = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White,
                            focusedBorderColor = BrandBlue,
                            unfocusedBorderColor = Color(0xFFCBD5E1)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val shownBomCount = bomGroups.sumOf { it.boms.size }
                        Text(
                            "${bomGroups.size} ${if (bomGroups.size == 1) "Product" else "Products"} • $shownBomCount ${if (shownBomCount == 1) "Formula" else "Formulas"}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextMuted
                        )
                        if (bomGroups.size > 1 && !isFiltering) {
                            Text(
                                if (allExpanded) "Collapse All" else "Expand All",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandBlue,
                                modifier = Modifier
                                    .clickable {
                                        val nextVal = !allExpanded
                                        bomGroups.forEach { g -> expandedGroups[g.key] = nextVal }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))

                    if (bomGroups.isEmpty()) {
                        Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("\"$bomSearch\" se koi product ya variant BOM nahi mila.", fontSize = 12.5.sp, color = TextMuted)
                                OutlinedButton(onClick = { bomSearch = "" }) { Text("Clear Search") }
                            }
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            items(bomGroups, key = { it.key }) { grp ->
                                val isExpanded = isFiltering || (bomGroups.size == 1 && expandedGroups[grp.key] != false) || (expandedGroups[grp.key] == true)
                                val costPairs = remember(grp.boms, liveRmRates) {
                                    grp.boms.map { b ->
                                        val mats = parseBomMaterials(b.materialsJson)
                                        val extras = parseBomExtras(b.extraListJson)
                                        val savedBatch = mats.sumOf { it.qty * it.rate } + extras.sumOf { it.amount }
                                        val savedUnit = if (b.outQty > 0) savedBatch / b.outQty else savedBatch
                                        val liveBatch = mats.sumOf { m ->
                                            val lr = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates)
                                            m.qty * lr
                                        } + extras.sumOf { it.amount }
                                        val liveUnit = if (b.outQty > 0) liveBatch / b.outQty else liveBatch
                                        Triple(b, Triple(mats.size, extras.size, savedUnit), liveBatch to liveUnit)
                                    }
                                }
                                val minU = costPairs.minOf { it.third.second }
                                val maxU = costPairs.maxOf { it.third.second }
                                val rangeText = if (kotlin.math.abs(maxU - minU) < 0.01) {
                                    "Unit: ${fmtMfgAmt(minU)} / ${grp.unitLbl}"
                                } else {
                                    "Unit: ${fmtMfgAmt(minU)} – ${fmtMfgAmt(maxU)} / ${grp.unitLbl}"
                                }

                                Surface(
                                    color = CardWhite,
                                    shape = RoundedCornerShape(12.dp),
                                    shadowElevation = 1.dp,
                                    border = BorderStroke(1.dp, if (isExpanded) primaryTone.copy(alpha = 0.35f) else BorderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        // Main Product Heading Header (tap to expand/collapse variants)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(if (isExpanded) primarySoft.copy(alpha = 0.65f) else SurfaceTonal)
                                                .clickable {
                                                    if (!isFiltering) {
                                                        expandedGroups[grp.key] = !isExpanded
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    grp.fgName.uppercase(Locale.US),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp,
                                                    color = if (isExpanded) BrandBlue else TextDark,
                                                    lineHeight = 18.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    rangeText,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SuccessGreen,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Surface(
                                                color = if (isExpanded) BrandBlue else BrandBlueLight,
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text(
                                                    "${grp.boms.size} ${if (grp.boms.size == 1) "Var" else "Vars"}",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isExpanded) Color.White else BrandBlue,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                            Icon(
                                                if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = if (isExpanded) "Collapse" else "Expand",
                                                tint = if (isExpanded) BrandBlue else TextMuted,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }

                                        // Variants under this Main Product Heading
                                        AnimatedVisibility(visible = isExpanded) {
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                costPairs.forEach { (b, metaTriple, livePair) ->
                                                    val rmCount = metaTriple.first
                                                    val exCount = metaTriple.second
                                                    val savedUnitCost = metaTriple.third
                                                    val liveBatchCost = livePair.first
                                                    val liveUnitCost = livePair.second
                                                    val marginStr = if (grp.saleRate > 0.0) " • Est. Margin: ${fmtMfgAmt(grp.saleRate - liveUnitCost)}" else ""

                                                    HorizontalDivider(color = Color(0xFFE2E8F0))
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Surface(
                                                                color = if (b.variantName.isNotBlank()) BrandBlueLight else BgLight,
                                                                shape = RoundedCornerShape(6.dp)
                                                            ) {
                                                                Text(
                                                                    if (b.variantName.isNotBlank()) b.variantName else "Common",
                                                                    fontSize = 11.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = if (b.variantName.isNotBlank()) BrandBlue else TextMuted,
                                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                            Text(
                                                                "Out: ${fmtMfgNum(b.outQty)} ${grp.unitLbl} • $rmCount RM • $exCount Add. Cost",
                                                                fontSize = 11.sp,
                                                                color = TextMuted,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                "Batch (Avg): ${fmtMfgAmt(liveBatchCost)}",
                                                                fontSize = 11.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = SuccessGreen,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                                            )
                                                            Text(
                                                                "Unit: ${fmtMfgAmt(liveUnitCost)} / ${grp.unitLbl}",
                                                                fontSize = 11.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = SuccessGreen,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            val subRateLine = when {
                                                                kotlin.math.abs(liveUnitCost - savedUnitCost) > 0.01 -> "Saved: ${fmtMfgAmt(savedUnitCost)}$marginStr"
                                                                marginStr.isNotBlank() -> marginStr.removePrefix(" • ")
                                                                else -> ""
                                                            }
                                                            Text(
                                                                subRateLine,
                                                                fontSize = 10.5.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                color = BrandBlue,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f).padding(end = 4.dp)
                                                            )
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                TextButton(
                                                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                                                                    modifier = Modifier.height(28.dp),
                                                                    onClick = {
                                                                        producingBom = b
                                                                        producePreselectFgId = b.fgId
                                                                        producePreselectVariant = b.variantName
                                                                        editingProd = null
                                                                        showProduceScreen = true
                                                                    }
                                                                ) {
                                                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(15.dp))
                                                                    Spacer(Modifier.width(2.dp))
                                                                    Text("Make", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SuccessGreen)
                                                                }
                                                                TextButton(
                                                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                                                                    modifier = Modifier.height(28.dp),
                                                                    onClick = {
                                                                        runWithPinGuard("Edit BOM Formula") {
                                                                            editingBom = b
                                                                            bomEditorPreselectFgId = b.fgId
                                                                            bomEditorPreselectVariant = b.variantName
                                                                            showBomEditor = true
                                                                        }
                                                                    }
                                                                ) {
                                                                    Icon(Icons.Default.Edit, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(14.dp))
                                                                    Spacer(Modifier.width(2.dp))
                                                                    Text("Edit", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                                                }
                                                                IconButton(modifier = Modifier.size(28.dp), onClick = { runWithPinGuard("Delete BOM Formula") { deletingBom = b } }) {
                                                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed, modifier = Modifier.size(16.dp))
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (grp.fgId > 0L) {
                                                    HorizontalDivider(color = Color(0xFFE2E8F0))
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .background(Color(0xFFFAFCFF))
                                                            .clickable {
                                                                editingBom = null
                                                                bomEditorPreselectFgId = grp.fgId
                                                                bomEditorPreselectVariant = ""
                                                                showBomEditor = true
                                                            }
                                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                                        horizontalArrangement = Arrangement.Center,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(Icons.Default.Add, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(15.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Add Variant BOM", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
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
            } else {
                var histSearch by remember { mutableStateOf("") }
                val expandedHistGroups = remember { mutableStateMapOf<String, Boolean>() }
                val prodGroups = remember(productions, items, histSearch) {
                    groupProductionsByProduct(productions, items, histSearch)
                }
                val isHistFiltering = histSearch.isNotBlank()
                val allHistExpanded = prodGroups.isNotEmpty() && prodGroups.all { g -> expandedHistGroups[g.key] == true }

                if (productions.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Abhi koi production entry nahi hui.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    OutlinedTextField(
                        value = histSearch,
                        onValueChange = { histSearch = it },
                        placeholder = { Text("Search product, size, date or godown...", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (histSearch.isNotEmpty()) {
                                IconButton(onClick = { histSearch = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White,
                            focusedBorderColor = BrandBlue,
                            unfocusedBorderColor = Color(0xFFCBD5E1)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val shownBatchCount = prodGroups.sumOf { it.productions.size }
                        Text(
                            "${prodGroups.size} ${if (prodGroups.size == 1) "Product" else "Products"} • $shownBatchCount ${if (shownBatchCount == 1) "Batch" else "Batches"}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextMuted
                        )
                        if (prodGroups.size > 1 && !isHistFiltering) {
                            Text(
                                if (allHistExpanded) "Collapse All" else "Expand All",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandBlue,
                                modifier = Modifier
                                    .clickable {
                                        val nextVal = !allHistExpanded
                                        prodGroups.forEach { g -> expandedHistGroups[g.key] = nextVal }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))

                    if (prodGroups.isEmpty()) {
                        Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("\"$histSearch\" se koi production batch nahi mila.", fontSize = 12.5.sp, color = TextMuted)
                                OutlinedButton(onClick = { histSearch = "" }) { Text("Clear Search") }
                            }
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(prodGroups, key = { it.key }) { grp ->
                                val isExpanded = isHistFiltering || (prodGroups.size == 1 && expandedHistGroups[grp.key] != false) || (expandedHistGroups[grp.key] == true)
                                val minU = grp.productions.minOf { it.unitCost }
                                val maxU = grp.productions.maxOf { it.unitCost }
                                val unitRange = if (kotlin.math.abs(maxU - minU) < 0.01) {
                                    "Unit: ${fmtMfgAmt(minU)} / ${grp.unitLbl}"
                                } else {
                                    "Unit: ${fmtMfgAmt(minU)} – ${fmtMfgAmt(maxU)} / ${grp.unitLbl}"
                                }

                                Surface(
                                    color = CardWhite,
                                    shape = RoundedCornerShape(12.dp),
                                    shadowElevation = 1.dp,
                                    border = BorderStroke(1.dp, if (isExpanded) primaryTone.copy(alpha = 0.35f) else BorderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(if (isExpanded) primarySoft.copy(alpha = 0.65f) else SurfaceTonal)
                                                .clickable {
                                                    if (!isHistFiltering) expandedHistGroups[grp.key] = !isExpanded
                                                }
                                                .padding(horizontal = 12.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    grp.fgName.uppercase(Locale.US),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp,
                                                    color = if (isExpanded) BrandBlue else TextDark,
                                                    lineHeight = 18.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "+${fmtMfgNum(grp.totalQty)} ${grp.unitLbl} • $unitRange",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SuccessGreen,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Surface(
                                                color = if (isExpanded) BrandBlue else BrandBlueLight,
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text(
                                                    "${grp.productions.size} ${if (grp.productions.size == 1) "Batch" else "Batches"}",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isExpanded) Color.White else BrandBlue,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                            Icon(
                                                if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = if (isExpanded) "Collapse" else "Expand",
                                                tint = if (isExpanded) BrandBlue else TextMuted,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }

                                        AnimatedVisibility(visible = isExpanded) {
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                grp.productions.forEach { p ->
                                                    val oh = AccountingEngine.parseProdOverhead(p)
                                                    val pv = AccountingEngine.parseProdVariant(p)
                                                    val gdn = AccountingEngine.parseProdGodownName(p.note)
                                                    val payM = AccountingEngine.parseProdPayMode(p)
                                                    val payBank = AccountingEngine.parseProdBankName(p)
                                                    val payTag = when {
                                                        payM == "Cost Only" -> ""
                                                        payM == "Bank / UPI" && payBank.isNotBlank() -> " (Bank: $payBank)"
                                                        else -> " ($payM)"
                                                    }
                                                    HorizontalDivider(color = Color(0xFFE2E8F0))
                                                    Column(
                                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            if (pv.isNotBlank()) {
                                                                Surface(color = BrandBlueLight, shape = RoundedCornerShape(6.dp)) {
                                                                    Text(pv, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                                                                }
                                                            }
                                                            if (gdn.isNotBlank()) {
                                                                Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(6.dp)) {
                                                                    Text(gdn, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF475569), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                                                }
                                                            }
                                                            Text(
                                                                "+${fmtMfgNum(p.qtyProduced)} ${grp.unitLbl} • ${formatDisplayDateSlash(p.date)}",
                                                                fontSize = 11.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = TextDark,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                "Unit: ${fmtMfgAmt(p.unitCost)}${if (oh > 0.01) " • OH: ${fmtMfgAmt(oh)}" else ""}$payTag",
                                                                fontSize = 11.sp,
                                                                color = TextMuted,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                                            )
                                                            Text("Total: ${fmtMfgAmt(p.totalCost)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = SuccessGreen, maxLines = 1, softWrap = false)
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.End,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            IconButton(modifier = Modifier.size(30.dp), onClick = {
                                                                val fgMatch = items.find { it.id == p.fgId }
                                                                val bomMatch = boms.find { it.id == p.bomId }
                                                                NativeExportUtils.generateProductionSlipPdf(context, firm, p, fgMatch, bomMatch)
                                                            }) {
                                                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Production Slip PDF", tint = SuccessGreen, modifier = Modifier.size(17.dp))
                                                            }
                                                            IconButton(modifier = Modifier.size(30.dp), onClick = {
                                                                runWithPinGuard("Edit Manufacturing Batch") {
                                                                    editingProd = p
                                                                    producingBom = boms.find { it.id == p.bomId }
                                                                    producePreselectFgId = p.fgId
                                                                    producePreselectVariant = pv
                                                                    showProduceScreen = true
                                                                }
                                                            }) {
                                                                Icon(Icons.Default.Edit, contentDescription = "Edit Batch", tint = BrandBlue, modifier = Modifier.size(17.dp))
                                                            }
                                                            IconButton(modifier = Modifier.size(30.dp), onClick = { runWithPinGuard("Delete Manufacturing Batch") { deletingProd = p } }) {
                                                                Icon(Icons.Default.Delete, contentDescription = "Rollback Production", tint = SaleRed, modifier = Modifier.size(17.dp))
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
            text = { Text("${prod.fgName}${if (pv.isNotBlank()) " ($pv)" else ""} (+${fmtMfgNum(prod.qtyProduced)}) reverse hoga: Finished Good stock ghatega aur saare Raw Materials wapas add ho jayenge. Batch Recycle Bin me save hoga.") },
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
    banks: List<BankEntity> = emptyList(),
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    existingBom: BomEntity? = null,
    preselectFgId: Long? = null,
    preselectVariant: String = "",
    onBack: () -> Unit,
    onDelete: ((BomEntity) -> Unit)? = null,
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

    fun withAutoMovingAvg(rawMats: List<BomMaterial>): Pair<List<BomMaterial>, Int> {
        var updatedCnt = 0
        val out = rawMats.map { m ->
            val r = liveRmRates[m.itemId]
            if (r != null && r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(m.rate - r.weightedAvgRate) > 0.005) {
                updatedCnt++
                m.copy(rate = r.weightedAvgRate)
            } else m
        }
        return out to updatedCnt
    }

    val matchedExistingBom = remember(allBoms, selectedFg?.id, selectedVariant) {
        val fgId = selectedFg?.id ?: return@remember null
        val cleanV = selectedVariant.trim()
        allBoms.find { it.fgId == fgId && it.variantName.trim().equals(cleanV, ignoreCase = true) }
    }
    val isEditingMatchedBom = matchedExistingBom != null
    val isCloningToNewVariant = existingBom != null && matchedExistingBom == null &&
        !existingBom.variantName.trim().equals(selectedVariant.trim(), ignoreCase = true)

    var outQtyText by remember(existingBom?.id) { mutableStateOf(existingBom?.let { fmtMfgNum(it.outQty) } ?: "1") }
    var autoUpdatedRmCount by remember(existingBom?.id) { mutableStateOf(0) }
    var activeRateMode by remember(existingBom?.id) { mutableStateOf("WEIGHTED_AVG") }

    val mats = remember(existingBom?.id) {
        mutableStateListOf<BomMaterial>().apply {
            existingBom?.let {
                val (synced, cnt) = withAutoMovingAvg(parseBomMaterials(it.materialsJson))
                autoUpdatedRmCount = cnt
                addAll(synced)
            }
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
            val (synced, cnt) = withAutoMovingAvg(parseBomMaterials(b.materialsJson))
            autoUpdatedRmCount = cnt
            activeRateMode = "WEIGHTED_AVG"
            mats.clear(); mats.addAll(synced)
            extras.clear(); extras.addAll(parseBomExtras(b.extraListJson))
        } else {
            outQtyText = "1"
            autoUpdatedRmCount = 0
            activeRateMode = "WEIGHTED_AVG"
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

    // Re-sync live Moving Avg whenever purchase/production history updates while editor is open in Auto Avg mode
    LaunchedEffect(liveRmRates, activeRateMode) {
        if (activeRateMode == "WEIGHTED_AVG" && mats.isNotEmpty() && liveRmRates.isNotEmpty()) {
            val (synced, cnt) = withAutoMovingAvg(mats.toList())
            if (cnt > 0) {
                mats.clear()
                mats.addAll(synced)
                autoUpdatedRmCount = cnt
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
                    title = {
                        Text(
                            when { isEditingMatchedBom -> "Edit BOM Formula"; isCloningToNewVariant -> "New BOM (${selectedVariant.ifBlank { "Common" }})"; else -> "New BOM Formula" },
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            letterSpacing = (-0.2).sp,
                            color = TextDark
                        )
                    },
                    actions = {
                        if (allBoms.isNotEmpty()) {
                            Surface(
                                color = primarySoft,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.24f)),
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showCopyFromMenu = true }
                            ) {
                                Text(
                                    "Copy BOM",
                                    color = primaryTone,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val targetToDelete = matchedExistingBom
                        OutlinedButton(
                            onClick = {
                                if (targetToDelete != null && onDelete != null) onDelete(targetToDelete) else onBack()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (targetToDelete != null && onDelete != null) SaleRedLight else SurfaceTonal,
                                contentColor = if (targetToDelete != null && onDelete != null) SaleRed else TextDark
                            ),
                            border = BorderStroke(1.dp, if (targetToDelete != null && onDelete != null) SaleRed.copy(alpha = 0.3f) else BorderSubtle),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(
                                if (targetToDelete != null && onDelete != null) "Delete" else "Cancel",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        Button(
                            onClick = {
                                val fg = selectedFg
                                if (fg == null) {
                                    Toast.makeText(context, "Finished Good select karein", Toast.LENGTH_SHORT).show()
                                } else {
                                    // Strictly use matchedExistingBom.id OR fresh ID — NEVER overwrite another variant's BOM!
                                    val targetId = matchedExistingBom?.id ?: AccountingEngine.nextId()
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
                            colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.35f).height(48.dp)
                        ) {
                            Text(
                                when {
                                    isEditingMatchedBom -> "Update Formula"
                                    isCloningToNewVariant -> "Save New (${selectedVariant.ifBlank { "Common" }})"
                                    else -> "Save Formula"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Finished Good & Variant Card
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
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
                                    val exact = allBoms.find { it.fgId == selectedFg?.id && it.variantName.isBlank() }
                                    if (existingBom == null || exact != null) {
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
                    if (isCloningToNewVariant) {
                        Surface(color = WarningOrange.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.45f)), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "${selectedVariant.ifBlank { "Common" }} ka abhi alag BOM nahi hai — '${existingBom?.variantName?.ifBlank { "Common" }}' ki values copy hui hain. Save karne par ${selectedVariant.ifBlank { "Common" }} ka naya BOM banega (purana safe rahega).",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    } else if (matchedExistingBom != null && (existingBom == null || existingBom.id != matchedExistingBom.id)) {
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
            Surface(color = MfgPeachBg, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.25f)), modifier = Modifier.fillMaxWidth()) {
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
                        val statusText = when {
                            activeRateMode == "LATEST" -> "Viewing Latest Purchase Rate (tap Auto Avg to restore)"
                            activeRateMode == "MANUAL" -> "Custom manual rate active"
                            autoUpdatedRmCount > 0 -> "Auto Moving Avg applied ($autoUpdatedRmCount RM auto-updated)"
                            else -> "Rates synced with Moving Weighted Avg"
                        }
                        Text(statusText, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = if (activeRateMode == "WEIGHTED_AVG") BrandBlue else WarningOrange)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                            FilterChip(
                                selected = activeRateMode == "WEIGHTED_AVG",
                                onClick = {
                                    activeRateMode = "WEIGHTED_AVG"
                                    val (updated, cnt) = withAutoMovingAvg(mats.toList())
                                    mats.clear()
                                    mats.addAll(updated)
                                    autoUpdatedRmCount = cnt
                                    Toast.makeText(context, "Auto Moving Avg applied!", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("Auto Avg", fontSize = 10.5.sp) }
                            )
                            FilterChip(
                                selected = activeRateMode == "LATEST",
                                onClick = {
                                    activeRateMode = "LATEST"
                                    val updated = mats.map { m ->
                                        m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "LATEST", liveRmRates))
                                    }
                                    mats.clear()
                                    mats.addAll(updated)
                                    Toast.makeText(context, "Switched to Latest Purchase Rate", Toast.LENGTH_SHORT).show()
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
                    Text("For ${fmtMfgNum(outQtyVal)} ${selectedFg?.unit ?: "Unit"} ${selectedFg?.name ?: ""}${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}", fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Surface(
                    color = BrandBlueLight,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clickable { editingRmIdx = null; showAddRmDialog = true }
                ) {
                    Text("+ Add More", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }

            val selfRefMats = mats.filter { isSelfRefMaterial(it.itemId, it.name, selectedFg?.id, selectedFg?.name.orEmpty()) }
            if (selfRefMats.isNotEmpty()) {
                Surface(
                    color = WarningOrange.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Warning: ${selfRefMats.size} raw material Finished Good se hi match karta hai (self-reference / circular stock). Agar repacking nahi hai to ise remove ya replace karein.",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDark,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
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
                        liveRateInfo = liveRmRates[m.itemId],
                        onEdit = { editingRmIdx = idx; showAddRmDialog = true },
                        onDelete = { mats.removeAt(idx) }
                    )
                }
            }

            // Additional Cost Cards
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Additional Cost (${extras.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                    Text("For ${fmtMfgNum(outQtyVal)} ${selectedFg?.unit ?: "Unit"} ${selectedFg?.name ?: ""}${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}", fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                        fallbackPayMode = "",
                        fallbackBankName = "",
                        onEdit = { editingExtraIdx = idx; showAddExtraDialog = true },
                        onDelete = { extras.removeAt(idx) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showCopyFromMenu) {
        val copySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var copySearch by remember { mutableStateOf("") }
        val copyExpanded = remember { mutableStateMapOf<String, Boolean>() }
        val copyCandidates = remember(allBoms, matchedExistingBom?.id) {
            val skipId = matchedExistingBom?.id
            if (skipId != null) allBoms.filter { it.id != skipId } else allBoms
        }
        val curFgKey = selectedFg?.let { bomGroupKey(it.id, it.name) }
        val copyGroups = remember(copyCandidates, items, copySearch, selectedFg?.id, selectedFg?.name) {
            groupBomsByProduct(copyCandidates, items, copySearch, prioritizeFgId = selectedFg?.id, prioritizeKey = curFgKey)
        }
        val copyFiltering = copySearch.isNotBlank()

        LaunchedEffect(selectedFg?.id, selectedFg?.name, copyCandidates.size) {
            val fg = selectedFg ?: return@LaunchedEffect
            copyExpanded[bomGroupKey(fg.id, fg.name)] = true
        }

        ModalBottomSheet(
            onDismissRequest = { showCopyFromMenu = false },
            sheetState = copySheetState,
            containerColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.82f)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Copy BOM Formula", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        Text("Product heading tap karke variant choose karein", fontSize = 11.5.sp, color = TextMuted)
                    }
                    IconButton(onClick = { showCopyFromMenu = false }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextDark)
                    }
                }

                OutlinedTextField(
                    value = copySearch,
                    onValueChange = { copySearch = it },
                    placeholder = { Text("Search product or size...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (copySearch.isNotEmpty()) {
                            IconButton(onClick = { copySearch = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (copyGroups.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            if (copyCandidates.isEmpty()) "Copy karne ke liye koi doosra BOM formula nahi hai."
                            else "\"$copySearch\" se koi BOM nahi mila.",
                            fontSize = 13.sp,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(copyGroups, key = { it.key }) { grp ->
                            val isCurrentProduct = curFgKey != null && curFgKey == grp.key
                            val isExp = copyFiltering || copyGroups.size == 1 || (copyExpanded[grp.key] == true)
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (isExp || isCurrentProduct) BrandBlue.copy(alpha = 0.4f) else Color(0xFFE2E8F0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(if (isExp) primarySoft.copy(alpha = 0.65f) else SurfaceTonal)
                                            .clickable {
                                                if (!copyFiltering) {
                                                    copyExpanded[grp.key] = !isExp
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                grp.fgName.uppercase(Locale.US),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isExp) BrandBlue else TextDark,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isCurrentProduct) {
                                                Text("Same Product", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SuccessGreen)
                                            }
                                        }
                                        Surface(
                                            color = if (isExp) BrandBlue else BrandBlueLight,
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text(
                                                "${grp.boms.size}",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isExp) Color.White else BrandBlue,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                        Icon(
                                            if (isExp) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = if (isExp) BrandBlue else TextMuted,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = isExp) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            grp.boms.forEach { other ->
                                                val oMats = parseBomMaterials(other.materialsJson)
                                                val oExtras = parseBomExtras(other.extraListJson)
                                                val oLiveBatch = oMats.sumOf { m ->
                                                    val lr = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates)
                                                    m.qty * lr
                                                } + oExtras.sumOf { it.amount }
                                                HorizontalDivider(color = Color(0xFFE2E8F0))
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            showCopyFromMenu = false
                                                            val (syncedCopy, cntCopy) = withAutoMovingAvg(oMats)
                                                            mats.clear(); mats.addAll(syncedCopy)
                                                            extras.clear(); extras.addAll(oExtras)
                                                            outQtyText = fmtMfgNum(other.outQty)
                                                            activeRateMode = "WEIGHTED_AVG"
                                                            autoUpdatedRmCount = cntCopy
                                                            val vTag = if (other.variantName.isNotBlank()) " (${other.variantName})" else ""
                                                            val hasSelf = syncedCopy.any { isSelfRefMaterial(it.itemId, it.name, selectedFg?.id, selectedFg?.name.orEmpty()) }
                                                            val warnSuffix = if (hasSelf) " (⚠ Self-RM check karein!)" else ""
                                                            Toast.makeText(context, "Copied: ${grp.fgName}$vTag$warnSuffix", Toast.LENGTH_SHORT).show()
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Surface(
                                                            color = if (other.variantName.isNotBlank()) BrandBlueLight else BgLight,
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                if (other.variantName.isNotBlank()) other.variantName else "Common",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (other.variantName.isNotBlank()) BrandBlue else TextMuted,
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                        Text(
                                                            "Out ${fmtMfgNum(other.outQty)} ${grp.unitLbl} • ${oMats.size} RM • ${oExtras.size} Add.",
                                                            fontSize = 11.sp,
                                                            color = TextMuted,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        fmtMfgAmt(oLiveBatch),
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = SuccessGreen,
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
                }
            }
        }
    }

    if (showAddRmDialog) {
        AddEditRawMaterialDialog(
            items = items,
            liveRmRates = liveRmRates,
            existing = editingRmIdx?.let { mats.getOrNull(it) },
            fgItemId = selectedFg?.id,
            fgItemName = selectedFg?.name.orEmpty(),
            onDismiss = { showAddRmDialog = false; editingRmIdx = null },
            onSave = { updated ->
                val rInfo = liveRmRates[updated.itemId]
                if (rInfo != null && rInfo.hasCostHistory && kotlin.math.abs(updated.rate - rInfo.weightedAvgRate) > 0.01) {
                    activeRateMode = if (kotlin.math.abs(updated.rate - rInfo.latestRate) <= 0.01) "LATEST" else "MANUAL"
                }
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
            banks = banks,
            defaultPayMode = "Cash",
            defaultBankName = banks.firstOrNull()?.name ?: "",
            helperNote = "Ye default payment mode formula me save hoga — batch banate waqt bhi badal sakte hain.",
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
    godowns: List<GodownEntity> = emptyList(),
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
        alsoUpdateBom: Boolean,
        godownName: String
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
        val saved = editingProduction?.let { AccountingEngine.parseProdPayMode(it) } ?: "Cost Only"
        mutableStateOf(if (saved == "Split") "Cash" else saved)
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
    val oldProdGodown = remember(editingProduction?.id) {
        editingProduction?.let { AccountingEngine.parseProdGodownName(it.note) }.orEmpty()
    }
    val isLegacyUntrackedProd = editingProduction != null && oldProdGodown.isBlank()
    var selectedGodown by remember(editingProduction?.id, godowns) {
        mutableStateOf(
            when {
                isLegacyUntrackedProd -> ""
                oldProdGodown.isNotBlank() -> oldProdGodown
                else -> godowns.firstOrNull()?.name.orEmpty()
            }
        )
    }
    LaunchedEffect(godowns, editingProduction?.id) {
        if (editingProduction == null && selectedGodown.isBlank() && godowns.isNotEmpty()) {
            selectedGodown = godowns.first().name
        }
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
            val loadedExtras = parseBomExtras(bom.extraListJson)
            baseExtras.addAll(loadedExtras)
            if (loadedExtras.any { !it.payMode.isNullOrBlank() }) {
                val (sumMode, sumBank) = AccountingEngine.summarizeExtraPayMode(loadedExtras, "Cash", selectedBank?.name ?: "")
                if (!payModeTouched) {
                    payMode = if (sumMode == "Split") "Cash" else sumMode
                }
                if (sumBank.isNotBlank()) {
                    banks.find { it.name.equals(sumBank, true) }?.let { selectedBank = it }
                }
            } else if (!payModeTouched) {
                payMode = if (baseExtras.any { it.amount > 0.005 }) "Cash" else "Cost Only"
            }
        } else {
            baseOutQty = 1.0
            if (!payModeTouched) payMode = "Cost Only"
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

    val primaryTone = MaterialTheme.colorScheme.primary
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
                    title = {
                        Text(
                            if (editingProduction != null) "Edit Manufacturing" else "Manufacturing",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.5.sp,
                            letterSpacing = (-0.2).sp,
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
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Production Slip PDF", tint = primaryTone)
                            }
                        }
                        selectedFg?.let { fg ->
                            IconButton(onClick = { onEditBomFormula(fg.id, selectedVariant, activeBom) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit BOM Formula", tint = primaryTone)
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
                    Box(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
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
                        val fallbackBankName = selectedBank?.name ?: ""
                        val missingBankItem = scaledExtras.firstOrNull { ex ->
                            ex.amount > 0.009 &&
                                AccountingEngine.resolveExtraPayMode(ex, payMode) == "Bank / UPI" &&
                                AccountingEngine.resolveExtraBankName(ex, fallbackBankName, payMode).isBlank()
                        }
                        if (missingBankItem != null) {
                            Toast.makeText(
                                context,
                                "\"${missingBankItem.name}\" ke liye Bank Account select/add karein ya Cash chunein",
                                Toast.LENGTH_LONG
                            ).show()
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
                                alsoUpdateBom,
                                selectedGodown
                            )
                        }
                        val oldUsedMap = editingProduction?.let { ep ->
                            AccountingEngine.parseProdUsedList(ep.note)
                                .filter { !it.isFg && it.itemId != 0L }
                                .groupBy { it.itemId to it.variantName.trim().lowercase(Locale.US) }
                                .mapValues { (_, list) -> list.sumOf { it.qty } }
                        } ?: emptyMap()
                        val warnings = scaledMats.mapNotNull { sm ->
                            if (sm.itemId == 0L || sm.qty <= 0.0) null
                            else {
                                val rmItem = items.find { it.id == sm.itemId }
                                val vKey = sm.variantName?.trim().orEmpty()
                                val rmVars = rmItem?.let { parseVariants(it.variantsJson) } ?: emptyList()
                                val baseAvail = if (vKey.isNotBlank() && rmVars.isNotEmpty()) {
                                    rmVars.find { it.name.trim().equals(vKey, true) }?.stock ?: 0.0
                                } else {
                                    rmItem?.stock ?: 0.0
                                }
                                val avail = baseAvail + (oldUsedMap[sm.itemId to vKey.lowercase(Locale.US)] ?: 0.0)
                                val after = avail - sm.qty
                                if (avail <= 0.0 || after < -0.0001) {
                                    val lbl = if (vKey.isNotBlank()) "${rmItem?.name ?: sm.name} ($vKey)" else (rmItem?.name ?: sm.name)
                                    "$lbl: Avail ${fmtMfgNum(avail)} → After ${fmtMfgNum(after)} ${rmItem?.unit ?: sm.unit}"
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
                        fontSize = 15.sp,
                        color = Color.White
                    )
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
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top White Section: Item Heading, Variant Selector, Quantity, Unit, Date (matches 1000179882.jpg!)
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp)) {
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

                    if (godowns.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Godown / Store (RM Out & FG In)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isLegacyUntrackedProd) {
                                    FilterChip(
                                        selected = selectedGodown.isBlank(),
                                        onClick = { selectedGodown = "" },
                                        label = { Text("Untracked (Legacy)", fontSize = 11.sp) }
                                    )
                                }
                                godowns.forEach { g ->
                                    val isSel = selectedGodown.equals(g.name, ignoreCase = true)
                                    FilterChip(
                                        selected = isSel,
                                        onClick = { selectedGodown = g.name },
                                        label = { Text(g.name, fontSize = 11.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Warm Peach Summary Banner (matches 1000179882.jpg!)
            Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                Surface(color = MfgPeachBg, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.25f)), modifier = Modifier.fillMaxWidth()) {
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
                            maxLines = 2,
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
                            liveRateInfo = liveRmRates[sm.itemId],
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
                            "For ${fmtMfgNum(qtyProducedVal.coerceAtLeast(1.0))} $unit ${selectedFg?.name?.uppercase() ?: ""}${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}",
                            fontSize = 11.5.sp,
                            color = TextMuted,
                            maxLines = 2,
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

                // Prominent Labour / Additional Cost Payment Mode Card (Split-aware + Apply to All!)
                val fbBank = selectedBank?.name ?: ""
                val (summaryExtraMode, summaryExtraBank) = AccountingEngine.summarizeExtraPayMode(scaledExtras, payMode, fbBank)
                val isSplitMode = summaryExtraMode == "Split"
                val hasAnyBankExtra = scaledExtras.any { it.amount > 0.009 && AccountingEngine.resolveExtraPayMode(it, payMode) == "Bank / UPI" }
                val overheadPostings = AccountingEngine.buildMfgOverheadPostings(scaledExtras, payMode, fbBank)
                val costOnlySum = scaledExtras.filter { it.amount > 0.009 && AccountingEngine.resolveExtraPayMode(it, payMode) == "Cost Only" }.sumOf { it.amount }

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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Labour / Additional Cost Payment From",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextDark,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSplitMode) {
                                Surface(color = BrandBlueLight, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        "SPLIT",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = BrandBlue,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "Cash" to "Cash",
                                "Bank / UPI" to "Bank / UPI",
                                "Cost Only" to "Cost Only (Unpaid)"
                            ).forEach { (pmKey, pmLabel) ->
                                val chipSelected = !isSplitMode && summaryExtraMode == pmKey
                                FilterChip(
                                    selected = chipSelected,
                                    onClick = {
                                        payModeTouched = true
                                        payMode = pmKey
                                        val bTarget = if (pmKey == "Bank / UPI") selectedBank?.name?.takeIf { it.isNotBlank() } else null
                                        for (i in baseExtras.indices) {
                                            baseExtras[i] = baseExtras[i].copy(payMode = pmKey, bankName = bTarget)
                                        }
                                    },
                                    label = {
                                        Text(
                                            pmLabel,
                                            fontSize = 12.sp,
                                            fontWeight = if (chipSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                )
                            }
                        }
                        if (hasAnyBankExtra || (!isSplitMode && summaryExtraMode == "Bank / UPI")) {
                            if (banks.isNotEmpty()) {
                                val shownBank = if (summaryExtraBank.isNotBlank()) summaryExtraBank else (selectedBank?.name ?: "Select Bank")
                                ExposedDropdownMenuBox(expanded = bankExp, onExpandedChange = { bankExp = !bankExp }) {
                                    OutlinedTextField(
                                        value = shownBank,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text(if (isSplitMode) "Default Bank (Apply to Bank items)" else "Paid From Bank Account *") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = bankExp, onDismissRequest = { bankExp = false }) {
                                        banks.forEach { b ->
                                            DropdownMenuItem(text = { Text(b.name) }, onClick = {
                                                selectedBank = b
                                                bankExp = false
                                                for (i in baseExtras.indices) {
                                                    if (AccountingEngine.resolveExtraPayMode(baseExtras[i], payMode) == "Bank / UPI") {
                                                        baseExtras[i] = baseExtras[i].copy(payMode = "Bank / UPI", bankName = b.name)
                                                    }
                                                }
                                            })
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
                        if (exTotalCost <= 0.009) {
                            Text(
                                "Upar '+ Add More' se Labour ya Additional Cost amount dalein.",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                overheadPostings.forEach { post ->
                                    val acctLabel = if (post.payMode == "Cash") "Cash In-Hand" else post.bankName.ifBlank { "Bank (Select!)" }
                                    Text(
                                        "• $acctLabel se ${fmtMfgAmt(post.amount)} minus hoga (${post.items.joinToString(", ") { it.name }})",
                                        fontSize = 11.sp,
                                        color = if (post.payMode == "Bank / UPI" && post.bankName.isBlank()) SaleRed else SuccessGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (costOnlySum > 0.009) {
                                    Text(
                                        "• Cost Only (Unpaid): ${fmtMfgAmt(costOnlySum)} — sirf Unit MFG Cost me judega",
                                        fontSize = 11.sp,
                                        color = TextMuted
                                    )
                                }
                                if (scaledExtras.size > 1) {
                                    Text(
                                        "Tip: Alag-alag mode ke liye neeche kisi bhi cost card par tap karein.",
                                        fontSize = 10.sp,
                                        color = BrandBlue
                                    )
                                }
                            }
                        }
                    }
                }

                if (scaledExtras.isNotEmpty()) {
                    scaledExtras.forEachIndexed { idx, ex ->
                        MfgExtraCostCard(
                            extra = ex,
                            fallbackPayMode = payMode,
                            fallbackBankName = fbBank,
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
            fgItemId = selectedFg?.id,
            fgItemName = selectedFg?.name.orEmpty(),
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
            banks = banks,
            defaultPayMode = currentEditScaled?.let { AccountingEngine.resolveExtraPayMode(it, payMode) } ?: payMode.ifBlank { "Cash" },
            defaultBankName = selectedBank?.name ?: banks.firstOrNull()?.name.orEmpty(),
            helperNote = "Is batch me isi account se amount adjust hoga (baaki cost heads alag rakh sakte hain).",
            onDismiss = { showExtraDialog = false; editingExtraIdx = null },
            onSave = { updatedBatchEx ->
                val f = displayFactor.coerceAtLeast(0.001)
                val normalizedEx = updatedBatchEx.copy(amount = updatedBatchEx.amount / f)
                val idx = editingExtraIdx
                if (idx != null && idx in baseExtras.indices) baseExtras[idx] = normalizedEx else baseExtras.add(normalizedEx)
                if (!updatedBatchEx.payMode.isNullOrBlank()) {
                    payModeTouched = true
                    if (baseExtras.size == 1) {
                        payMode = updatedBatchEx.payMode
                        if (updatedBatchEx.payMode == "Bank / UPI" && !updatedBatchEx.bankName.isNullOrBlank()) {
                            banks.find { it.name.equals(updatedBatchEx.bankName, true) }?.let { selectedBank = it }
                        }
                    }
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
    liveRateInfo: AccountingEngine.LiveRmRate? = null,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = Color.White,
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
            if (liveRateInfo != null && liveRateInfo.hasCostHistory && liveRateInfo.weightedAvgRate > 0.0) {
                val isAvg = kotlin.math.abs(mat.rate - liveRateInfo.weightedAvgRate) <= 0.01
                val isLatest = !isAvg && kotlin.math.abs(mat.rate - liveRateInfo.latestRate) <= 0.01
                val badgeText = when {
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
                    color = if (isAvg) SuccessGreen else BrandBlue
                )
            }
        }
    }
}

@Composable
private fun MfgExtraCostCard(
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
        color = Color.White,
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
                IconButton(modifier = Modifier.size(26.dp), onClick = onDelete) {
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
private fun AddEditRawMaterialDialog(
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
    var exp by remember { mutableStateOf(false) }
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
    var qtyText by remember(existing) { mutableStateOf(existing?.let { fmtMfgNum(it.qty) } ?: "1") }
    var rateText by remember(existing) {
        mutableStateOf(existing?.let { fmtMfgNum(it.rate) } ?: selItem?.let { fmtMfgNum(bestRateFor(it)) } ?: "0")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Raw Material" else "Edit Raw Material", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(
                            onClick = { rateText = fmtMfgNum(liveInfo.weightedAvgRate) },
                            label = { Text("Avg: ${fmtMfgAmt(liveInfo.weightedAvgRate)}", fontSize = 10.5.sp, color = SuccessGreen) }
                        )
                        AssistChip(
                            onClick = { rateText = fmtMfgNum(liveInfo.latestRate) },
                            label = { Text("Latest: ${fmtMfgAmt(liveInfo.latestRate)}", fontSize = 10.5.sp, color = BrandBlue) }
                        )
                    }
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
                    onSave(BomMaterial(itm.id, itm.name, itm.unit, q, r, variantName = selVariantName.trim().takeIf { it.isNotBlank() }))
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddEditExtraCostDialog(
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
    var selBank by remember(existing, banks.size, defaultBankName) {
        val savedB = existing?.bankName?.trim().orEmpty().ifBlank { defaultBankName.trim() }
        mutableStateOf(banks.find { it.name.equals(savedB, true) } ?: banks.firstOrNull())
    }
    var bankMenuExp by remember { mutableStateOf(false) }

    val parsedAmt = amtText.toDoubleOrNull() ?: 0.0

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
                    onValueChange = { amtText = it },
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
                val a = amtText.toDoubleOrNull() ?: 0.0
                if (name.isBlank() || a < 0.0) {
                    Toast.makeText(context, "Cost Name aur valid amount dalein", Toast.LENGTH_SHORT).show()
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
