package com.salab.accounting.features.importcsv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object CsvImportPrefs {
    private const val PREF_NAME = "salab_import_prefs"
    private const val KEY_ENABLED = "bulk_csv_import_enabled"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}

private fun shareCsvTemplate(context: Context, fileName: String, content: String) {
    try {
        val dir = File(context.cacheDir, "import_templates").apply { if (!exists()) mkdirs() }
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Save / Share CSV Template"))
    } catch (e: Exception) {
        Toast.makeText(context, "Template share error: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BulkImportSheet(
    firm: FirmEntity,
    existingParties: List<PartyEntity>,
    existingItems: List<ItemEntity>,
    onImportParties: suspend (List<PartyEntity>) -> Unit,
    onImportItems: suspend (List<ItemEntity>) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf("parties") } // parties | items
    var dupMode by remember { mutableStateOf(CsvImportDuplicateMode.SKIP) }
    var rawCsvText by remember { mutableStateOf("") }
    var sourceLabel by remember { mutableStateOf("") }
    var showPasteBox by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val txt = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                }
                if (txt.isBlank()) {
                    Toast.makeText(context, "File empty hai ya read nahi ho saki.", Toast.LENGTH_SHORT).show()
                } else {
                    rawCsvText = txt
                    sourceLabel = uri.lastPathSegment?.take(36) ?: "Selected CSV"
                    showPasteBox = false
                }
            }
        }
    }

    val existingPartyNames = remember(existingParties) {
        existingParties.associateBy { it.name.trim().lowercase(Locale.US) }
    }
    val existingItemNames = remember(existingItems) {
        existingItems.associateBy { it.name.trim().lowercase(Locale.US) }
    }
    val existingItemCodes = remember(existingItems) {
        existingItems.filter { it.code.isNotBlank() }.associateBy { it.code.trim().lowercase(Locale.US) }
    }

    val partyPreview = remember(mode, rawCsvText, dupMode, existingPartyNames, firm.state) {
        if (mode == "parties" && rawCsvText.isNotBlank()) {
            CsvImportEngine.parsePartiesCsv(rawCsvText, existingPartyNames.keys, dupMode, firm.state)
        } else null
    }
    val itemPreview = remember(mode, rawCsvText, dupMode, existingItemNames, existingItemCodes) {
        if (mode == "items" && rawCsvText.isNotBlank()) {
            CsvImportEngine.parseItemsCsv(rawCsvText, existingItemNames.keys, existingItemCodes.keys, dupMode)
        } else null
    }

    val totalToWrite = if (mode == "parties") {
        (partyPreview?.rowsToAdd?.size ?: 0) + (partyPreview?.rowsToUpdate?.size ?: 0)
    } else {
        (itemPreview?.rowsToAdd?.size ?: 0) + (itemPreview?.rowsToUpdate?.size ?: 0)
    }

    fun commitImport() {
        if (totalToWrite <= 0 || busy) return
        busy = true
        scope.launch {
            try {
                if (mode == "parties" && partyPreview != null) {
                    val entities = ArrayList<PartyEntity>(totalToWrite)
                    partyPreview.rowsToAdd.forEach { r ->
                        entities.add(
                            PartyEntity(
                                id = AccountingEngine.nextId(),
                                firmId = firm.id,
                                name = r.name,
                                phone = r.phone,
                                gstin = r.gstin,
                                addr = r.addr,
                                shipAddr = r.shipAddr,
                                state = r.state,
                                groupName = r.groupName,
                                bal = r.openingBalance,
                                creditLimit = r.creditLimit
                            )
                        )
                    }
                    partyPreview.rowsToUpdate.forEach { r ->
                        val prev = existingPartyNames[r.name.lowercase(Locale.US)]
                        if (prev != null) {
                            entities.add(
                                prev.copy(
                                    phone = r.phone.ifBlank { prev.phone },
                                    gstin = r.gstin.ifBlank { prev.gstin },
                                    addr = r.addr.ifBlank { prev.addr },
                                    shipAddr = r.shipAddr.ifBlank { prev.shipAddr },
                                    state = r.state.ifBlank { prev.state },
                                    groupName = r.groupName.ifBlank { prev.groupName },
                                    bal = prev.bal,
                                    creditLimit = if (r.creditLimitProvided) r.creditLimit else prev.creditLimit
                                )
                            )
                        }
                    }
                    withContext(Dispatchers.IO) { onImportParties(entities) }
                    val balNote = if (partyPreview.rowsToUpdate.isNotEmpty()) " (existing live balances safe rakhe gaye)" else ""
                    Toast.makeText(context, "${entities.size} parties import ho gayi$balNote!", Toast.LENGTH_LONG).show()
                } else if (mode == "items" && itemPreview != null) {
                    val entities = ArrayList<ItemEntity>(totalToWrite)
                    itemPreview.rowsToAdd.forEach { r ->
                        entities.add(
                            ItemEntity(
                                id = AccountingEngine.nextId(),
                                firmId = firm.id,
                                name = r.name,
                                type = r.type,
                                code = r.code,
                                hsn = r.hsn,
                                gst = r.gstPct,
                                unit = r.unit,
                                secUnit = r.secUnit,
                                conv = r.conv,
                                saleRate = r.saleRate,
                                wholeRate = r.wholeRate,
                                purchRate = r.purchRate,
                                stock = r.openingStock,
                                minStock = r.minStock
                            )
                        )
                    }
                    itemPreview.rowsToUpdate.forEach { r ->
                        val prev = existingItemNames[r.name.lowercase(Locale.US)]
                            ?: r.code.takeIf { it.isNotBlank() }?.let { existingItemCodes[it.lowercase(Locale.US)] }
                        if (prev != null) {
                            entities.add(
                                prev.copy(
                                    type = if (r.typeProvided) r.type else prev.type,
                                    code = r.code.ifBlank { prev.code },
                                    hsn = r.hsn.ifBlank { prev.hsn },
                                    gst = if (r.gstProvided) r.gstPct else prev.gst,
                                    unit = if (r.unitProvided) r.unit else prev.unit,
                                    secUnit = r.secUnit.ifBlank { prev.secUnit },
                                    conv = if (r.conv > 0.0) r.conv else prev.conv,
                                    saleRate = if (r.saleRate > 0.0) r.saleRate else prev.saleRate,
                                    wholeRate = if (r.wholeRate > 0.0) r.wholeRate else prev.wholeRate,
                                    purchRate = if (r.purchRate > 0.0) r.purchRate else prev.purchRate,
                                    stock = prev.stock,
                                    minStock = if (r.minStock > 0.0) r.minStock else prev.minStock
                                )
                            )
                        }
                    }
                    withContext(Dispatchers.IO) { onImportItems(entities) }
                    val stkNote = if (itemPreview.rowsToUpdate.isNotEmpty()) " (existing live stock safe rakha gaya)" else ""
                    Toast.makeText(context, "${entities.size} items import ho gaye$stkNote!", Toast.LENGTH_LONG).show()
                }
                rawCsvText = ""
                sourceLabel = ""
                onBack()
            } catch (e: Exception) {
                Toast.makeText(context, "Import failed: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    val canvasBg = MaterialTheme.colorScheme.background
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer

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
                            Text("Bulk CSV / Excel Import", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark)
                            Text("Tally, BUSY, Vyapar ya Excel CSV UTF-8", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            if (totalToWrite > 0) {
                Surface(color = CardWhite, shadowElevation = 10.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Box(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(14.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = { commitImport() },
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    if (busy) "Importing..." else "Import $totalToWrite ${if (mode == "parties") "Parties" else "Items"}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Mode switch
            item(key = "mode_card") {
                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = mode == "parties",
                                onClick = { mode = "parties"; rawCsvText = ""; sourceLabel = "" },
                                label = { Text("Parties (${existingParties.size})", fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = mode == "items",
                                onClick = { mode = "items"; rawCsvText = ""; sourceLabel = "" },
                                label = { Text("Items & Stock (${existingItems.size})", fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CsvImportDuplicateMode.values().forEach { dm ->
                                FilterChip(
                                    selected = dupMode == dm,
                                    onClick = { dupMode = dm },
                                    label = { Text(dm.label, fontSize = 11.5.sp) }
                                )
                            }
                        }
                    }
                }
            }

            // Template + File Picker + Paste buttons
            item(key = "actions_card") {
                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Excel / Sheets me sheet ko \"CSV (UTF-8)\" me save karein ya neeche template share karein.",
                            fontSize = 11.5.sp,
                            color = TextMuted
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (mode == "parties") {
                                        shareCsvTemplate(context, "Salab_Parties_Template.csv", CsvImportEngine.buildPartiesTemplateCsv())
                                    } else {
                                        shareCsvTemplate(context, "Salab_Items_Stock_Template.csv", CsvImportEngine.buildItemsTemplateCsv())
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Template", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = {
                                    try { filePicker.launch("*/*") } catch (_: Exception) {}
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pick CSV", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(onClick = { showPasteBox = !showPasteBox }) {
                            Text(if (showPasteBox) "Hide Paste Box" else "Paste CSV / TSV Text Directly", fontSize = 12.sp)
                        }
                        if (showPasteBox) {
                            OutlinedTextField(
                                value = rawCsvText,
                                onValueChange = { rawCsvText = it; sourceLabel = "Pasted Text" },
                                label = { Text("Paste CSV / Excel rows here") },
                                minLines = 5,
                                maxLines = 10,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (sourceLabel.isNotBlank()) {
                            Text("Loaded: $sourceLabel", fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Preview summary & sample rows
            if (mode == "parties" && partyPreview != null) {
                item(key = "p_summary") {
                    ImportSummaryBanner(
                        addCount = partyPreview.rowsToAdd.size,
                        updCount = partyPreview.rowsToUpdate.size,
                        skipCount = partyPreview.skippedCount,
                        errCount = partyPreview.errors.size,
                        delimiter = partyPreview.detectedDelimiter
                    )
                }
                if (partyPreview.errors.isNotEmpty()) {
                    items(partyPreview.errors.take(10), key = { "pe_$it" }) { err ->
                        Text("• $err", fontSize = 11.sp, color = SaleRed)
                    }
                }
                val previewRows = (partyPreview.rowsToAdd + partyPreview.rowsToUpdate).take(10)
                items(previewRows, key = { "pr_${it.rowNumber}_${it.name}" }) { r ->
                    val isUpd = partyPreview.rowsToUpdate.any { it.name.equals(r.name, true) }
                    Surface(color = if (isUpd) primarySoft else CardWhite, shape = RoundedCornerShape(10.dp), border = BorderStroke(0.7.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(r.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(r.phone.takeIf { it.isNotBlank() }, r.gstin.takeIf { it.isNotBlank() }, r.groupName).joinToString(" • "),
                                    fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(if (r.openingBalance >= 0) "Dr ${fmtItemNum(r.openingBalance)}" else "Cr ${fmtItemNum(-r.openingBalance)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = primaryTone)
                                Text(if (isUpd) "UPDATE" else "NEW", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = if (isUpd) WarningOrange else SuccessGreen)
                            }
                        }
                    }
                }
            }

            if (mode == "items" && itemPreview != null) {
                item(key = "i_summary") {
                    ImportSummaryBanner(
                        addCount = itemPreview.rowsToAdd.size,
                        updCount = itemPreview.rowsToUpdate.size,
                        skipCount = itemPreview.skippedCount,
                        errCount = itemPreview.errors.size,
                        delimiter = itemPreview.detectedDelimiter
                    )
                }
                if (itemPreview.errors.isNotEmpty()) {
                    items(itemPreview.errors.take(10), key = { "ie_$it" }) { err ->
                        Text("• $err", fontSize = 11.sp, color = SaleRed)
                    }
                }
                val previewRows = (itemPreview.rowsToAdd + itemPreview.rowsToUpdate).take(10)
                items(previewRows, key = { "ir_${it.rowNumber}_${it.name}" }) { r ->
                    val isUpd = itemPreview.rowsToUpdate.any { it.name.equals(r.name, true) }
                    Surface(color = if (isUpd) primarySoft else CardWhite, shape = RoundedCornerShape(10.dp), border = BorderStroke(0.7.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(r.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "Rate: ${fmtItemNum(r.saleRate)} • Stk: ${fmtItemNum(r.openingStock)} ${r.unit} • GST ${fmtItemNum(r.gstPct)}%",
                                    fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(if (isUpd) "UPDATE" else "NEW", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = if (isUpd) WarningOrange else SuccessGreen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportSummaryBanner(
    addCount: Int,
    updCount: Int,
    skipCount: Int,
    errCount: Int,
    delimiter: Char
) {
    val dName = when (delimiter) {
        '\t' -> "TAB"
        ';' -> "Semicolon"
        else -> "Comma"
    }
    Surface(
        color = SurfaceTonal,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.8.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("New: $addCount", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SuccessGreen)
            Text("Update: $updCount", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = WarningOrange)
            Text("Skip: $skipCount", fontSize = 12.sp, color = TextMuted)
            Text("Err: $errCount", fontSize = 12.sp, fontWeight = if (errCount > 0) FontWeight.Bold else FontWeight.Normal, color = if (errCount > 0) SaleRed else TextMuted)
            Text(dName, fontSize = 10.sp, color = TextMuted)
        }
    }
}
