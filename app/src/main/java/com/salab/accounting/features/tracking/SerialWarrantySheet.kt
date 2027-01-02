package com.salab.accounting.features.tracking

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
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.ItemSerialEntity
import com.salab.accounting.features.barcode.BarcodeScannerSheet
import com.salab.accounting.ui.showAndroidDatePicker
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.salab.accounting.ui.AppPrefs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SerialWarrantySheet(
    firmId: Long,
    items: List<ItemEntity>,
    serials: List<ItemSerialEntity>,
    lockDelete: Boolean = false,
    onSaveSerial: suspend (ItemSerialEntity) -> Unit,
    onDeleteSerial: suspend (ItemSerialEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("All") }
    var showSearchScanner by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editingSerial by remember { mutableStateOf<ItemSerialEntity?>(null) }

    val entityById = remember(serials) { serials.associateBy { it.id } }
    val filtered = remember(serials, searchQuery, statusFilter) {
        val inputs = serials.map { s ->
            SerialInput(s.id, s.itemId, s.itemName, s.serialNo, s.imei2, s.status, s.warrantyMonths, s.warrantyExpiry, s.partyName, s.billNo, s.saleDate)
        }
        SerialWarrantyAnalyzer.filterSerials(inputs, searchQuery, statusFilter)
            .mapNotNull { entityById[it.id] }
    }

    val inStockCount = serials.count { it.status == "In Stock" }
    val soldCount = serials.count { it.status == "Sold" }
    val defectiveCount = serials.count { it.status == "Defective" }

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
                            Text("Serial / IMEI & Warranty", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark)
                            Text("Piece-wise serial & warranty lookup", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editingSerial = null; showEditor = true },
                containerColor = primaryTone,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Serial / IMEI")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniStatCard("In Stock", "$inStockCount", "Units", SuccessGreen, SuccessLight, Modifier.weight(1f).clickable { statusFilter = "In Stock" })
                    MiniStatCard("Sold", "$soldCount", "Tracked", primaryTone, MaterialTheme.colorScheme.primaryContainer, Modifier.weight(1f).clickable { statusFilter = "Sold" })
                    MiniStatCard("Defective", "$defectiveCount", "Issues", SaleRed, SaleRedLight, Modifier.weight(1f).clickable { statusFilter = "Defective" })
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search Serial / IMEI, party, bill...", fontSize = 13.sp, color = TextMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(19.dp)) },
                    trailingIcon = {
                        IconButton(onClick = { showSearchScanner = true }) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan IMEI", tint = primaryTone, modifier = Modifier.size(20.dp))
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (listOf("All") + SerialStatus.ALL_LABELS).forEach { st ->
                        FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st, fontSize = 11.sp) })
                    }
                }
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (serials.isEmpty()) "Abhi koi Serial / IMEI add nahi hai. + button se add karein." else "Is search / filter me koi serial nahi mila.",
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
                    items(filtered, key = { it.id }) { s ->
                        val (wState, wDays) = SerialWarrantyAnalyzer.evaluateWarranty(s.warrantyExpiry, today)
                        val (stBg, stFg) = when (s.status) {
                            "Sold" -> MaterialTheme.colorScheme.primaryContainer to primaryTone
                            "Defective" -> SaleRedLight to SaleRed
                            "Returned" -> WarningLight to WarningOrange
                            else -> SuccessLight to SuccessGreen
                        }
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.8.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable {
                                editingSerial = s
                                showEditor = true
                            }
                        ) {
                            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(s.itemName, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "S/N: ${s.serialNo}${if (s.imei2.isNotBlank()) " • IMEI2: ${s.imei2}" else ""}",
                                            fontSize = 11.5.sp,
                                            color = TextDark,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Surface(color = stBg, shape = RoundedCornerShape(8.dp)) {
                                        Text(s.status, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = stFg, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        buildList {
                                            if (s.partyName.isNotBlank()) add(s.partyName)
                                            if (s.billNo.isNotBlank()) add("#${s.billNo}")
                                            if (s.saleDate.isNotBlank()) add(TrackingDateHelper.formatDisplayShort(s.saleDate))
                                        }.joinToString(" • ").ifBlank { "No sale linked yet" },
                                        fontSize = 10.5.sp,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (wState != WarrantyState.NONE) {
                                        val wColor = when (wState) {
                                            WarrantyState.ACTIVE -> SuccessGreen
                                            WarrantyState.EXPIRING_SOON -> WarningOrange
                                            else -> SaleRed
                                        }
                                        Text(
                                            if (wDays != null && wDays >= 0L) "Wty: ${wDays}d left" else "Wty: Over",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = wColor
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

    if (showSearchScanner) {
        BarcodeScannerSheet(
            title = "Scan Serial / IMEI",
            onCodeScanned = { code ->
                showSearchScanner = false
                searchQuery = code
            },
            onDismiss = { showSearchScanner = false }
        )
    }

    if (showEditor) {
        SerialEditorDialog(
            firmId = firmId,
            items = items,
            existing = editingSerial,
            todayIso = today,
            canDelete = !lockDelete && editingSerial != null,
            onSave = { entity ->
                val effDt = entity.saleDate.ifBlank { entity.purchaseDate }
                val prevDt = editingSerial?.let { it.saleDate.ifBlank { it.purchaseDate } }.orEmpty()
                if ((effDt.isNotBlank() && AppPrefs.isDateLocked(context, firmId, effDt)) ||
                    (prevDt.isNotBlank() && AppPrefs.isDateLocked(context, firmId, prevDt))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@SerialEditorDialog
                }
                showEditor = false
                editingSerial = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveSerial(entity) }
                    Toast.makeText(context, "Serial saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                val effDt = entity.saleDate.ifBlank { entity.purchaseDate }
                if (effDt.isNotBlank() && AppPrefs.isDateLocked(context, firmId, effDt)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Delete blocked.", Toast.LENGTH_LONG).show()
                    return@SerialEditorDialog
                }
                showEditor = false
                editingSerial = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteSerial(entity) }
                    Toast.makeText(context, "Serial deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showEditor = false; editingSerial = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SerialEditorDialog(
    firmId: Long,
    items: List<ItemEntity>,
    existing: ItemSerialEntity?,
    todayIso: String,
    canDelete: Boolean,
    onSave: (ItemSerialEntity) -> Unit,
    onDelete: (ItemSerialEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var itemExpanded by remember { mutableStateOf(false) }
    var selectedItem by remember(existing?.id) { mutableStateOf(existing?.let { e -> items.find { it.id == e.itemId } }) }
    var itemName by remember(existing?.id) { mutableStateOf(existing?.itemName ?: "") }
    var serialNo by remember(existing?.id) { mutableStateOf(existing?.serialNo ?: "") }
    var imei2 by remember(existing?.id) { mutableStateOf(existing?.imei2 ?: "") }
    var status by remember(existing?.id) { mutableStateOf(existing?.status ?: "In Stock") }
    var warrantyMonthsText by remember(existing?.id) { mutableStateOf(existing?.warrantyMonths?.takeIf { it > 0 }?.toString() ?: "12") }
    var saleDate by remember(existing?.id) { mutableStateOf(existing?.saleDate ?: "") }
    var partyName by remember(existing?.id) { mutableStateOf(existing?.partyName ?: "") }
    var billNo by remember(existing?.id) { mutableStateOf(existing?.billNo ?: "") }
    var showInlineScanner by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    val wMonths = warrantyMonthsText.toIntOrNull() ?: 0
    val autoExpiry = remember(saleDate, wMonths) {
        if (saleDate.isNotBlank() && wMonths > 0) SerialWarrantyAnalyzer.computeWarrantyExpiry(saleDate, wMonths) else ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text(if (existing == null) "Add Serial / IMEI" else "Edit Serial / IMEI", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = itemExpanded, onExpandedChange = { itemExpanded = !itemExpanded }) {
                    OutlinedTextField(
                        value = itemName,
                        onValueChange = { itemName = it; itemExpanded = true },
                        label = { Text("Item / Model Name *") },
                        singleLine = true,
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    val matches = items.filter { itemName.isBlank() || it.name.contains(itemName, ignoreCase = true) }.take(8)
                    if (matches.isNotEmpty()) {
                        ExposedDropdownMenu(expanded = itemExpanded, onDismissRequest = { itemExpanded = false }) {
                            matches.forEach { itm ->
                                DropdownMenuItem(
                                    text = { Text(itm.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { selectedItem = itm; itemName = itm.name; itemExpanded = false }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = serialNo,
                    onValueChange = { serialNo = it; err = "" },
                    label = { Text("Serial / IMEI 1 *") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showInlineScanner = true }) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan", modifier = Modifier.size(18.dp))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = imei2, onValueChange = { imei2 = it }, label = { Text("IMEI 2 (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SerialStatus.ALL_LABELS.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = {
                                status = st
                                if (st == "Sold" && saleDate.isBlank()) saleDate = todayIso
                            },
                            label = { Text(st, fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = warrantyMonthsText, onValueChange = { warrantyMonthsText = it.filter { c -> c.isDigit() } }, label = { Text("Warranty (Mo)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = saleDate,
                        onValueChange = { saleDate = it },
                        label = { Text("Sale Date") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, saleDate.ifBlank { todayIso }) { saleDate = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (autoExpiry.isNotBlank()) {
                    Text("Warranty Valid Till: ${TrackingDateHelper.formatDisplayShort(autoExpiry)}", fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = partyName, onValueChange = { partyName = it }, label = { Text("Customer") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = billNo, onValueChange = { billNo = it }, label = { Text("Bill No.") }, singleLine = true, modifier = Modifier.weight(0.8f))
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
                    if (itemName.trim().isEmpty() || !SerialWarrantyAnalyzer.isValidSerialFormat(serialNo)) {
                        err = "Valid Item Name aur Serial/IMEI (min 3 chars) dalein."
                        return@Button
                    }
                    onSave(
                        ItemSerialEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            itemId = selectedItem?.id ?: existing?.itemId ?: 0L,
                            itemName = itemName.trim(),
                            serialNo = serialNo.trim(),
                            imei2 = imei2.trim(),
                            status = status,
                            warrantyMonths = wMonths,
                            warrantyExpiry = autoExpiry.ifBlank { existing?.warrantyExpiry.orEmpty() },
                            partyName = partyName.trim(),
                            billNo = billNo.trim(),
                            purchaseDate = existing?.purchaseDate ?: todayIso,
                            saleDate = saleDate.trim(),
                            notes = existing?.notes ?: ""
                        )
                    )
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showInlineScanner) {
        BarcodeScannerSheet(
            title = "Scan Serial / IMEI",
            onCodeScanned = { code ->
                serialNo = code
                showInlineScanner = false
            },
            onDismiss = { showInlineScanner = false }
        )
    }
}
