package com.salab.accounting.features.tracking

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.MfgYieldLogEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.showAndroidDatePicker
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MfgYieldSheet(
    firmId: Long,
    productions: List<ProductionEntity>,
    yieldLogs: List<MfgYieldLogEntity>,
    hidePurchaseCost: Boolean = false,
    lockDelete: Boolean = false,
    onSaveLog: suspend (MfgYieldLogEntity) -> Unit,
    onDeleteLog: suspend (MfgYieldLogEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var showEditor by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<MfgYieldLogEntity?>(null) }

    val prodById = remember(productions) { productions.associateBy { it.id } }
    val totalRecovery = remember(yieldLogs) { yieldLogs.sumOf { it.scrapValue + it.byProductValue } }
    val totalWaste = remember(yieldLogs) { yieldLogs.sumOf { it.wastageQty + it.scrapQty } }
    val avgYieldPct = remember(yieldLogs) {
        val valid = yieldLogs.filter { it.expectedQty > 0.0 }
        if (valid.isEmpty()) 0.0
        else valid.sumOf { (it.actualGoodQty / it.expectedQty) * 100.0 } / valid.size
    }

    val canvasBg = MaterialTheme.colorScheme.background
    val primaryTone = MaterialTheme.colorScheme.primary

    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        Column {
                            Text("Wastage, Scrap & By-Products", fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp, color = TextDark)
                            Text("Batch yield % & net cost recovery", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editingLog = null; showEditor = true },
                containerColor = primaryTone,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "Log Yield / Wastage")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiniStatCard("Avg Yield", if (avgYieldPct > 0.0) "${"%.1f".format(Locale.US, avgYieldPct)}%" else "-", "${yieldLogs.size} log(s)", SuccessGreen, SuccessLight, Modifier.weight(1f))
                MiniStatCard("Loss / Scrap", fmtItemNum(totalWaste), "Total units", WarningOrange, WarningLight, Modifier.weight(1f))
                MiniStatCard("Recovery", if (hidePurchaseCost) "•••" else "$curSym ${"%.0f".format(Locale.US, totalRecovery)}", "Credit", primaryTone, MaterialTheme.colorScheme.primaryContainer, Modifier.weight(1f))
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            if (yieldLogs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Abhi koi wastage / scrap log nahi hai. + button se kisi production batch ka actual yield & recovery save karein.",
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(yieldLogs, key = { it.id }) { log ->
                        val grossCost = prodById[log.productionId]?.totalCost ?: 0.0
                        val m = MfgYieldCalculator.computeMetrics(
                            expectedQty = log.expectedQty,
                            actualGoodQty = log.actualGoodQty,
                            explicitWastageQty = log.wastageQty,
                            scrapQty = log.scrapQty,
                            scrapValue = log.scrapValue,
                            byProductValue = log.byProductValue,
                            grossBatchCost = grossCost
                        )
                        val lowYield = MfgYieldCalculator.isAbnormalLoss(m.yieldPct)
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(if (lowYield) 1.dp else 0.8.dp, if (lowYield) WarningOrange.copy(alpha = 0.5f) else BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable {
                                editingLog = log
                                showEditor = true
                            }
                        ) {
                            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(log.fgName, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${TrackingDateHelper.formatDisplayShort(log.batchDate)} • Good ${fmtItemNum(m.actualGoodQty)} / ${fmtItemNum(m.expectedQty)}", fontSize = 11.5.sp, color = TextMuted)
                                    }
                                    Surface(color = if (lowYield) WarningLight else SuccessLight, shape = RoundedCornerShape(8.dp)) {
                                        Text("Yield ${"%.1f".format(Locale.US, m.yieldPct)}%", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (lowYield) WarningOrange else SuccessGreen, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        "Waste: ${fmtItemNum(m.wastageQty)} • Scrap: ${fmtItemNum(m.scrapQty)}${if (log.byProductName.isNotBlank()) " • By-prod: ${log.byProductName} (${fmtItemNum(log.byProductQty)})" else ""}",
                                        fontSize = 11.sp,
                                        color = TextDark,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (!hidePurchaseCost && (m.totalRecoveryCredit > 0.0 || m.netUnitCost > 0.0)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Recovery: $curSym ${"%.2f".format(Locale.US, m.totalRecoveryCredit)}", fontSize = 11.sp, color = primaryTone, fontWeight = FontWeight.SemiBold)
                                        if (m.netUnitCost > 0.0) {
                                            Text("Net Unit Cost: $curSym ${"%.2f".format(Locale.US, m.netUnitCost)}", fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.Bold)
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

    if (showEditor) {
        MfgYieldEditorDialog(
            firmId = firmId,
            productions = productions,
            existing = editingLog,
            todayIso = today,
            canDelete = !lockDelete && editingLog != null,
            onSave = { entity ->
                val prevDt = editingLog?.batchDate.orEmpty()
                if ((entity.batchDate.isNotBlank() && AppPrefs.isDateLocked(context, firmId, entity.batchDate)) ||
                    (prevDt.isNotBlank() && AppPrefs.isDateLocked(context, firmId, prevDt))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@MfgYieldEditorDialog
                }
                showEditor = false
                editingLog = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveLog(entity) }
                    Toast.makeText(context, "Yield log saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                if (entity.batchDate.isNotBlank() && AppPrefs.isDateLocked(context, firmId, entity.batchDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Delete blocked.", Toast.LENGTH_LONG).show()
                    return@MfgYieldEditorDialog
                }
                showEditor = false
                editingLog = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteLog(entity) }
                    Toast.makeText(context, "Yield log deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showEditor = false; editingLog = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MfgYieldEditorDialog(
    firmId: Long,
    productions: List<ProductionEntity>,
    existing: MfgYieldLogEntity?,
    todayIso: String,
    canDelete: Boolean,
    onSave: (MfgYieldLogEntity) -> Unit,
    onDelete: (MfgYieldLogEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var prodExpanded by remember { mutableStateOf(false) }
    var linkedProd by remember(existing?.id) { mutableStateOf(existing?.let { e -> productions.find { it.id == e.productionId } }) }
    var fgName by remember(existing?.id) { mutableStateOf(existing?.fgName ?: "") }
    var batchDate by remember(existing?.id) { mutableStateOf(existing?.batchDate ?: todayIso) }
    var expQtyText by remember(existing?.id) { mutableStateOf(existing?.expectedQty?.let { fmtItemNum(it) } ?: "") }
    var goodQtyText by remember(existing?.id) { mutableStateOf(existing?.actualGoodQty?.let { fmtItemNum(it) } ?: "") }
    var wasteQtyText by remember(existing?.id) { mutableStateOf(existing?.wastageQty?.let { fmtItemNum(it) } ?: "") }
    var scrapQtyText by remember(existing?.id) { mutableStateOf(existing?.scrapQty?.let { fmtItemNum(it) } ?: "0") }
    var scrapValText by remember(existing?.id) { mutableStateOf(existing?.scrapValue?.let { fmtItemNum(it) } ?: "0") }
    var byProdName by remember(existing?.id) { mutableStateOf(existing?.byProductName ?: "") }
    var byProdQtyText by remember(existing?.id) { mutableStateOf(existing?.byProductQty?.let { fmtItemNum(it) } ?: "0") }
    var byProdValText by remember(existing?.id) { mutableStateOf(existing?.byProductValue?.let { fmtItemNum(it) } ?: "0") }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }
    var err by remember { mutableStateOf("") }

    val preview = MfgYieldCalculator.computeMetrics(
        expectedQty = expQtyText.toDoubleOrNull() ?: 0.0,
        actualGoodQty = goodQtyText.toDoubleOrNull() ?: 0.0,
        explicitWastageQty = wasteQtyText.takeIf { it.isNotBlank() }?.toDoubleOrNull(),
        scrapQty = scrapQtyText.toDoubleOrNull() ?: 0.0,
        scrapValue = scrapValText.toDoubleOrNull() ?: 0.0,
        byProductValue = byProdValText.toDoubleOrNull() ?: 0.0,
        grossBatchCost = linkedProd?.totalCost ?: 0.0
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text(if (existing == null) "Log Yield & Scrap" else "Edit Yield Log", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (productions.isNotEmpty()) {
                    ExposedDropdownMenuBox(expanded = prodExpanded, onExpandedChange = { prodExpanded = !prodExpanded }) {
                        OutlinedTextField(
                            value = linkedProd?.let { "${it.fgName} (${fmtItemNum(it.qtyProduced)} • ${it.date})" } ?: "",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Link Production Batch (Optional)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = prodExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = prodExpanded, onDismissRequest = { prodExpanded = false }) {
                            productions.take(15).forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.fgName} • Qty ${fmtItemNum(p.qtyProduced)} • ${p.date}") },
                                    onClick = {
                                        linkedProd = p
                                        fgName = p.fgName
                                        batchDate = p.date
                                        if (expQtyText.isBlank()) expQtyText = fmtItemNum(p.qtyProduced)
                                        if (goodQtyText.isBlank()) goodQtyText = fmtItemNum(p.qtyProduced)
                                        prodExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(value = fgName, onValueChange = { fgName = it; err = "" }, label = { Text("Finished Good / Batch Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = batchDate,
                    onValueChange = { batchDate = it },
                    label = { Text("Batch Date") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showAndroidDatePicker(context, batchDate.ifBlank { todayIso }) { batchDate = it } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = expQtyText, onValueChange = { expQtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Expected Qty *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = goodQtyText, onValueChange = { goodQtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Good Qty *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = wasteQtyText, onValueChange = { wasteQtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Wastage Qty") }, placeholder = { Text("auto", fontSize = 11.sp) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = scrapQtyText, onValueChange = { scrapQtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Scrap Qty") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = scrapValText, onValueChange = { scrapValText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Scrap Recovery Value (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = byProdName, onValueChange = { byProdName = it }, label = { Text("By-Product Name (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = byProdQtyText, onValueChange = { byProdQtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("By-Prod Qty") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = byProdValText, onValueChange = { byProdValText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("By-Prod Value (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note / Reason") }, modifier = Modifier.fillMaxWidth())

                if (preview.expectedQty > 0.0) {
                    Surface(color = SurfaceTonal, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Yield: ${"%.1f".format(Locale.US, preview.yieldPct)}% • Auto Waste: ${fmtItemNum(preview.wastageQty)} • Credit: ₹${"%.0f".format(Locale.US, preview.totalRecoveryCredit)}${if (preview.netUnitCost > 0.0) " • Net ₹${"%.2f".format(Locale.US, preview.netUnitCost)}/u" else ""}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDark,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                if (err.isNotBlank()) Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (canDelete && existing != null) {
                    OutlinedButton(onClick = { onDelete(existing) }) { Text("Delete", color = SaleRed) }
                }
                Button(onClick = {
                    val exp = expQtyText.toDoubleOrNull() ?: 0.0
                    if (fgName.trim().isEmpty() || exp <= 0.0) {
                        err = "Finished Good name aur Expected Qty (>0) zaroori hain."
                        return@Button
                    }
                    onSave(
                        MfgYieldLogEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            productionId = linkedProd?.id ?: existing?.productionId ?: 0L,
                            fgId = linkedProd?.fgId ?: existing?.fgId ?: 0L,
                            fgName = fgName.trim(),
                            batchDate = batchDate.trim().ifBlank { todayIso },
                            expectedQty = exp,
                            actualGoodQty = (goodQtyText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            wastageQty = preview.wastageQty,
                            scrapQty = (scrapQtyText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            scrapValue = (scrapValText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            byProductName = byProdName.trim(),
                            byProductQty = (byProdQtyText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            byProductValue = (byProdValText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            note = note.trim()
                        )
                    )
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
