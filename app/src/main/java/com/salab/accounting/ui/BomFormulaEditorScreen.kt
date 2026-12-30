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
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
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
            Surface(color = CardWhite, shadowElevation = 10.dp) {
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
            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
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
                Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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
                Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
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
            containerColor = CardWhite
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
                                color = CardWhite,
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

