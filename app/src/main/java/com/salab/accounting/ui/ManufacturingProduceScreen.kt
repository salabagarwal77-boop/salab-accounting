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
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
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
            Surface(color = CardWhite, shadowElevation = 10.dp) {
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
            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp)) {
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
                    Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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
                    color = CardWhite,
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
                color = CardWhite,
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

