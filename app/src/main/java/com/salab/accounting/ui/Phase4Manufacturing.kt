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

private val mfgGson = Gson()
private val bomMaterialListType = object : TypeToken<List<BomMaterial>>() {}.type
private val bomExtraCostListType = object : TypeToken<List<BomExtraCost>>() {}.type

fun parseBomMaterials(json: String): List<BomMaterial> = try {
    mfgGson.fromJson<List<BomMaterial>>(json, bomMaterialListType) ?: emptyList()
} catch (_: Exception) { emptyList() }

fun parseBomExtras(json: String): List<BomExtraCost> = try {
    mfgGson.fromJson<List<BomExtraCost>>(json, bomExtraCostListType) ?: emptyList()
} catch (_: Exception) { emptyList() }

private fun fmtMfgNum(v: Double): String = AccountingEngine.formatQtyCompact4(v)

private fun rmRateKey(m: BomMaterial): String =
    "${m.itemId}_${m.variantName?.trim().orEmpty().lowercase(Locale.US)}"

private fun fmtMfgAmt(v: Double): String {
    return if (v % 1.0 == 0.0) "₹ %.0f".format(Locale.US, v)
    else "₹ %.2f".format(Locale.US, v)
}

private fun sanitizeMfgDecimalInput(oldValue: String, newValue: String): String {
    val filtered = newValue.filter { it.isDigit() || it == '.' }
    if (filtered.count { it == '.' } > 1) return oldValue
    return cleanNumericTyping(oldValue, filtered)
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
        godownName: String,
        onResult: (Boolean) -> Unit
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
        godownName: String,
        onResult: (Boolean) -> Unit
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
    var selectedSubTab by rememberSaveable { mutableStateOf("boms") }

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
    var isSavingBatch by remember(showProduceScreen, editingProd?.id) { mutableStateOf(false) }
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
            isSaving = isSavingBatch,
            onBack = {
                if (isSavingBatch) return@ManufacturingProduceScreen
                showProduceScreen = false
                producingBom = null
                editingProd = null
                if (startInProduce || initialEditingProd != null) onBack()
            },
            onEditBomFormula = { fgId, vName, matchBom ->
                if (isSavingBatch) return@ManufacturingProduceScreen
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
                if (isSavingBatch) return@ManufacturingProduceScreen
                isSavingBatch = true
                val curEdit = editingProd
                val handleResult: (Boolean) -> Unit = { ok ->
                    isSavingBatch = false
                    if (ok) {
                        showProduceScreen = false
                        producingBom = null
                        editingProd = null
                        if (startInProduce || initialEditingProd != null) onBack()
                    }
                }
                if (curEdit != null) {
                    onUpdateProduction(curEdit, bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, gdnName, handleResult)
                } else {
                    onProduceBatch(bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoSaveBom, gdnName, handleResult)
                }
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
                                IconButton(onClick = { bomSearch = "" }, modifier = Modifier.size(40.dp)) {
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
                                                                    modifier = Modifier.heightIn(min = 38.dp),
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
                                                                    modifier = Modifier.heightIn(min = 38.dp),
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
                                                                IconButton(modifier = Modifier.size(38.dp), onClick = { runWithPinGuard("Delete BOM Formula") { deletingBom = b } }) {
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
                                IconButton(onClick = { histSearch = "" }, modifier = Modifier.size(40.dp)) {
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
                                                    val payBreakup = AccountingEngine.formatProdOverheadBreakup(p)
                                                    val payTag = if (payBreakup.isNotBlank()) " ($payBreakup)" else ""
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
                                                                maxLines = 2,
                                                                lineHeight = 14.sp,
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
                                                            IconButton(modifier = Modifier.size(38.dp), onClick = {
                                                                val fgMatch = items.find { it.id == p.fgId }
                                                                val bomMatch = boms.find { it.id == p.bomId }
                                                                NativeExportUtils.shareProductionSlipText(context, firm, p, fgMatch, bomMatch)
                                                            }) {
                                                                Icon(Icons.Default.Share, contentDescription = "Share Production Slip", tint = SuccessGreen, modifier = Modifier.size(16.dp))
                                                            }
                                                            IconButton(modifier = Modifier.size(38.dp), onClick = {
                                                                val fgMatch = items.find { it.id == p.fgId }
                                                                val bomMatch = boms.find { it.id == p.bomId }
                                                                NativeExportUtils.generateProductionSlipPdf(context, firm, p, fgMatch, bomMatch)
                                                            }) {
                                                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Production Slip PDF", tint = primaryTone, modifier = Modifier.size(17.dp))
                                                            }
                                                            IconButton(modifier = Modifier.size(38.dp), onClick = {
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
                                                            IconButton(modifier = Modifier.size(38.dp), onClick = { runWithPinGuard("Delete Manufacturing Batch") { deletingProd = p } }) {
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
    val initialFgObj = remember(existingBom?.id, preselectFgId) {
        existingBom?.let { eb -> items.find { it.id == eb.fgId } }
            ?: preselectFgId?.let { id -> items.find { it.id == id } }
            ?: items.firstOrNull()
    }
    var selectedFg by remember(existingBom?.id, preselectFgId) {
        mutableStateOf(initialFgObj)
    }
    var showFgPicker by remember { mutableStateOf(false) }

    val fgVariants = remember(selectedFg?.id) {
        selectedFg?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    // Keyed strictly on initial args so switching FG dropdown never snaps back to preselectVariant
    var selectedVariant by remember(existingBom?.id, preselectFgId, preselectVariant) {
        val initVars = initialFgObj?.let { parseVariants(it.variantsJson) } ?: emptyList()
        mutableStateOf(
            when {
                existingBom != null && existingBom.fgId == initialFgObj?.id -> existingBom.variantName
                preselectVariant.isNotBlank() && (initVars.isEmpty() || initVars.any { it.name.equals(preselectVariant, true) }) -> preselectVariant
                else -> ""
            }
        )
    }
    var loadedBomId by remember(existingBom?.id, preselectFgId) {
        mutableStateOf(existingBom?.id)
    }
    var pendingOverwriteBom by remember { mutableStateOf<Pair<BomEntity, BomEntity>?>(null) }

    fun withAutoMovingAvg(rawMats: List<BomMaterial>, skipKeys: Set<String> = emptySet()): Pair<List<BomMaterial>, Int> {
        var updatedCnt = 0
        val out = rawMats.map { m ->
            if (rmRateKey(m) in skipKeys) return@map m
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
    val isEditingMatchedBom = matchedExistingBom != null && matchedExistingBom.id == loadedBomId
    val isConflictOverwrite = matchedExistingBom != null && matchedExistingBom.id != loadedBomId
    val cloningSourceBom = remember(allBoms, loadedBomId) {
        loadedBomId?.let { id -> allBoms.find { it.id == id } }
    }
    val isCloningToNewVariant = cloningSourceBom != null && matchedExistingBom == null &&
        (cloningSourceBom.fgId != selectedFg?.id || !cloningSourceBom.variantName.trim().equals(selectedVariant.trim(), ignoreCase = true))

    var outQtyText by remember(existingBom?.id) { mutableStateOf(existingBom?.let { fmtMfgNum(it.outQty) } ?: "1") }
    var autoUpdatedRmCount by remember(existingBom?.id) { mutableStateOf(0) }
    // Per-row override map: absent = Auto Avg, "LATEST" = follow latest purchase rate, "MANUAL" = locked custom rate
    val rmRateOverrides = remember(existingBom?.id) { mutableStateMapOf<String, String>() }
    var showConfirmResetAvg by remember { mutableStateOf(false) }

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
        loadedBomId = b?.id
        rmRateOverrides.clear()
        if (b != null) {
            outQtyText = if (b.outQty.isFinite() && b.outQty > 0.0) fmtMfgNum(b.outQty) else "1"
            val (synced, cnt) = withAutoMovingAvg(parseBomMaterials(b.materialsJson))
            autoUpdatedRmCount = cnt
            mats.clear(); mats.addAll(synced)
            extras.clear(); extras.addAll(parseBomExtras(b.extraListJson))
        } else {
            outQtyText = "1"
            autoUpdatedRmCount = 0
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

    // Per-row live sync: manual-locked rows stay untouched while other RMs continue tracking Moving Avg / Latest
    LaunchedEffect(liveRmRates, rmRateOverrides.size) {
        if (mats.isNotEmpty() && liveRmRates.isNotEmpty()) {
            var changedAny = false
            var autoCnt = 0
            val synced = mats.map { m ->
                val mode = rmRateOverrides[rmRateKey(m)] ?: "WEIGHTED_AVG"
                if (mode == "MANUAL") return@map m
                val r = liveRmRates[m.itemId] ?: return@map m
                if (!r.hasCostHistory) return@map m
                val targetRate = if (mode == "LATEST") r.latestRate else r.weightedAvgRate
                if (targetRate > 0.0 && kotlin.math.abs(m.rate - targetRate) > 0.005) {
                    changedAny = true
                    if (mode == "WEIGHTED_AVG") autoCnt++
                    m.copy(rate = targetRate)
                } else m
            }
            if (changedAny) {
                mats.clear()
                mats.addAll(synced)
                if (autoCnt > 0) autoUpdatedRmCount = autoCnt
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
    val parsedOutQty = AccountingEngine.parseFiniteDoubleOrNull(outQtyText)
    val outQtyVal = parsedOutQty?.takeIf { it > 0.0 } ?: 1.0
    val unitCost = if (outQtyVal > 0.0 && totalBatchCost.isFinite()) totalBatchCost / outQtyVal else 0.0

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
                            when {
                                isEditingMatchedBom -> "Edit BOM Formula"
                                isConflictOverwrite -> "Replace BOM (${selectedVariant.ifBlank { "Common" }})"
                                isCloningToNewVariant -> "New BOM (${selectedVariant.ifBlank { "Common" }})"
                                else -> "New BOM Formula"
                            },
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
                        // Only allow direct Delete when the displayed formula is actually the matched BOM
                        val targetToDelete = if (isEditingMatchedBom) matchedExistingBom else null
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
                                    return@Button
                                }
                                val validOutQty = parsedOutQty?.takeIf { it > 0.0 }
                                if (validOutQty == null) {
                                    Toast.makeText(context, "Valid Output Quantity (> 0) dalein", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (!totalBatchCost.isFinite() || !unitCost.isFinite()) {
                                    Toast.makeText(context, "Cost values invalid hain — RM / Extra rates check karein", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                // Strictly use matchedExistingBom.id OR fresh ID — confirm before replacing an unopened BOM!
                                val conflict = if (isConflictOverwrite) matchedExistingBom else null
                                val targetId = matchedExistingBom?.id ?: AccountingEngine.nextId()
                                val draftBom = BomEntity(
                                    id = targetId,
                                    firmId = firmId,
                                    fgId = fg.id,
                                    fgName = fg.name,
                                    variantName = selectedVariant.trim(),
                                    outQty = validOutQty,
                                    materialsJson = mfgGson.toJson(mats.toList()),
                                    extraListJson = mfgGson.toJson(extras.toList())
                                )
                                if (conflict != null) {
                                    pendingOverwriteBom = conflict to draftBom
                                } else {
                                    onSave(draftBom)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = if (isConflictOverwrite) WarningOrange else primaryTone, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.35f).height(48.dp)
                        ) {
                            Text(
                                when {
                                    isEditingMatchedBom -> "Update Formula"
                                    isConflictOverwrite -> "Replace Existing"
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
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = selectedFg?.name ?: "Select Finished Good",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Finished Good Item *") },
                            trailingIcon = { Icon(Icons.Default.Search, contentDescription = "Search Item", tint = BrandBlue, modifier = Modifier.size(19.dp)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showFgPicker = true }
                        )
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
                    if (isCloningToNewVariant && cloningSourceBom != null) {
                        val srcLabel = if (cloningSourceBom.fgId != selectedFg?.id) {
                            "${cloningSourceBom.fgName} (${cloningSourceBom.variantName.ifBlank { "Common" }})"
                        } else {
                            cloningSourceBom.variantName.ifBlank { "Common" }
                        }
                        Surface(color = WarningOrange.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.45f)), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "${selectedVariant.ifBlank { "Common" }} ka abhi alag BOM nahi hai — '$srcLabel' ki values copy hui hain. Save karne par ${selectedVariant.ifBlank { "Common" }} ka naya BOM banega (purana safe rahega).",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    } else if (isConflictOverwrite && matchedExistingBom != null) {
                        Surface(color = WarningOrange.copy(alpha = 0.14f), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.55f)), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "${selectedFg?.name.orEmpty()} (${selectedVariant.ifBlank { "Common" }}) ka alag BOM pehle se bana hai — Save karne par wo formula replace hoga.",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextDark,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { applyBomIntoEditor(matchedExistingBom) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("Load Existing", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                }
                            }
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
                        onValueChange = { outQtyText = sanitizeMfgDecimalInput(outQtyText, it) },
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
                        val manualLockedCount = mats.count { rmRateOverrides[rmRateKey(it)] == "MANUAL" }
                        val latestCount = mats.count { rmRateOverrides[rmRateKey(it)] == "LATEST" }
                        val allAutoAvg = manualLockedCount == 0 && latestCount == 0
                        val allLatest = mats.isNotEmpty() && latestCount == mats.size
                        val statusText = when {
                            allLatest -> "Viewing Latest Purchase Rate (tap Auto Avg to restore)"
                            manualLockedCount > 0 && latestCount > 0 -> "$manualLockedCount manual locked • $latestCount latest • rest Auto Avg"
                            manualLockedCount > 0 -> "$manualLockedCount RM manual locked (rest Auto Avg)"
                            latestCount > 0 -> "$latestCount RM on Latest Rate (rest Auto Avg)"
                            autoUpdatedRmCount > 0 -> "Auto Moving Avg applied ($autoUpdatedRmCount RM auto-updated)"
                            else -> "Rates synced with Moving Weighted Avg"
                        }
                        Text(statusText, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = if (allAutoAvg) BrandBlue else WarningOrange)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                            FilterChip(
                                selected = allAutoAvg,
                                onClick = {
                                    if (manualLockedCount > 0) {
                                        showConfirmResetAvg = true
                                    } else {
                                        rmRateOverrides.clear()
                                        val (updated, cnt) = withAutoMovingAvg(mats.toList())
                                        mats.clear()
                                        mats.addAll(updated)
                                        autoUpdatedRmCount = cnt
                                        Toast.makeText(context, "Auto Moving Avg applied!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                label = { Text("Auto Avg", fontSize = 10.5.sp) }
                            )
                            FilterChip(
                                selected = allLatest,
                                onClick = {
                                    val updated = mats.map { m ->
                                        val k = rmRateKey(m)
                                        if (rmRateOverrides[k] == "MANUAL") m
                                        else {
                                            rmRateOverrides[k] = "LATEST"
                                            m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "LATEST", liveRmRates))
                                        }
                                    }
                                    mats.clear()
                                    mats.addAll(updated)
                                    val msg = if (manualLockedCount > 0) "Latest Rate applied ($manualLockedCount manual locked safe)" else "Switched to Latest Purchase Rate"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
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
                    val rKey = rmRateKey(m)
                    MfgRawMaterialCard(
                        mat = m,
                        liveRateInfo = liveRmRates[m.itemId],
                        isRateLocked = rmRateOverrides[rKey] == "MANUAL",
                        onEdit = { editingRmIdx = idx; showAddRmDialog = true },
                        onDelete = {
                            mats.removeAt(idx)
                            if (mats.none { rmRateKey(it) == rKey }) rmRateOverrides.remove(rKey)
                        }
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
                    IconButton(onClick = { showCopyFromMenu = false }, modifier = Modifier.size(40.dp)) {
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
                            IconButton(onClick = { copySearch = "" }, modifier = Modifier.size(40.dp)) {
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
                                                            rmRateOverrides.clear()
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
                val idx = editingRmIdx
                val prevKey = idx?.let { mats.getOrNull(it) }?.let { rmRateKey(it) }
                val newKey = rmRateKey(updated)
                if (idx != null && idx in mats.indices) mats[idx] = updated else mats.add(updated)
                if (prevKey != null && prevKey != newKey && mats.none { rmRateKey(it) == prevKey }) {
                    rmRateOverrides.remove(prevKey)
                }
                val rInfo = liveRmRates[updated.itemId]
                if (rInfo != null && rInfo.hasCostHistory) {
                    when {
                        kotlin.math.abs(updated.rate - rInfo.weightedAvgRate) <= 0.01 -> rmRateOverrides.remove(newKey)
                        kotlin.math.abs(updated.rate - rInfo.latestRate) <= 0.01 -> rmRateOverrides[newKey] = "LATEST"
                        else -> rmRateOverrides[newKey] = "MANUAL"
                    }
                } else {
                    rmRateOverrides.remove(newKey)
                }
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

    pendingOverwriteBom?.let { (existingTarget, newDraft) ->
        AlertDialog(
            onDismissRequest = { pendingOverwriteBom = null },
            title = { Text("Replace Existing BOM?", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Text(
                    "\"${existingTarget.fgName}${if (existingTarget.variantName.isNotBlank()) " (${existingTarget.variantName})" else ""}\" ka saved BOM pehle se maujood hai. Kya aap use screen par dikh rahi nayi recipe se replace karna chahte hain?"
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = WarningOrange),
                    onClick = {
                        pendingOverwriteBom = null
                        onSave(newDraft)
                    }
                ) { Text("Replace BOM") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        pendingOverwriteBom = null
                        applyBomIntoEditor(existingTarget)
                    }) { Text("Load Existing") }
                    TextButton(onClick = { pendingOverwriteBom = null }) { Text("Cancel") }
                }
            }
        )
    }

    if (showConfirmResetAvg) {
        val manualLockedCnt = mats.count { rmRateOverrides[rmRateKey(it)] == "MANUAL" }
        AlertDialog(
            onDismissRequest = { showConfirmResetAvg = false },
            title = { Text("Reset Manual Rates?", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Text("$manualLockedCnt raw material par custom manual rate locked hai. Kya sabhi ko Auto Moving Avg par reset karna chahte hain?")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    onClick = {
                        showConfirmResetAvg = false
                        rmRateOverrides.clear()
                        val (updated, cnt) = withAutoMovingAvg(mats.toList())
                        mats.clear()
                        mats.addAll(updated)
                        autoUpdatedRmCount = cnt
                        Toast.makeText(context, "Sabhi rates Moving Avg par reset ho gaye!", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Reset All") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        showConfirmResetAvg = false
                        val lockedKeys = rmRateOverrides.filterValues { it == "MANUAL" }.keys.toSet()
                        rmRateOverrides.keys.toList().forEach { k ->
                            if (rmRateOverrides[k] != "MANUAL") rmRateOverrides.remove(k)
                        }
                        val (updated, cnt) = withAutoMovingAvg(mats.toList(), skipKeys = lockedKeys)
                        mats.clear()
                        mats.addAll(updated)
                        autoUpdatedRmCount = cnt
                        Toast.makeText(context, "Unlocked rows Auto Avg par update ho gaye", Toast.LENGTH_SHORT).show()
                    }) { Text("Keep Manual") }
                    TextButton(onClick = { showConfirmResetAvg = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (showFgPicker) {
        MfgItemSearchPickerDialog(
            title = "Select Finished Good",
            items = items,
            selectedItemId = selectedFg?.id,
            subtitleFor = { itm ->
                val vc = parseVariants(itm.variantsJson).size
                val bomCnt = allBoms.count { it.fgId == itm.id }
                buildList {
                    add("Stk: ${fmtMfgNum(itm.stock)} ${itm.unit.ifBlank { "Unit" }}")
                    if (vc > 0) add("$vc Sizes")
                    if (bomCnt > 0) add("$bomCnt BOM")
                }.joinToString(" • ")
            },
            onSelect = { itm ->
                selectedFg = itm
                selectedVariant = ""
                showFgPicker = false
                if (existingBom == null) {
                    val hit = allBoms.find { it.fgId == itm.id && it.variantName.isBlank() }
                    applyBomIntoEditor(hit)
                }
            },
            onDismiss = { showFgPicker = false }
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
    isSaving: Boolean = false,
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
    var pendingRmWarning by remember { mutableStateOf<Triple<String, List<String>, () -> Unit>?>(null) }
    var pendingSplitBankOverride by remember { mutableStateOf<Pair<BankEntity, List<String>>?>(null) }
    val prodManualRateKeys = remember(editingProduction?.id) { mutableStateListOf<String>() }
    var showProdConfirmResetAvg by remember { mutableStateOf(false) }
    var hasBatchEdits by remember(editingProduction?.id, initialFgItemId, initialBom?.id) { mutableStateOf(false) }
    var pendingSavedSlipAction by remember { mutableStateOf<String?>(null) }
    var showConfirmLeaveForBom by remember { mutableStateOf(false) }

    val initialFgObj = remember(editingProduction?.id, initialFgItemId, initialBom?.id) {
        editingProduction?.let { ep -> items.find { it.id == ep.fgId } }
            ?: initialBom?.let { b -> items.find { it.id == b.fgId } }
            ?: initialFgItemId?.let { id -> items.find { it.id == id } }
            ?: items.firstOrNull()
    }
    var selectedFg by remember(editingProduction?.id, initialFgItemId, initialBom?.id) {
        mutableStateOf(initialFgObj)
    }
    var showFgPicker by remember { mutableStateOf(false) }

    val fgVariants = remember(selectedFg?.id) {
        selectedFg?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    // Keyed strictly on initial args so switching FG dropdown never snaps back to initialVariantName
    var selectedVariant by remember(editingProduction?.id, initialFgItemId, initialVariantName, initialBom?.id) {
        val initVars = initialFgObj?.let { parseVariants(it.variantsJson) } ?: emptyList()
        val matchesInitBom = initialBom != null && initialBom.variantName.trim().equals(initialVariantName.trim(), true)
        mutableStateOf(
            when {
                editingProduction != null -> AccountingEngine.parseProdVariant(editingProduction)
                initialVariantName.isNotBlank() && (initVars.isEmpty() || matchesInitBom || initVars.any { it.name.equals(initialVariantName, true) }) -> initialVariantName
                initVars.isNotEmpty() -> initVars.first().name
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

    // Never key on boms.size so background Room updates never wipe unsaved edits
    var activeBom by remember(editingProduction?.id, initialFgItemId, initialBom?.id) {
        mutableStateOf(
            if (editingProduction != null) boms.find { it.id == editingProduction.bomId } ?: pickMatchingBom(initialFgObj?.id, selectedVariant)
            else if (initialBom != null && initialBom.fgId == initialFgObj?.id && initialBom.variantName.trim().equals(selectedVariant.trim(), true)) initialBom
            else pickMatchingBom(initialFgObj?.id, selectedVariant)
        )
    }

    var qtyText by remember(editingProduction?.id, initialFgItemId, initialBom?.id) {
        mutableStateOf(
            editingProduction?.let { fmtMfgNum(it.qtyProduced) }
                ?: activeBom?.takeIf { it.outQty.isFinite() && it.outQty > 0.0 }?.let { fmtMfgNum(it.outQty) }
                ?: "1"
        )
    }
    var batchNote by remember(editingProduction?.id) {
        mutableStateOf(editingProduction?.let { AccountingEngine.stripInternalTags(it.note) }.orEmpty())
    }
    var dateIso by remember(editingProduction?.id) {
        mutableStateOf(editingProduction?.date?.ifBlank { today } ?: today)
    }
    var unit by remember(selectedFg?.id) { mutableStateOf(selectedFg?.unit?.ifBlank { "Unit" } ?: "Unit") }
    var payMode by remember(editingProduction?.id) {
        val saved = editingProduction?.let { AccountingEngine.parseProdPayMode(it) } ?: "Cost Only"
        mutableStateOf(if (saved == "Split") "Cash" else saved)
    }
    var payModeTouched by remember(editingProduction?.id) { mutableStateOf(editingProduction != null) }
    val origProdBankName = remember(editingProduction?.id) {
        editingProduction?.let { AccountingEngine.parseProdBankName(it).trim() }.orEmpty()
    }
    var selectedBank by remember(editingProduction?.id) {
        mutableStateOf(
            if (origProdBankName.isNotBlank()) banks.find { it.name.equals(origProdBankName, true) }
            else banks.firstOrNull()
        )
    }
    LaunchedEffect(banks) {
        val cur = selectedBank
        selectedBank = if (cur != null) {
            banks.find { it.id == cur.id }
        } else if (origProdBankName.isNotBlank()) {
            banks.find { it.name.equals(origProdBankName, true) }
        } else {
            banks.firstOrNull()
        }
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
        prodManualRateKeys.clear()
        if (bom != null) {
            baseOutQty = bom.outQty.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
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
                    if (sumBank.isNotBlank()) {
                        banks.find { it.name.equals(sumBank, true) }?.let { selectedBank = it }
                    }
                }
            } else if (!payModeTouched) {
                payMode = if (baseExtras.any { it.amount > 0.005 }) "Cash" else "Cost Only"
            }
        } else {
            baseOutQty = 1.0
            if (!payModeTouched) payMode = "Cost Only"
        }
    }

    // Initial load only — FG dropdown & variant chip onClick handlers drive reloads explicitly so Room emits never wipe edits
    LaunchedEffect(editingProduction?.id, initialFgItemId, initialBom?.id) {
        if (editingProduction != null) {
            val savedMats = AccountingEngine.parseProdMatsSnapshot(editingProduction)
            val savedExtras = AccountingEngine.parseProdExtrasSnapshot(editingProduction)
            if (savedMats.isNotEmpty() || savedExtras.isNotEmpty()) {
                baseOutQty = editingProduction.qtyProduced.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
                baseMats.clear(); baseMats.addAll(savedMats)
                baseExtras.clear(); baseExtras.addAll(savedExtras)
            } else {
                loadFromBom(activeBom)
            }
            // Protect historical batch rates from accidental one-tap Auto Avg overwrite
            prodManualRateKeys.clear()
            baseMats.forEach { m ->
                val rInfo = liveRmRates[m.itemId]
                if (rInfo != null && rInfo.hasCostHistory && rInfo.weightedAvgRate > 0.0 &&
                    kotlin.math.abs(m.rate - rInfo.weightedAvgRate) > 0.01
                ) {
                    val k = rmRateKey(m)
                    if (k !in prodManualRateKeys) prodManualRateKeys.add(k)
                }
            }
        } else {
            val matched = pickMatchingBom(selectedFg?.id, selectedVariant)
            activeBom = matched
            loadFromBom(matched)
            qtyText = matched?.takeIf { it.outQty.isFinite() && it.outQty > 0.0 }?.let { fmtMfgNum(it.outQty) } ?: "1"
        }
    }

    var showRmDialog by remember { mutableStateOf(false) }
    var editingRmIdx by remember { mutableStateOf<Int?>(null) }
    var showExtraDialog by remember { mutableStateOf(false) }
    var editingExtraIdx by remember { mutableStateOf<Int?>(null) }

    val parsedQtyProduced = AccountingEngine.parseFiniteDoubleOrNull(qtyText)
    val qtyProducedVal = parsedQtyProduced?.takeIf { it > 0.0 } ?: 0.0
    val displayFactor = AccountingEngine.computeBatchDisplayFactor(qtyProducedVal, baseOutQty)
    val scaledMats = baseMats.map { m -> m.copy(qty = m.qty * displayFactor) }
    val scaledExtras = baseExtras.map { ex -> ex.copy(amount = ex.amount * displayFactor) }

    val rmTotalCost = scaledMats.sumOf { it.qty * it.rate }
    val exTotalCost = scaledExtras.sumOf { it.amount }
    val grandTotalCost = rmTotalCost + exTotalCost
    val unitCostVal = if (qtyProducedVal > 0.0) grandTotalCost / qtyProducedVal else grandTotalCost
    val origProdNoteClean = remember(editingProduction?.id) {
        editingProduction?.let { AccountingEngine.stripInternalTags(it.note).trim() }.orEmpty()
    }
    val origProdVariantClean = remember(editingProduction?.id) {
        editingProduction?.let { AccountingEngine.parseProdVariant(it) }.orEmpty()
    }
    val origProdDateClean = remember(editingProduction?.id) {
        editingProduction?.date?.ifBlank { today }.orEmpty()
    }
    val hasUnsavedBatchChanges = if (editingProduction != null) {
        hasBatchEdits ||
            selectedVariant != origProdVariantClean ||
            dateIso != origProdDateClean ||
            selectedGodown.trim() != oldProdGodown.trim() ||
            AccountingEngine.stripInternalTags(batchNote).trim() != origProdNoteClean ||
            (parsedQtyProduced != null && kotlin.math.abs(parsedQtyProduced - editingProduction.qtyProduced) > 0.0001)
    } else {
        hasBatchEdits
    }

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
                                if (hasUnsavedBatchChanges) pendingSavedSlipAction = "TEXT"
                                else NativeExportUtils.shareProductionSlipText(context, firm, ep, selectedFg, activeBom)
                            }) {
                                Icon(Icons.Default.Share, contentDescription = "Share Production Slip", tint = SuccessGreen)
                            }
                            IconButton(onClick = {
                                if (hasUnsavedBatchChanges) pendingSavedSlipAction = "PDF"
                                else NativeExportUtils.generateProductionSlipPdf(context, firm, ep, selectedFg, activeBom)
                            }) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Production Slip PDF", tint = primaryTone)
                            }
                        }
                        selectedFg?.let { fg ->
                            IconButton(onClick = {
                                if (hasUnsavedBatchChanges) showConfirmLeaveForBom = true
                                else onEditBomFormula(fg.id, selectedVariant, activeBom)
                            }) {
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
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    onClick = {
                        if (isSaving) return@Button
                        val fg = selectedFg
                        if (fg == null) {
                            Toast.makeText(context, "Finished Good select karein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (parsedQtyProduced == null || parsedQtyProduced <= 0.0) {
                            Toast.makeText(context, "Valid Manufacturing Quantity (> 0) dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (!grandTotalCost.isFinite() || !unitCostVal.isFinite()) {
                            Toast.makeText(context, "Batch cost invalid hai — RM / Extra rates check karein", Toast.LENGTH_SHORT).show()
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
                            materialsJson = mfgGson.toJson(scaledMats),
                            extraListJson = mfgGson.toJson(scaledExtras)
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
                                AccountingEngine.stripInternalTags(batchNote).trim(),
                                alsoUpdateBom,
                                selectedGodown
                            )
                        }
                        val defaultGodownName = godowns.firstOrNull()?.name.orEmpty()
                        val oldUsedItems = editingProduction?.let { ep ->
                            AccountingEngine.parseProdUsedList(ep.note).filter { !it.isFg && it.itemId != 0L }
                        } ?: emptyList()
                        val oldUsedVarMap = oldUsedItems
                            .groupBy { it.itemId to it.variantName.trim().lowercase(Locale.US) }
                            .mapValues { (_, list) -> list.sumOf { it.qty } }
                        val oldUsedGdnMap = oldUsedItems
                            .groupBy { it.itemId to it.godownName.orEmpty().ifBlank { oldProdGodown }.trim().lowercase(Locale.US) }
                            .mapValues { (_, list) -> list.sumOf { it.qty } }

                        val selfRefWarnings = scaledMats
                            .filter { isSelfRefMaterial(it.itemId, it.name, fg.id, fg.name) }
                            .map { sm -> "Self-RM: ${sm.name} (Finished Good khud raw material ke roop me hai — circular stock!)" }

                        val stockWarnings = mutableListOf<String>()
                        scaledMats.forEach { sm ->
                            if (sm.itemId == 0L || sm.qty <= 0.0) return@forEach
                            val rmItem = items.find { it.id == sm.itemId } ?: return@forEach
                            val vKey = sm.variantName?.trim().orEmpty()
                            val rmVars = parseVariants(rmItem.variantsJson)
                            val unitLbl = rmItem.unit.ifBlank { sm.unit }
                            var warnedVariant = false
                            if (vKey.isNotBlank() && rmVars.isNotEmpty()) {
                                val varStock = rmVars.find { it.name.trim().equals(vKey, true) }?.stock ?: 0.0
                                val availVar = varStock + (oldUsedVarMap[sm.itemId to vKey.lowercase(Locale.US)] ?: 0.0)
                                val afterVar = availVar - sm.qty
                                if (availVar <= 0.0 || afterVar < -0.0001) {
                                    stockWarnings.add("${rmItem.name} ($vKey): Avail ${fmtMfgNum(availVar)} → After ${fmtMfgNum(afterVar)} $unitLbl")
                                    warnedVariant = true
                                }
                            }
                            if (selectedGodown.isNotBlank()) {
                                val gdnRaw = AccountingEngine.computeAvailableGodownStock(
                                    rmItem.godownStocksJson,
                                    rmItem.stock,
                                    selectedGodown,
                                    defaultGodownName
                                )
                                val availGdn = gdnRaw + (oldUsedGdnMap[sm.itemId to selectedGodown.trim().lowercase(Locale.US)] ?: 0.0)
                                val afterGdn = availGdn - sm.qty
                                if (availGdn <= 0.0 || afterGdn < -0.0001) {
                                    stockWarnings.add("${rmItem.name} [$selectedGodown]: Avail ${fmtMfgNum(availGdn)} → After ${fmtMfgNum(afterGdn)} $unitLbl (Total: ${fmtMfgNum(rmItem.stock)})")
                                }
                            } else if (!warnedVariant && (vKey.isBlank() || rmVars.isEmpty())) {
                                val availTot = rmItem.stock + (oldUsedVarMap[sm.itemId to vKey.lowercase(Locale.US)] ?: 0.0)
                                val afterTot = availTot - sm.qty
                                if (availTot <= 0.0 || afterTot < -0.0001) {
                                    stockWarnings.add("${rmItem.name}: Avail ${fmtMfgNum(availTot)} → After ${fmtMfgNum(afterTot)} $unitLbl")
                                }
                            }
                        }
                        val allWarnings = selfRefWarnings + stockWarnings
                        if (allWarnings.isNotEmpty()) {
                            val dlgTitle = when {
                                selfRefWarnings.isNotEmpty() && stockWarnings.isNotEmpty() -> "Production Warnings"
                                selfRefWarnings.isNotEmpty() -> "Self-Reference Raw Material Warning"
                                else -> "Low / Zero Raw Material Warning"
                            }
                            pendingRmWarning = Triple(dlgTitle, allWarnings, proceedAction)
                        } else {
                            proceedAction()
                        }
                    }
                ) {
                    Text(
                        when {
                            isSaving -> "Saving..."
                            editingProduction != null -> "Update Manufacturing"
                            else -> "Manufacture"
                        },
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
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = selectedFg?.name ?: "Select Finished Good",
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                label = { Text("Finished Good Item") },
                                trailingIcon = { Icon(Icons.Default.Search, contentDescription = "Search Item", tint = BrandBlue, modifier = Modifier.size(19.dp)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showFgPicker = true }
                            )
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
                                                qtyText = matched?.takeIf { it.outQty.isFinite() && it.outQty > 0.0 }?.let { fmtMfgNum(it.outQty) } ?: "1"
                                                hasBatchEdits = false
                                            } else {
                                                hasBatchEdits = true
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
                        onValueChange = {
                            val clean = sanitizeMfgDecimalInput(qtyText, it)
                            if (clean != qtyText) {
                                qtyText = clean
                                hasBatchEdits = true
                            }
                        },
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
                        Box(modifier = Modifier.weight(1.2f)) {
                            OutlinedTextField(
                                value = formatDisplayDateSlash(dateIso),
                                onValueChange = { },
                                readOnly = true,
                                singleLine = true,
                                label = { Text("Date") },
                                trailingIcon = {
                                    Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable {
                                        showAndroidDatePicker(context, dateIso) { picked ->
                                            if (picked != dateIso) {
                                                dateIso = picked
                                                hasBatchEdits = true
                                            }
                                        }
                                    }
                            )
                        }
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
                                        onClick = {
                                            if (!isSel) {
                                                selectedGodown = g.name
                                                hasBatchEdits = true
                                            }
                                        },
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
                                            selected = rmRateMode == "WEIGHTED_AVG" && prodManualRateKeys.isEmpty(),
                                            onClick = {
                                                val hasManual = baseMats.any { rmRateKey(it) in prodManualRateKeys }
                                                if (hasManual) {
                                                    showProdConfirmResetAvg = true
                                                } else {
                                                    rmRateMode = "WEIGHTED_AVG"
                                                    val updated = baseMats.map { m ->
                                                        m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates))
                                                    }
                                                    baseMats.clear()
                                                    baseMats.addAll(updated)
                                                    hasBatchEdits = true
                                                }
                                            },
                                            label = { Text("Auto Avg", fontSize = 9.5.sp) }
                                        )
                                        FilterChip(
                                            selected = rmRateMode == "LATEST" && prodManualRateKeys.isEmpty(),
                                            onClick = {
                                                rmRateMode = "LATEST"
                                                val lockedCnt = baseMats.count { rmRateKey(it) in prodManualRateKeys }
                                                val updated = baseMats.map { m ->
                                                    if (rmRateKey(m) in prodManualRateKeys) m
                                                    else m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "LATEST", liveRmRates))
                                                }
                                                baseMats.clear()
                                                baseMats.addAll(updated)
                                                hasBatchEdits = true
                                                if (lockedCnt > 0) {
                                                    Toast.makeText(context, "Latest Rate applied ($lockedCnt manual locked safe)", Toast.LENGTH_SHORT).show()
                                                }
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

                val prodSelfRefMats = scaledMats.filter { isSelfRefMaterial(it.itemId, it.name, selectedFg?.id, selectedFg?.name.orEmpty()) }
                if (prodSelfRefMats.isNotEmpty()) {
                    Surface(
                        color = WarningOrange.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Warning: ${prodSelfRefMats.size} raw material Finished Good se hi match karta hai (self-reference / circular stock). Agar repacking nahi hai to ise remove ya replace karein.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDark,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
                if (scaledMats.isEmpty()) {
                    Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Koi raw material add nahi hai. '+ Add More' se raw material dalein.", fontSize = 12.sp, color = TextMuted, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    scaledMats.forEachIndexed { idx, sm ->
                        val rKey = rmRateKey(sm)
                        MfgRawMaterialCard(
                            mat = sm,
                            liveRateInfo = liveRmRates[sm.itemId],
                            isRateLocked = rKey in prodManualRateKeys,
                            onEdit = { editingRmIdx = idx; showRmDialog = true },
                            onDelete = {
                                baseMats.removeAt(idx)
                                if (baseMats.none { rmRateKey(it) == rKey }) prodManualRateKeys.remove(rKey)
                                hasBatchEdits = true
                            }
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
                    border = BorderStroke(1.dp, BrandBlueLight),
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
                                        hasBatchEdits = true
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
                                    val distinctSplitBanks = scaledExtras
                                        .filter { it.amount > 0.009 && AccountingEngine.resolveExtraPayMode(it, payMode) == "Bank / UPI" }
                                        .map { AccountingEngine.resolveExtraBankName(it, fbBank, payMode).ifBlank { "Unassigned" } }
                                        .distinct()
                                    OutlinedTextField(
                                        value = shownBank,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = {
                                            Text(
                                                when {
                                                    isSplitMode && distinctSplitBanks.size > 1 -> "Default Bank (Confirm to Apply All)"
                                                    isSplitMode -> "Bank for Bank/UPI Items"
                                                    else -> "Paid From Bank Account *"
                                                }
                                            )
                                        },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = bankExp, onDismissRequest = { bankExp = false }) {
                                        banks.forEach { b ->
                                            DropdownMenuItem(text = { Text(b.name) }, onClick = {
                                                bankExp = false
                                                if (isSplitMode && distinctSplitBanks.size > 1) {
                                                    pendingSplitBankOverride = b to distinctSplitBanks
                                                } else {
                                                    payModeTouched = true
                                                    selectedBank = b
                                                    for (i in baseExtras.indices) {
                                                        if (AccountingEngine.resolveExtraPayMode(baseExtras[i], payMode) == "Bank / UPI") {
                                                            baseExtras[i] = baseExtras[i].copy(payMode = "Bank / UPI", bankName = b.name)
                                                        }
                                                    }
                                                    hasBatchEdits = true
                                                }
                                            })
                                        }
                                    }
                                }
                                if (summaryExtraBank.isNotBlank() && banks.none { it.name.equals(summaryExtraBank, true) }) {
                                    Text(
                                        "Purana bank \"$summaryExtraBank\" delete ho chuka hai — naya bank account select karein ya Cash chunein.",
                                        fontSize = 11.sp,
                                        color = WarningOrange,
                                        fontWeight = FontWeight.SemiBold
                                    )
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
                            onDelete = {
                                baseExtras.removeAt(idx)
                                hasBatchEdits = true
                            }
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

            Surface(
                color = Color.White,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Batch Note / Remarks (Optional)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                    OutlinedTextField(
                        value = batchNote,
                        onValueChange = {
                            if (it != batchNote) {
                                batchNote = it
                                hasBatchEdits = true
                            }
                        },
                        placeholder = { Text("e.g. Lot / batch no., operator name, remarks...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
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
                val normalizedRm = updatedBatchRm.copy(
                    qty = AccountingEngine.normalizeScaledBatchValue(updatedBatchRm.qty, displayFactor)
                )
                val idx = editingRmIdx
                val prevKey = idx?.let { baseMats.getOrNull(it) }?.let { rmRateKey(it) }
                val newKey = rmRateKey(normalizedRm)
                if (idx != null && idx in baseMats.indices) baseMats[idx] = normalizedRm else baseMats.add(normalizedRm)
                if (prevKey != null && prevKey != newKey && baseMats.none { rmRateKey(it) == prevKey }) {
                    prodManualRateKeys.remove(prevKey)
                }
                val rInfo = liveRmRates[normalizedRm.itemId]
                if (rInfo != null && rInfo.hasCostHistory) {
                    val isAvg = kotlin.math.abs(normalizedRm.rate - rInfo.weightedAvgRate) <= 0.01
                    val isLatest = kotlin.math.abs(normalizedRm.rate - rInfo.latestRate) <= 0.01
                    if (!isAvg && !isLatest) {
                        if (newKey !in prodManualRateKeys) prodManualRateKeys.add(newKey)
                    } else {
                        prodManualRateKeys.remove(newKey)
                    }
                }
                hasBatchEdits = true
                showRmDialog = false
                editingRmIdx = null
            }
        )
    }

    pendingRmWarning?.let { (warnTitle, warnLines, proceed) ->
        AlertDialog(
            onDismissRequest = { pendingRmWarning = null },
            title = { Text(warnTitle, fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Batch save karne se pehle yeh alerts check karein:", fontSize = 12.5.sp, color = TextDark)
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

    pendingSplitBankOverride?.let { (targetBank, oldBanksList) ->
        AlertDialog(
            onDismissRequest = { pendingSplitBankOverride = null },
            title = { Text("Update All Bank Items?", fontWeight = FontWeight.Bold, color = BrandBlue) },
            text = {
                Text(
                    "Is batch me alag-alag banks selected hain (${oldBanksList.joinToString(", ")}). Kya sabhi Bank/UPI cost heads ko \"${targetBank.name}\" par set karna chahte hain?"
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    onClick = {
                        pendingSplitBankOverride = null
                        payModeTouched = true
                        selectedBank = targetBank
                        for (i in baseExtras.indices) {
                            if (AccountingEngine.resolveExtraPayMode(baseExtras[i], payMode) == "Bank / UPI") {
                                baseExtras[i] = baseExtras[i].copy(payMode = "Bank / UPI", bankName = targetBank.name)
                            }
                        }
                        hasBatchEdits = true
                        Toast.makeText(context, "Sabhi Bank/UPI items ${targetBank.name} par update ho gaye", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Apply to All") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        pendingSplitBankOverride = null
                        payModeTouched = true
                        selectedBank = targetBank
                        hasBatchEdits = true
                    }) { Text("Only Default") }
                    TextButton(onClick = { pendingSplitBankOverride = null }) { Text("Cancel") }
                }
            }
        )
    }

    if (showProdConfirmResetAvg) {
        val lockCnt = baseMats.count { rmRateKey(it) in prodManualRateKeys }
        AlertDialog(
            onDismissRequest = { showProdConfirmResetAvg = false },
            title = { Text("Reset Manual Rates?", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = { Text("$lockCnt raw material par custom manual rate set hai. Kya sabhi ko Auto Moving Avg par reset karna chahte hain?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    onClick = {
                        showProdConfirmResetAvg = false
                        prodManualRateKeys.clear()
                        rmRateMode = "WEIGHTED_AVG"
                        val updated = baseMats.map { m ->
                            m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates))
                        }
                        baseMats.clear()
                        baseMats.addAll(updated)
                        hasBatchEdits = true
                        Toast.makeText(context, "Sabhi batch rates Moving Avg par reset ho gaye!", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Reset All") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        showProdConfirmResetAvg = false
                        rmRateMode = "WEIGHTED_AVG"
                        val updated = baseMats.map { m ->
                            if (rmRateKey(m) in prodManualRateKeys) m
                            else m.copy(rate = AccountingEngine.resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates))
                        }
                        baseMats.clear()
                        baseMats.addAll(updated)
                        hasBatchEdits = true
                        Toast.makeText(context, "Unlocked rows Auto Avg par update ho gaye", Toast.LENGTH_SHORT).show()
                    }) { Text("Keep Manual") }
                    TextButton(onClick = { showProdConfirmResetAvg = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (showExtraDialog) {
        val currentEditScaled = editingExtraIdx?.let { scaledExtras.getOrNull(it) }
        AddEditExtraCostDialog(
            existing = currentEditScaled,
            banks = banks,
            defaultPayMode = currentEditScaled?.let { AccountingEngine.resolveExtraPayMode(it, payMode) } ?: payMode.ifBlank { "Cash" },
            defaultBankName = selectedBank?.name.orEmpty().ifBlank { origProdBankName },
            helperNote = "Is batch me isi account se amount adjust hoga (baaki cost heads alag rakh sakte hain).",
            onDismiss = { showExtraDialog = false; editingExtraIdx = null },
            onSave = { updatedBatchEx ->
                val normalizedEx = updatedBatchEx.copy(
                    amount = AccountingEngine.normalizeScaledBatchValue(updatedBatchEx.amount, displayFactor)
                )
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
                hasBatchEdits = true
                showExtraDialog = false
                editingExtraIdx = null
            }
        )
    }

    if (showFgPicker && editingProduction == null) {
        MfgItemSearchPickerDialog(
            title = "Select Finished Good",
            items = items,
            selectedItemId = selectedFg?.id,
            subtitleFor = { itm ->
                val vc = parseVariants(itm.variantsJson).size
                val bomCnt = boms.count { it.fgId == itm.id }
                buildList {
                    add("Stk: ${fmtMfgNum(itm.stock)} ${itm.unit.ifBlank { "Unit" }}")
                    if (vc > 0) add("$vc Sizes")
                    if (bomCnt > 0) add("$bomCnt BOM")
                }.joinToString(" • ")
            },
            onSelect = { itm ->
                selectedFg = itm
                unit = itm.unit.ifBlank { "Unit" }
                val vars = parseVariants(itm.variantsJson)
                selectedVariant = vars.firstOrNull()?.name ?: ""
                val matched = pickMatchingBom(itm.id, selectedVariant)
                activeBom = matched
                loadFromBom(matched)
                qtyText = matched?.takeIf { it.outQty.isFinite() && it.outQty > 0.0 }?.let { fmtMfgNum(it.outQty) } ?: "1"
                hasBatchEdits = false
                showFgPicker = false
            },
            onDismiss = { showFgPicker = false }
        )
    }

    pendingSavedSlipAction?.let { actionKind ->
        val ep = editingProduction
        if (ep != null) {
            AlertDialog(
                onDismissRequest = { pendingSavedSlipAction = null },
                title = { Text("Unsaved Batch Changes", fontWeight = FontWeight.Bold, color = WarningOrange) },
                text = {
                    Text("Is batch me unsaved changes hain. Abhi Share / PDF last saved batch snapshot dikhayega. Kya aap saved snapshot share karna chahte hain?")
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        onClick = {
                            pendingSavedSlipAction = null
                            if (actionKind == "TEXT") {
                                NativeExportUtils.shareProductionSlipText(context, firm, ep, selectedFg, activeBom)
                            } else {
                                NativeExportUtils.generateProductionSlipPdf(context, firm, ep, selectedFg, activeBom)
                            }
                        }
                    ) { Text(if (actionKind == "TEXT") "Share Saved" else "Open Saved PDF") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingSavedSlipAction = null }) { Text("Cancel") }
                }
            )
        } else {
            pendingSavedSlipAction = null
        }
    }

    if (showConfirmLeaveForBom) {
        val fgTarget = selectedFg
        AlertDialog(
            onDismissRequest = { showConfirmLeaveForBom = false },
            title = { Text("Discard Unsaved Changes?", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = { Text("BOM Formula kholne par is batch ke unsaved changes discard ho jayenge. Continue karein?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        showConfirmLeaveForBom = false
                        fgTarget?.let { fg -> onEditBomFormula(fg.id, selectedVariant, activeBom) }
                    }
                ) { Text("Open BOM Editor") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmLeaveForBom = false }) { Text("Stay") }
            }
        )
    }
}

// ---------- SHARED CLEAN CARDS & DIALOGS (MATCHING 1000179882.jpg & 1000179883.jpg!) ----------

@Composable
private fun MfgRawMaterialCard(
    mat: BomMaterial,
    liveRateInfo: AccountingEngine.LiveRmRate? = null,
    isRateLocked: Boolean = false,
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
private fun MfgItemSearchPickerDialog(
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
