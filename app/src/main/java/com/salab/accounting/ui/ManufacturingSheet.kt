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
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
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
                        Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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
                        Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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

