package com.salab.accounting.features.tracking

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import com.salab.accounting.data.ItemBatchEntity
import com.salab.accounting.data.ItemEntity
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

object TrackingPrefs {
    private const val PREF_NAME = "salab_tracking_prefs"
    private const val KEY_BATCH_EXPIRY = "batch_expiry_alerts_enabled"
    private const val KEY_SERIAL_IMEI = "serial_imei_enabled"
    private const val KEY_MFG_YIELD = "mfg_yield_scrap_enabled"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isBatchExpiryEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BATCH_EXPIRY, false)

    fun setBatchExpiryEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BATCH_EXPIRY, enabled).apply()
    }

    fun isSerialImeiEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SERIAL_IMEI, false)

    fun setSerialImeiEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SERIAL_IMEI, enabled).apply()
    }

    fun isMfgYieldEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MFG_YIELD, true)

    fun setMfgYieldEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MFG_YIELD, enabled).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchExpirySheet(
    firmId: Long,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    hidePurchaseCost: Boolean = false,
    lockDelete: Boolean = false,
    onSaveBatch: suspend (ItemBatchEntity) -> Unit,
    onDeleteBatch: suspend (ItemBatchEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var filterBucket by remember { mutableStateOf("all") } // all | expired | 30d | 60d | 90d | safe
    var searchQuery by remember { mutableStateOf("") }
    var showEditor by remember { mutableStateOf(false) }
    var editingBatch by remember { mutableStateOf<ItemBatchEntity?>(null) }

    val entityById = remember(batches) { batches.associateBy { it.id } }
    val analyzed = remember(batches, today) {
        BatchExpiryAnalyzer.analyzeBatches(
            batches.map { b ->
                BatchInput(b.id, b.itemId, b.itemName, b.batchNo, b.mfgDate, b.expiryDate, b.qty, b.mrp, b.purchRate, b.supplierName)
            },
            today
        )
    }
    val summary = remember(analyzed) { BatchExpiryAnalyzer.summarize(analyzed) }

    val filtered = remember(analyzed, filterBucket, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        analyzed.filter { st ->
            val bucketOk = when (filterBucket) {
                "expired" -> st.bucket == ExpiryBucket.EXPIRED
                "30d" -> st.bucket == ExpiryBucket.DAYS_30
                "60d" -> st.bucket == ExpiryBucket.DAYS_60
                "90d" -> st.bucket == ExpiryBucket.DAYS_90
                "safe" -> st.bucket == ExpiryBucket.SAFE || st.bucket == ExpiryBucket.NO_EXPIRY
                else -> true
            }
            val qOk = q.isEmpty() ||
                st.batch.itemName.lowercase(Locale.US).contains(q) ||
                st.batch.batchNo.lowercase(Locale.US).contains(q) ||
                st.batch.supplierName.lowercase(Locale.US).contains(q)
            bucketOk && qOk
        }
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
                            Text("Batch & Expiry Alerts", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark)
                            Text("FEFO order • 30 / 60 / 90 day tracker", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editingBatch = null; showEditor = true },
                containerColor = primaryTone,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Batch")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // KPI summary strip
            Column(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniStatCard(
                        "Expired",
                        "${summary.expiredCount} lot(s)",
                        if (hidePurchaseCost) "Isolated" else "$curSym ${"%.0f".format(Locale.US, summary.expiredValue)}",
                        SaleRed,
                        SaleRedLight,
                        Modifier.weight(1f).clickable { filterBucket = "expired" }
                    )
                    MiniStatCard(
                        "≤ 30 Days",
                        "${summary.d30Count} lot(s)",
                        if (hidePurchaseCost) "Urgent" else "$curSym ${"%.0f".format(Locale.US, summary.d30Value)}",
                        WarningOrange,
                        WarningLight,
                        Modifier.weight(1f).clickable { filterBucket = "30d" }
                    )
                    MiniStatCard(
                        "31–90d",
                        "${summary.d60Count + summary.d90Count} lot(s)",
                        "Watch",
                        primaryTone,
                        MaterialTheme.colorScheme.primaryContainer,
                        Modifier.weight(1f).clickable { filterBucket = "60d" }
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search item, batch no., supplier...", fontSize = 13.sp, color = TextMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(19.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "all" to "All (${batches.size})",
                        "expired" to "Expired (${summary.expiredCount})",
                        "30d" to "≤30d (${summary.d30Count})",
                        "60d" to "31–60d (${summary.d60Count})",
                        "90d" to "61–90d (${summary.d90Count})",
                        "safe" to "Safe"
                    ).forEach { (k, lbl) ->
                        FilterChip(selected = filterBucket == k, onClick = { filterBucket = k }, label = { Text(lbl, fontSize = 11.sp) })
                    }
                }
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (batches.isEmpty()) "Abhi koi batch add nahi hai. + button se lot aur expiry add karein." else "Is filter me koi batch nahi mila.",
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
                    items(filtered, key = { it.batch.id }) { st ->
                        val bEntity = entityById[st.batch.id] ?: return@items
                        val (badgeBg, badgeFg, badgeText) = when (st.bucket) {
                            ExpiryBucket.EXPIRED -> Triple(SaleRedLight, SaleRed, "EXPIRED (${-(st.daysToExpiry ?: 0L)}d ago)")
                            ExpiryBucket.DAYS_30 -> Triple(WarningLight, WarningOrange, "In ${st.daysToExpiry}d")
                            ExpiryBucket.DAYS_60 -> Triple(MaterialTheme.colorScheme.primaryContainer, primaryTone, "In ${st.daysToExpiry}d")
                            ExpiryBucket.DAYS_90 -> Triple(SurfaceTonal, primaryTone, "In ${st.daysToExpiry}d")
                            ExpiryBucket.SAFE -> Triple(SuccessLight, SuccessGreen, "In ${st.daysToExpiry}d")
                            ExpiryBucket.NO_EXPIRY -> Triple(SurfaceTonal, TextMuted, "No Expiry")
                        }
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(if (st.bucket == ExpiryBucket.EXPIRED) 1.dp else 0.8.dp, if (st.bucket == ExpiryBucket.EXPIRED) SaleRed.copy(alpha = 0.4f) else BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable {
                                editingBatch = bEntity
                                showEditor = true
                            }
                        ) {
                            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(bEntity.itemName, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Batch: ${bEntity.batchNo}${if (bEntity.supplierName.isNotBlank()) " • ${bEntity.supplierName}" else ""}", fontSize = 11.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                                        Text(badgeText, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = badgeFg, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Qty: ${fmtItemNum(bEntity.qty)}${if (bEntity.expiryDate.isNotBlank()) " • Exp: ${TrackingDateHelper.formatDisplayShort(bEntity.expiryDate)}" else ""}",
                                        fontSize = 11.5.sp,
                                        color = TextDark,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        if (bEntity.mrp > 0.0) "MRP $curSym${fmtItemNum(bEntity.mrp)}" else if (!hidePurchaseCost && st.stockValueAtCost > 0.0) "$curSym ${"%.0f".format(Locale.US, st.stockValueAtCost)}" else "",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryTone
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        BatchEditorDialog(
            firmId = firmId,
            items = items,
            existing = editingBatch,
            todayIso = today,
            canDelete = !lockDelete && editingBatch != null,
            onSave = { entity ->
                val prevDt = editingBatch?.mfgDate.orEmpty()
                if ((entity.mfgDate.isNotBlank() && AppPrefs.isDateLocked(context, firmId, entity.mfgDate)) ||
                    (prevDt.isNotBlank() && AppPrefs.isDateLocked(context, firmId, prevDt))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@BatchEditorDialog
                }
                showEditor = false
                editingBatch = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveBatch(entity) }
                    Toast.makeText(context, "Batch saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                if (entity.mfgDate.isNotBlank() && AppPrefs.isDateLocked(context, firmId, entity.mfgDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Delete blocked.", Toast.LENGTH_LONG).show()
                    return@BatchEditorDialog
                }
                showEditor = false
                editingBatch = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteBatch(entity) }
                    Toast.makeText(context, "Batch deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showEditor = false; editingBatch = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchEditorDialog(
    firmId: Long,
    items: List<ItemEntity>,
    existing: ItemBatchEntity?,
    todayIso: String,
    canDelete: Boolean,
    onSave: (ItemBatchEntity) -> Unit,
    onDelete: (ItemBatchEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var itemExpanded by remember { mutableStateOf(false) }
    var selectedItem by remember(existing?.id) {
        mutableStateOf(existing?.let { e -> items.find { it.id == e.itemId } })
    }
    var itemName by remember(existing?.id) { mutableStateOf(existing?.itemName ?: "") }
    var batchNo by remember(existing?.id) { mutableStateOf(existing?.batchNo ?: "") }
    var mfgDate by remember(existing?.id) { mutableStateOf(existing?.mfgDate ?: "") }
    var expDate by remember(existing?.id) { mutableStateOf(existing?.expiryDate ?: "") }
    var qtyText by remember(existing?.id) { mutableStateOf(existing?.qty?.let { fmtItemNum(it) } ?: "1") }
    var mrpText by remember(existing?.id) { mutableStateOf(existing?.mrp?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var costText by remember(existing?.id) { mutableStateOf(existing?.purchRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var supplier by remember(existing?.id) { mutableStateOf(existing?.supplierName ?: "") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text(if (existing == null) "Add Batch / Lot" else "Edit Batch", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = itemExpanded, onExpandedChange = { itemExpanded = !itemExpanded }) {
                    OutlinedTextField(
                        value = itemName,
                        onValueChange = { itemName = it; itemExpanded = true },
                        label = { Text("Item Name *") },
                        singleLine = true,
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    val matches = items.filter { itemName.isBlank() || it.name.contains(itemName, ignoreCase = true) }.take(8)
                    if (matches.isNotEmpty()) {
                        ExposedDropdownMenu(expanded = itemExpanded, onDismissRequest = { itemExpanded = false }) {
                            matches.forEach { itm ->
                                DropdownMenuItem(
                                    text = { Text(itm.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        selectedItem = itm
                                        itemName = itm.name
                                        if (mrpText.isBlank() && itm.saleRate > 0.0) mrpText = fmtItemNum(itm.saleRate)
                                        if (costText.isBlank() && itm.purchRate > 0.0) costText = fmtItemNum(itm.purchRate)
                                        itemExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(value = batchNo, onValueChange = { batchNo = it; err = "" }, label = { Text("Batch / Lot No. *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = mfgDate,
                        onValueChange = { mfgDate = it },
                        label = { Text("Mfg Date") },
                        placeholder = { Text("yyyy-MM-dd", fontSize = 11.sp) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, mfgDate.ifBlank { todayIso }) { mfgDate = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = expDate,
                        onValueChange = { expDate = it },
                        label = { Text("Expiry Date") },
                        placeholder = { Text("yyyy-MM-dd", fontSize = 11.sp) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, expDate.ifBlank { todayIso }) { expDate = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Qty") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = mrpText, onValueChange = { mrpText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("MRP (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = costText, onValueChange = { costText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Cost (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = supplier, onValueChange = { supplier = it }, label = { Text("Supplier") }, singleLine = true, modifier = Modifier.weight(1f))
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
                    val nm = itemName.trim()
                    val bn = batchNo.trim()
                    if (nm.isEmpty() || bn.isEmpty()) {
                        err = "Item Name aur Batch No. zaroori hain."
                        return@Button
                    }
                    if (expDate.isNotBlank() && !TrackingDateHelper.isValidIsoDate(expDate.trim())) {
                        err = "Expiry date yyyy-MM-dd format me dalein."
                        return@Button
                    }
                    onSave(
                        ItemBatchEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            itemId = selectedItem?.id ?: existing?.itemId ?: 0L,
                            itemName = nm,
                            batchNo = bn,
                            mfgDate = mfgDate.trim(),
                            expiryDate = expDate.trim(),
                            qty = (qtyText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            mrp = (mrpText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            purchRate = (costText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            supplierName = supplier.trim(),
                            notes = existing?.notes ?: ""
                        )
                    )
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun MiniStatCard(
    title: String,
    mainValue: String,
    subValue: String,
    accent: Color,
    bgTint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = bgTint,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.7.dp, accent.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, fontSize = 10.sp, color = accent, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(mainValue, fontSize = 13.5.sp, color = TextDark, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subValue.isNotBlank()) Text(subValue, fontSize = 10.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
