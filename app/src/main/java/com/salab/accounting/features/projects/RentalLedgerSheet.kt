package com.salab.accounting.features.projects

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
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
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.RentalLedgerEntity
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.showAndroidDatePicker
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object RentalChallanPdf {

    fun generateAndSharePdf(
        context: Context,
        firm: FirmEntity,
        rec: RentalLedgerEntity,
        st: RentalStatusCalc,
        curSym: String = "₹"
    ): Boolean {
        val pdf = PdfDocument()
        return try {
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = pdf.startPage(pageInfo)
            val c = page.canvas
            c.drawColor(AndroidColor.WHITE)

            val black = Paint().apply { color = AndroidColor.BLACK; isAntiAlias = true }
            val bold = Paint().apply { color = AndroidColor.BLACK; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true }
            val lineP = Paint().apply { color = AndroidColor.BLACK; strokeWidth = 1.0f; style = Paint.Style.STROKE }

            c.drawRect(28f, 28f, 567f, 814f, lineP)
            bold.textSize = 16f; bold.textAlign = Paint.Align.CENTER
            c.drawText(firm.name.uppercase(Locale.US), 297.5f, 58f, bold)
            black.textSize = 9.5f; black.textAlign = Paint.Align.CENTER
            if (firm.addr.isNotBlank()) c.drawText(firm.addr.replace("\n", ", ").take(85), 297.5f, 74f, black)
            c.drawLine(28f, 94f, 567f, 94f, lineP)
            bold.textSize = 13f
            c.drawText("RETURNABLE / RENTAL CHALLAN", 297.5f, 114f, bold)
            c.drawLine(28f, 124f, 567f, 124f, lineP)

            bold.textAlign = Paint.Align.LEFT; black.textAlign = Paint.Align.LEFT
            bold.textSize = 10.5f; black.textSize = 10f
            c.drawText("Challan No: ${rec.challanNo}", 42f, 148f, bold)
            c.drawText("Issue Date: ${ProjectRentalDateMath.formatDisplaySlash(rec.issueDate)}", 370f, 148f, bold)
            c.drawText("Party: ${rec.partyName}", 42f, 170f, bold)
            if (rec.dueReturnDate.isNotBlank()) c.drawText("Due Return: ${ProjectRentalDateMath.formatDisplaySlash(rec.dueReturnDate)}", 370f, 170f, black)
            c.drawText("Status: ${st.derivedStatus}", 42f, 192f, black)

            val top = 216f
            c.drawRect(40f, top, 555f, top + 24f, lineP)
            bold.textSize = 9.5f
            c.drawText("Item / Equipment", 48f, top + 16f, bold)
            c.drawText("Issued", 250f, top + 16f, bold)
            c.drawText("Returned", 315f, top + 16f, bold)
            c.drawText("Damaged", 385f, top + 16f, bold)
            c.drawText("Pending", 460f, top + 16f, bold)

            c.drawRect(40f, top + 24f, 555f, top + 58f, lineP)
            black.textSize = 9.5f
            c.drawText(rec.itemName.take(30), 48f, top + 45f, black)
            c.drawText("${fmtItemNum(rec.qty)} ${rec.unit}", 250f, top + 45f, black)
            c.drawText(fmtItemNum(rec.returnedQty), 315f, top + 45f, black)
            c.drawText(fmtItemNum(rec.damagedQty), 385f, top + 45f, black)
            c.drawText("${fmtItemNum(st.pendingQty)} ${rec.unit}", 460f, top + 45f, bold)

            bold.textSize = 10.5f
            c.drawText("Security Deposit Held: $curSym ${"%.2f".format(Locale.US, rec.depositAmt)}", 42f, 306f, bold)
            black.textSize = 10f
            c.drawText("Rent Rate: $curSym ${"%.2f".format(Locale.US, rec.rentRate)} per ${rec.rentPeriod}  (${st.billingPeriods} period(s) elapsed)", 42f, 326f, black)
            c.drawText("Accrued Rent Estimate: $curSym ${"%.2f".format(Locale.US, st.accruedRent)}", 42f, 346f, black)
            c.drawText("Est. Deposit Refund / Balance: $curSym ${"%.2f".format(Locale.US, st.netRefundableDeposit)}", 42f, 366f, bold)
            if (rec.note.isNotBlank()) c.drawText("Remarks: ${rec.note.take(80)}", 42f, 392f, black)

            c.drawLine(40f, 740f, 220f, 740f, lineP)
            c.drawLine(375f, 740f, 555f, 740f, lineP)
            black.textSize = 9.5f
            c.drawText("Customer / Receiver Signature", 50f, 756f, black)
            c.drawText("For ${firm.name.take(28)}", 385f, 756f, black)

            pdf.finishPage(page)
            val dir = File(context.cacheDir, "rental_pdfs").apply { if (!exists()) mkdirs() }
            val slug = rec.challanNo.replace(Regex("[^A-Za-z0-9]+"), "_").ifBlank { rec.id.toString() }
            val outFile = File(dir, "Rental_Challan_$slug.pdf")
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
            pdf.close()
            shareModuleFile(context, outFile, "application/pdf", "Share Rental Challan PDF")
        } catch (e: Exception) {
            try { pdf.close() } catch (_: Exception) {}
            Toast.makeText(context, "Rental PDF error: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RentalLedgerSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    rentals: List<RentalLedgerEntity>,
    lockDelete: Boolean = false,
    onSaveRental: suspend (RentalLedgerEntity) -> Unit,
    onDeleteRental: suspend (RentalLedgerEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("all") } // all | open | overdue | returned
    var showEditor by remember { mutableStateOf(false) }
    var editingRental by remember { mutableStateOf<RentalLedgerEntity?>(null) }
    var returningRental by remember { mutableStateOf<RentalLedgerEntity?>(null) }

    val evalPairs = remember(rentals, today) {
        rentals.map { r ->
            val inp = RentalRecordInput(r.id, r.challanNo, r.partyName, r.itemName, r.unit, r.qty, r.depositAmt, r.rentRate, r.rentPeriod, r.issueDate, r.dueReturnDate, r.returnDate, r.returnedQty, r.damagedQty)
            r to RentalLedgerCalculator.evaluateRecord(inp, today)
        }
    }
    val openQty = evalPairs.filter { !it.second.isFullyReturned }.sumOf { it.second.pendingQty }
    val depositHeld = evalPairs.filter { !it.second.isFullyReturned }.sumOf { it.first.depositAmt }
    val overdueCount = evalPairs.count { it.second.isOverdue }

    val filtered = remember(evalPairs, filterMode, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        evalPairs.filter { (r, st) ->
            val fOk = when (filterMode) {
                "open" -> !st.isFullyReturned
                "overdue" -> st.isOverdue
                "returned" -> st.isFullyReturned
                else -> true
            }
            val qOk = q.isEmpty() ||
                r.partyName.lowercase(Locale.US).contains(q) ||
                r.itemName.lowercase(Locale.US).contains(q) ||
                r.challanNo.lowercase(Locale.US).contains(q)
            fOk && qOk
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
                            Text("Returnable Rental Ledger", fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp, color = TextDark)
                            Text("Tent, shuttering, jars & cylinders", fontSize = 11.sp, color = TextMuted)
                        }
                    },
                    actions = {
                        if (rentals.isNotEmpty()) {
                            IconButton(onClick = {
                                val csv = RentalLedgerCalculator.buildRentalCsv(
                                    rentals.map { RentalRecordInput(it.id, it.challanNo, it.partyName, it.itemName, it.unit, it.qty, it.depositAmt, it.rentRate, it.rentPeriod, it.issueDate, it.dueReturnDate, it.returnDate, it.returnedQty, it.damagedQty) },
                                    today
                                )
                                val dir = File(context.cacheDir, "rental_exports").apply { if (!exists()) mkdirs() }
                                val f = File(dir, "Salab_Rental_Ledger.csv")
                                f.writeText("\uFEFF$csv", Charsets.UTF_8)
                                shareModuleFile(context, f, "text/csv", "Share Rental Ledger CSV")
                            }) {
                                Icon(Icons.Default.Download, contentDescription = "Export CSV", tint = primaryTone)
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editingRental = null; showEditor = true },
                containerColor = primaryTone,
                contentColor = Color.White
            ) { Icon(Icons.Default.Add, contentDescription = "Issue Rental Item") }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProjectStatCard("Pending Qty", fmtItemNum(openQty), "Out on rent", primaryTone, primarySoft, Modifier.weight(1f).clickable { filterMode = "open" })
                    ProjectStatCard("Deposit Held", "$curSym ${"%.0f".format(Locale.US, depositHeld)}", "Open lots", SuccessGreen, SuccessLight, Modifier.weight(1f))
                    ProjectStatCard("Overdue", "$overdueCount", if (overdueCount > 0) "Follow up" else "Clear", if (overdueCount > 0) SaleRed else SuccessGreen, if (overdueCount > 0) SaleRedLight else SuccessLight, Modifier.weight(1f).clickable { filterMode = "overdue" })
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search party, item, challan no...", fontSize = 13.sp, color = TextMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("all" to "All (${rentals.size})", "open" to "Open", "overdue" to "Overdue ($overdueCount)", "returned" to "Returned").forEach { (k, lbl) ->
                        FilterChip(selected = filterMode == k, onClick = { filterMode = k }, label = { Text(lbl, fontSize = 11.sp) })
                    }
                }
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (rentals.isEmpty()) "Abhi koi returnable / rental challan nahi hai. + button dabakar issue karein." else "Is filter me koi record nahi mila.",
                        color = TextMuted, fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(filtered, key = { it.first.id }) { (rec, st) ->
                        val (bg, fg) = when (st.derivedStatus) {
                            "Returned" -> SuccessLight to SuccessGreen
                            "Overdue" -> SaleRedLight to SaleRed
                            "Partial" -> WarningLight to WarningOrange
                            else -> primarySoft to primaryTone
                        }
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(if (st.isOverdue) 1.dp else 0.8.dp, if (st.isOverdue) SaleRed.copy(alpha = 0.4f) else BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable {
                                editingRental = rec
                                showEditor = true
                            }
                        ) {
                            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("${rec.challanNo} • ${rec.partyName}", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${rec.itemName} • Out: ${fmtItemNum(st.pendingQty)} / ${fmtItemNum(rec.qty)} ${rec.unit}", fontSize = 11.5.sp, color = TextMuted)
                                        Text(
                                            "Issued: ${ProjectRentalDateMath.formatDisplaySlash(rec.issueDate)}${if (rec.dueReturnDate.isNotBlank()) " • Due: ${ProjectRentalDateMath.formatDisplaySlash(rec.dueReturnDate)}" else ""}",
                                            fontSize = 10.5.sp, color = TextMuted
                                        )
                                    }
                                    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
                                        Text(st.derivedStatus.uppercase(Locale.US), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = fg, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Dep: $curSym${"%.0f".format(Locale.US, rec.depositAmt)}${if (st.accruedRent > 0.0) " • Rent: $curSym${"%.0f".format(Locale.US, st.accruedRent)}" else ""}",
                                        fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = primaryTone
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (!st.isFullyReturned) {
                                            TextButton(onClick = { returningRental = rec }) {
                                                Text("Mark Return", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                scope.launch(Dispatchers.IO) {
                                                    RentalChallanPdf.generateAndSharePdf(context, firm, rec, st, curSym)
                                                }
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) { Icon(Icons.Default.PictureAsPdf, contentDescription = "Challan PDF", tint = primaryTone, modifier = Modifier.size(18.dp)) }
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
        RentalEditorDialog(
            firmId = firm.id,
            parties = parties,
            items = items,
            existing = editingRental,
            nextSeq = rentals.size + 1,
            todayIso = today,
            canDelete = !lockDelete && editingRental != null,
            onSave = { entity ->
                val effDt = entity.returnDate.ifBlank { entity.issueDate }
                val prevDt = editingRental?.issueDate.orEmpty()
                if ((effDt.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, effDt)) ||
                    (prevDt.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, prevDt))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@RentalEditorDialog
                }
                showEditor = false
                editingRental = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveRental(entity) }
                    Toast.makeText(context, "Rental challan saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                val effDt = entity.returnDate.ifBlank { entity.issueDate }
                if ((effDt.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, effDt)) ||
                    (entity.issueDate.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, entity.issueDate))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Delete blocked.", Toast.LENGTH_LONG).show()
                    return@RentalEditorDialog
                }
                showEditor = false
                editingRental = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteRental(entity) }
                    Toast.makeText(context, "Rental entry deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showEditor = false; editingRental = null }
        )
    }

    returningRental?.let { rec ->
        MarkRentalReturnDialog(
            rec = rec,
            todayIso = today,
            curSym = curSym,
            onConfirm = { upd ->
                val retDt = upd.returnDate.ifBlank { today }
                if (AppPrefs.isDateLocked(context, firm.id, retDt)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Return blocked.", Toast.LENGTH_LONG).show()
                    return@MarkRentalReturnDialog
                }
                returningRental = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveRental(upd) }
                    Toast.makeText(context, "Return recorded!", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { returningRental = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RentalEditorDialog(
    firmId: Long,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    existing: RentalLedgerEntity?,
    nextSeq: Int,
    todayIso: String,
    canDelete: Boolean,
    onSave: (RentalLedgerEntity) -> Unit,
    onDelete: (RentalLedgerEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var challanNo by remember(existing?.id) { mutableStateOf(existing?.challanNo ?: "RNT-$nextSeq") }
    var pExpanded by remember { mutableStateOf(false) }
    var partyId by remember(existing?.id) { mutableStateOf(existing?.partyId ?: 0L) }
    var partyName by remember(existing?.id) { mutableStateOf(existing?.partyName ?: "") }
    var itemName by remember(existing?.id) { mutableStateOf(existing?.itemName ?: "") }
    var unit by remember(existing?.id) { mutableStateOf(existing?.unit ?: "Nos") }
    var qtyText by remember(existing?.id) { mutableStateOf(existing?.qty?.let { fmtItemNum(it) } ?: "1") }
    var depText by remember(existing?.id) { mutableStateOf(existing?.depositAmt?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var rentText by remember(existing?.id) { mutableStateOf(existing?.rentRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var rentPeriod by remember(existing?.id) { mutableStateOf(existing?.rentPeriod ?: "Day") }
    var issueDate by remember(existing?.id) { mutableStateOf(existing?.issueDate ?: todayIso) }
    var dueDate by remember(existing?.id) { mutableStateOf(existing?.dueReturnDate ?: "") }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text(if (existing == null) "Issue Rental / Returnable Item" else "Edit Rental Challan", fontWeight = FontWeight.Bold, color = TextDark, fontSize = 15.5.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = challanNo, onValueChange = { challanNo = it }, label = { Text("Challan No.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ExposedDropdownMenuBox(expanded = pExpanded, onExpandedChange = { pExpanded = !pExpanded }) {
                    OutlinedTextField(
                        value = partyName,
                        onValueChange = { partyName = it; pExpanded = true; err = "" },
                        label = { Text("Customer / Party *") },
                        singleLine = true,
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    val pHits = parties.filter { partyName.isBlank() || it.name.contains(partyName, true) }.take(6)
                    if (pHits.isNotEmpty()) {
                        ExposedDropdownMenu(expanded = pExpanded, onDismissRequest = { pExpanded = false }) {
                            pHits.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { partyId = p.id; partyName = p.name; pExpanded = false }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(value = itemName, onValueChange = { itemName = it; err = "" }, label = { Text("Item (e.g. Water Jar, Shuttering Plate) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Qty *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.weight(0.7f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = depText, onValueChange = { depText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Deposit (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = rentText, onValueChange = { rentText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Rent Rate (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RentalLedgerCalculator.RENT_PERIODS.forEach { p ->
                        FilterChip(selected = rentPeriod == p, onClick = { rentPeriod = p }, label = { Text("Per $p", fontSize = 11.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = issueDate,
                        onValueChange = { issueDate = it },
                        label = { Text("Issue Date") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, issueDate.ifBlank { todayIso }) { issueDate = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dueDate,
                        onValueChange = { dueDate = it },
                        label = { Text("Due Return") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, dueDate.ifBlank { todayIso }) { dueDate = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (err.isNotBlank()) Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (canDelete && existing != null) {
                    OutlinedButton(onClick = { onDelete(existing) }) { Text("Delete", color = SaleRed) }
                }
                Button(onClick = {
                    val q = qtyText.toDoubleOrNull() ?: 0.0
                    if (partyName.trim().isEmpty() || itemName.trim().isEmpty() || q <= 0.0) {
                        err = "Party, Item aur Qty (>0) zaroori hain."
                        return@Button
                    }
                    onSave(
                        RentalLedgerEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            challanNo = challanNo.trim().ifBlank { "RNT-$nextSeq" },
                            partyId = partyId,
                            partyName = partyName.trim(),
                            itemId = existing?.itemId ?: 0L,
                            itemName = itemName.trim(),
                            unit = unit.trim().ifBlank { "Nos" },
                            qty = q,
                            depositAmt = (depText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            rentRate = (rentText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            rentPeriod = rentPeriod,
                            issueDate = issueDate.trim().ifBlank { todayIso },
                            dueReturnDate = dueDate.trim(),
                            returnDate = existing?.returnDate ?: "",
                            returnedQty = existing?.returnedQty ?: 0.0,
                            damagedQty = existing?.damagedQty ?: 0.0,
                            status = existing?.status ?: "Issued",
                            note = note.trim()
                        )
                    )
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun MarkRentalReturnDialog(
    rec: RentalLedgerEntity,
    todayIso: String,
    curSym: String,
    onConfirm: (RentalLedgerEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val maxRem = (rec.qty - rec.returnedQty - rec.damagedQty).coerceAtLeast(0.0)
    var retAddText by remember { mutableStateOf(fmtItemNum(maxRem)) }
    var dmgAddText by remember { mutableStateOf("0") }
    var dmgChargeText by remember { mutableStateOf("0") }
    var retDate by remember { mutableStateOf(todayIso) }

    val nextRet = rec.returnedQty + (retAddText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val nextDmg = rec.damagedQty + (dmgAddText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val calc = RentalLedgerCalculator.evaluateRecord(
        RentalRecordInput(rec.id, rec.challanNo, rec.partyName, rec.itemName, rec.unit, rec.qty, rec.depositAmt, rec.rentRate, rec.rentPeriod, rec.issueDate, rec.dueReturnDate, retDate, nextRet, nextDmg),
        todayIso,
        damageDeductionAmt = (dmgChargeText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Record Return — ${rec.itemName}", fontWeight = FontWeight.Bold, color = TextDark, fontSize = 15.5.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pending right now: ${fmtItemNum(maxRem)} ${rec.unit}", fontSize = 12.sp, color = TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = retAddText, onValueChange = { retAddText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Returned Now") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dmgAddText, onValueChange = { dmgAddText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Damaged Now") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = dmgChargeText, onValueChange = { dmgChargeText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Damage / Loss Charge ($curSym)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = retDate, onValueChange = { retDate = it }, label = { Text("Return Date (yyyy-MM-dd)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Surface(color = SurfaceTonal, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Accrued Rent: $curSym ${"%.0f".format(Locale.US, calc.accruedRent)} • Deposit Refund / (Bal): $curSym ${"%.0f".format(Locale.US, calc.netRefundableDeposit)} • Next Status: ${calc.derivedStatus}",
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextDark, modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onConfirm(
                    rec.copy(
                        returnedQty = nextRet.coerceAtMost(rec.qty),
                        damagedQty = nextDmg.coerceAtMost(rec.qty),
                        returnDate = retDate.trim().ifBlank { todayIso },
                        status = calc.derivedStatus
                    )
                )
            }) { Text("Save Return") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
