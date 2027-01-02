package com.salab.accounting.features.fieldops

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.google.gson.Gson
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BeatOrderEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.RouteAssignmentEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.features.whatsapp.WhatsAppShareHelper
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CollectionSheetPdf {

    fun generateAndSharePdf(
        context: Context,
        firm: FirmEntity,
        stops: List<RouteStopRow>,
        filterTitle: String,
        curSym: String = "₹"
    ): Boolean {
        if (stops.isEmpty()) return false
        val pdf = PdfDocument()
        return try {
            val perPage = 24
            val pages = (stops.size + perPage - 1) / perPage
            val black = Paint().apply { color = AndroidColor.BLACK; isAntiAlias = true }
            val bold = Paint().apply { color = AndroidColor.BLACK; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true }
            val lineP = Paint().apply { color = AndroidColor.BLACK; strokeWidth = 0.8f; style = Paint.Style.STROKE }
            val todayDisp = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date())
            val totalDue = stops.sumOf { it.balanceDue }

            for (pIdx in 0 until pages) {
                val info = PdfDocument.PageInfo.Builder(595, 842, pIdx + 1).create()
                val page = pdf.startPage(info)
                val c = page.canvas
                c.drawColor(AndroidColor.WHITE)

                bold.textSize = 14f
                bold.textAlign = Paint.Align.CENTER
                c.drawText("${firm.name.uppercase(Locale.US)} — COLLECTION SHEET", 297.5f, 38f, bold)
                black.textSize = 9.5f
                black.textAlign = Paint.Align.CENTER
                c.drawText("$filterTitle  |  Date: $todayDisp  |  Page ${pIdx + 1}/$pages  |  Total Due: $curSym ${"%.0f".format(Locale.US, totalDue)}", 297.5f, 54f, black)

                val top = 70f
                c.drawRect(24f, top, 571f, top + 24f, lineP)
                bold.textAlign = Paint.Align.LEFT
                black.textAlign = Paint.Align.LEFT
                bold.textSize = 8.5f
                c.drawText("#", 30f, top + 15f, bold)
                c.drawText("Party Name / Area", 50f, top + 15f, bold)
                c.drawText("Phone", 220f, top + 15f, bold)
                c.drawText("Due ($curSym)", 305f, top + 15f, bold)
                c.drawText("Collected", 378f, top + 15f, bold)
                c.drawText("Mode", 446f, top + 15f, bold)
                c.drawText("Sign", 502f, top + 15f, bold)

                val slice = stops.subList(pIdx * perPage, minOf(stops.size, (pIdx + 1) * perPage))
                var y = top + 24f
                slice.forEachIndexed { idx, s ->
                    val rowH = 29f
                    c.drawRect(24f, y, 571f, y + rowH, lineP)
                    black.textSize = 8.5f
                    c.drawText("${pIdx * perPage + idx + 1}", 30f, y + 18f, black)
                    c.drawText(s.partyName.take(28), 50f, y + 13f, bold)
                    black.textSize = 7.2f
                    c.drawText("${s.areaRoute}${if (s.salesmanName != "Unassigned") " • ${s.salesmanName}" else ""}".take(34), 50f, y + 23f, black)
                    black.textSize = 8.5f
                    c.drawText(s.phone.take(14), 220f, y + 18f, black)
                    c.drawText("%.0f".format(Locale.US, s.balanceDue), 305f, y + 18f, bold)
                    // Blank boxes for handwritten collection entries
                    c.drawLine(372f, y, 372f, y + rowH, lineP)
                    c.drawLine(440f, y, 440f, y + rowH, lineP)
                    c.drawLine(496f, y, 496f, y + rowH, lineP)
                    y += rowH
                }

                pdf.finishPage(page)
            }
            val dir = File(context.cacheDir, "collection_pdfs").apply { if (!exists()) mkdirs() }
            val outFile = File(dir, "Salab_Collection_Sheet.pdf")
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
            pdf.close()
            shareCachedFile(context, outFile, "application/pdf", "Share Collection Sheet PDF")
        } catch (e: Exception) {
            try { pdf.close() } catch (_: Exception) {}
            Toast.makeText(context, "Collection PDF error: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteAndBeatSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    assignments: List<RouteAssignmentEntity>,
    beatOrders: List<BeatOrderEntity>,
    lockDelete: Boolean = false,
    onSaveAssignment: suspend (RouteAssignmentEntity) -> Unit,
    onDeleteAssignment: suspend (RouteAssignmentEntity) -> Unit,
    onSaveBeatOrder: suspend (BeatOrderEntity) -> Unit,
    onSaveBeatOrdersBatch: suspend (List<BeatOrderEntity>) -> Unit,
    onDeleteBeatOrder: suspend (BeatOrderEntity) -> Unit,
    onOpenAsSaleOrder: (TxnEntity, PartyEntity?) -> Unit,
    onOpenBeatOrderAsSaleOrder: ((BeatOrderEntity, TxnEntity, PartyEntity?) -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var activeTab by remember { mutableStateOf("collection") } // collection | assign | orders
    var routeFilter by remember { mutableStateOf("All") }
    var salesmanFilter by remember { mutableStateOf("All") }
    var dayFilter by remember { mutableStateOf("All Days") }
    var searchQuery by remember { mutableStateOf("") }
    var editingParty by remember { mutableStateOf<PartyEntity?>(null) }
    var showBeatDialog by remember { mutableStateOf(false) }

    val partyInputs = remember(parties) {
        parties.map { RoutePartyInput(it.id, it.name, it.phone, it.addr, it.groupName, it.bal) }
    }
    val assignInputs = remember(assignments) {
        assignments.map { RouteAssignmentInput(it.partyId, it.areaRoute, it.salesmanName, it.visitDay, it.targetCollection, it.visitSeq) }
    }
    val assignByParty = remember(assignments) { assignments.associateBy { it.partyId } }

    val stops = remember(partyInputs, assignInputs, routeFilter, salesmanFilter, dayFilter) {
        RouteCollectionAnalyzer.buildStops(partyInputs, assignInputs, routeFilter, salesmanFilter, dayFilter, onlyReceivables = true)
    }
    val stats = remember(partyInputs, assignInputs, stops) {
        RouteCollectionAnalyzer.summarizeAllParties(partyInputs, assignInputs, stops)
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    try { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty() }
                    catch (_: Exception) { "" }
                }
                val existingKeys = beatOrders.map { BeatOrderSyncCodec.dedupKey(it.orderNo, it.orderDate, it.partyName) }.toSet()
                val res = BeatOrderSyncCodec.parseAndDedupePack(raw, existingKeys)
                if (res.error.isNotBlank()) {
                    Toast.makeText(context, res.error, Toast.LENGTH_LONG).show()
                } else if (res.newOrders.isEmpty()) {
                    Toast.makeText(context, "Koi naya order nahi mila (${res.duplicateCount} duplicate skip).", Toast.LENGTH_SHORT).show()
                } else {
                    val toSave = res.newOrders.map { o ->
                        val p = parties.find { it.name.equals(o.partyName, true) }
                        BeatOrderEntity(
                            id = AccountingEngine.nextId(),
                            firmId = firm.id,
                            orderNo = o.orderNo,
                            orderDate = o.orderDate.ifBlank { today },
                            salesmanName = o.salesmanName,
                            areaRoute = o.areaRoute,
                            partyId = p?.id ?: 0L,
                            partyName = o.partyName,
                            itemsSummary = o.itemsSummary,
                            itemsJson = "[]",
                            totalAmount = o.totalAmount,
                            collectedAmt = o.collectedAmt,
                            payMode = o.payMode.ifBlank { "Cash" },
                            status = "Pending",
                            note = o.note
                        )
                    }
                    val unlocked = toSave.filterNot { AppPrefs.isDateLocked(context, firm.id, it.orderDate) }
                    val lockedCnt = toSave.size - unlocked.size
                    if (unlocked.isEmpty()) {
                        Toast.makeText(context, "Sabhi orders locked date (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) me hain.", Toast.LENGTH_LONG).show()
                    } else {
                        withContext(Dispatchers.IO) { onSaveBeatOrdersBatch(unlocked) }
                        val extra = if (lockedCnt > 0) ", $lockedCnt locked skip" else ""
                        Toast.makeText(context, "${unlocked.size} beat order(s) synced (${res.duplicateCount} dup$extra)!", Toast.LENGTH_LONG).show()
                    }
                }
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
                            Text("Routes, Salesman & Beat Sync", fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp, color = TextDark)
                            Text("Collection sheet PDF & offline orders", fontSize = 11.sp, color = TextMuted)
                        }
                    },
                    actions = {
                        if (activeTab == "collection" && stops.isNotEmpty()) {
                            IconButton(onClick = {
                                val title = listOf(routeFilter, salesmanFilter, dayFilter).filter { it != "All" && it != "All Days" }.joinToString(" • ").ifBlank { "All Routes" }
                                scope.launch(Dispatchers.IO) {
                                    CollectionSheetPdf.generateAndSharePdf(context, firm, stops, title, curSym)
                                }
                            }) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Collection Sheet PDF", tint = primaryTone)
                            }
                        }
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("collection" to "Collection", "assign" to "Routes", "orders" to "Beat (${beatOrders.size})").forEach { (k, lbl) ->
                        FilterChip(selected = activeTab == k, onClick = { activeTab = k }, label = { Text(lbl, fontSize = 11.5.sp) }, modifier = Modifier.weight(1f))
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            if (activeTab == "orders") {
                FloatingActionButton(
                    onClick = { showBeatDialog = true },
                    containerColor = primaryTone,
                    contentColor = Color.White
                ) { Icon(Icons.Default.Add, contentDescription = "Add Beat Order") }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (activeTab) {
                "collection" -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FieldKpiTile("Stops", "${stats.receivableStops}", "To collect", primaryTone, primarySoft, Modifier.weight(1f))
                            FieldKpiTile("Balance Due", "$curSym ${"%.0f".format(Locale.US, stats.totalBalanceDue)}", "Filtered", SaleRed, SaleRedLight, Modifier.weight(1f))
                            FieldKpiTile("Target", "$curSym ${"%.0f".format(Locale.US, stats.totalTarget)}", "Beat goal", SuccessGreen, SuccessLight, Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf("All") + stats.distinctRoutes).forEach { r ->
                                FilterChip(selected = routeFilter == r, onClick = { routeFilter = r }, label = { Text(r, fontSize = 11.sp) })
                            }
                        }
                        if (stats.distinctSalesmen.isNotEmpty()) {
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                (listOf("All") + stats.distinctSalesmen).forEach { s ->
                                    FilterChip(selected = salesmanFilter == s, onClick = { salesmanFilter = s }, label = { Text("SM: $s", fontSize = 10.5.sp) })
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RouteCollectionAnalyzer.VISIT_DAYS.forEach { d ->
                                FilterChip(selected = dayFilter == d, onClick = { dayFilter = d }, label = { Text(d, fontSize = 10.5.sp) })
                            }
                        }
                    }
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

                    if (stops.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Is filter me koi receivable party nahi hai.", color = TextMuted, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 24.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            items(stops, key = { it.partyId }) { stop ->
                                Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(0.8.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                    Row(modifier = Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(stop.partyName, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${stop.areaRoute} • ${stop.visitDay}${if (stop.salesmanName != "Unassigned") " • ${stop.salesmanName}" else ""}", fontSize = 11.sp, color = TextMuted)
                                            if (stop.phone.isNotBlank()) Text("Ph: ${stop.phone}", fontSize = 10.5.sp, color = TextMuted)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("$curSym ${"%.0f".format(Locale.US, stop.balanceDue)}", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = SaleRed)
                                            TextButton(onClick = {
                                                val msg = "Namaste ${stop.partyName}, ${firm.name} se aapka pending balance $curSym ${"%.0f".format(Locale.US, stop.balanceDue)} hai. Kripya payment kar dein. Dhanyavaad!"
                                                WhatsAppShareHelper.sendToWhatsApp(context, stop.phone, msg, "Send Reminder")
                                            }) { Text("Remind", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                "assign" -> {
                    Column(modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search party to assign route / salesman...", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    val pList = parties.filter { searchQuery.isBlank() || it.name.contains(searchQuery, true) || it.groupName.contains(searchQuery, true) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(pList, key = { it.id }) { p ->
                            val a = assignByParty[p.id]
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable { editingParty = p }
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(p.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (a != null) "Route: ${a.areaRoute.ifBlank { p.groupName }} • SM: ${a.salesmanName.ifBlank { "-" }} • ${a.visitDay.ifBlank { "-" }}"
                                            else "Group: ${p.groupName} (tap to assign salesman & day)",
                                            fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(Icons.Default.Edit, contentDescription = "Assign", tint = primaryTone, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                "orders" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = beatOrders.isNotEmpty(),
                            onClick = {
                                val syncItems = beatOrders.map { bo ->
                                    BeatOrderSyncItem(bo.orderNo, bo.orderDate, bo.salesmanName, bo.areaRoute, bo.partyName, bo.itemsSummary, bo.totalAmount, bo.collectedAmt, bo.payMode, bo.note)
                                }
                                val json = BeatOrderSyncCodec.exportPackJson(firm.name, today, syncItems)
                                val dir = File(context.cacheDir, "beat_sync").apply { if (!exists()) mkdirs() }
                                val file = File(dir, "Salab_Beat_Orders_$today.json")
                                file.writeText(json, Charsets.UTF_8)
                                shareCachedFile(context, file, "application/json", "Share Offline Beat Sync Pack")
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Export Pack", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { try { importLauncher.launch("*/*") } catch (_: Exception) {} },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Import JSON", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    if (beatOrders.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Offline salesman order & collection note yahan save ya JSON pack se sync karein.", color = TextMuted, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            items(beatOrders, key = { it.id }) { bo ->
                                Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(0.8.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text("${bo.orderNo} • ${bo.partyName}", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                                Text("${FieldOpsDateMath.formatDisplaySlash(bo.orderDate)} • ${bo.areaRoute.ifBlank { "-" }}${if (bo.salesmanName.isNotBlank()) " • ${bo.salesmanName}" else ""}", fontSize = 11.sp, color = TextMuted)
                                                if (bo.itemsSummary.isNotBlank()) Text(bo.itemsSummary, fontSize = 11.sp, color = TextDark, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                            Surface(color = if (bo.status == "Converted") SuccessLight else WarningLight, shape = RoundedCornerShape(6.dp)) {
                                                Text(bo.status, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = if (bo.status == "Converted") SuccessGreen else WarningOrange, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                            }
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("Order: $curSym ${"%.0f".format(Locale.US, bo.totalAmount)}  •  Coll: $curSym ${"%.0f".format(Locale.US, bo.collectedAmt)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = primaryTone)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                if (bo.status != "Converted") {
                                                    TextButton(onClick = {
                                                        val p = parties.find { it.id == bo.partyId } ?: parties.find { it.name.equals(bo.partyName, true) }
                                                        val lines = if (bo.itemsJson != "[]") {
                                                            AccountingEngine.safeParseBillLines(bo.itemsJson)
                                                        } else if (bo.totalAmount > 0.0) {
                                                            listOf(BillLine(0L, bo.itemsSummary.ifBlank { "Beat Order ${bo.orderNo}" }, "Lot", 1.0, bo.totalAmount, 0.0, bo.totalAmount, 0.0, bo.totalAmount, baseQty = 1.0))
                                                        } else emptyList()
                                                        val draft = TxnEntity(
                                                            id = AccountingEngine.nextId(),
                                                            firmId = firm.id,
                                                            type = "Sale Order",
                                                            no = "",
                                                            date = today,
                                                            partyId = p?.id ?: 0L,
                                                            partyName = p?.name ?: bo.partyName,
                                                            total = bo.totalAmount,
                                                            paidAmt = 0.0,
                                                            balDue = bo.totalAmount,
                                                            payMode = bo.payMode.ifBlank { "Cash" },
                                                            note = "Beat Order ${bo.orderNo} ${bo.salesmanName}".trim(),
                                                            itemsJson = Gson().toJson(lines)
                                                        )
                                                        if (onOpenBeatOrderAsSaleOrder != null) {
                                                            onOpenBeatOrderAsSaleOrder(bo, draft, p)
                                                        } else {
                                                            onOpenAsSaleOrder(draft, p)
                                                        }
                                                    }) { Text("Sale Order", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                                                }
                                                if (!lockDelete) {
                                                    IconButton(onClick = {
                                                        if (AppPrefs.isDateLocked(context, firm.id, bo.orderDate)) {
                                                            Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Delete blocked.", Toast.LENGTH_LONG).show()
                                                        } else {
                                                            scope.launch { withContext(Dispatchers.IO) { onDeleteBeatOrder(bo) } }
                                                        }
                                                    }, modifier = Modifier.size(34.dp)) {
                                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed, modifier = Modifier.size(18.dp))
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

    editingParty?.let { p ->
        RouteAssignmentDialog(
            firmId = firm.id,
            party = p,
            existing = assignByParty[p.id],
            canDelete = !lockDelete && assignByParty[p.id] != null,
            onSave = { entity ->
                editingParty = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveAssignment(entity) }
                    Toast.makeText(context, "Route updated!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                editingParty = null
                scope.launch { withContext(Dispatchers.IO) { onDeleteAssignment(entity) } }
            },
            onDismiss = { editingParty = null }
        )
    }

    if (showBeatDialog) {
        BeatOrderEntryDialog(
            firmId = firm.id,
            parties = parties,
            items = items,
            nextSeq = beatOrders.size + 1,
            todayIso = today,
            onSave = { bo ->
                if (AppPrefs.isDateLocked(context, firm.id, bo.orderDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@BeatOrderEntryDialog
                }
                showBeatDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveBeatOrder(bo) }
                    Toast.makeText(context, "Beat order saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showBeatDialog = false }
        )
    }
}

@Composable
private fun RouteAssignmentDialog(
    firmId: Long,
    party: PartyEntity,
    existing: RouteAssignmentEntity?,
    canDelete: Boolean,
    onSave: (RouteAssignmentEntity) -> Unit,
    onDelete: (RouteAssignmentEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var route by remember(party.id) { mutableStateOf(existing?.areaRoute?.ifBlank { party.groupName } ?: party.groupName) }
    var salesman by remember(party.id) { mutableStateOf(existing?.salesmanName ?: "") }
    var visitDay by remember(party.id) { mutableStateOf(existing?.visitDay?.ifBlank { "Monday" } ?: "Monday") }
    var targetText by remember(party.id) { mutableStateOf(existing?.targetCollection?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var seqText by remember(party.id) { mutableStateOf(existing?.visitSeq?.takeIf { it > 0 }?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Assign Route — ${party.name}", fontWeight = FontWeight.Bold, color = TextDark, fontSize = 15.5.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = route, onValueChange = { route = it }, label = { Text("Area / Route / Beat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = salesman, onValueChange = { salesman = it }, label = { Text("Salesman Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RouteCollectionAnalyzer.VISIT_DAYS.drop(1).forEach { d ->
                        FilterChip(selected = visitDay == d, onClick = { visitDay = d }, label = { Text(d, fontSize = 10.5.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = targetText, onValueChange = { targetText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Target (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = seqText, onValueChange = { seqText = it.filter { c -> c.isDigit() } }, label = { Text("Stop #") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(0.7f))
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (canDelete && existing != null) {
                    OutlinedButton(onClick = { onDelete(existing) }) { Text("Clear", color = SaleRed) }
                }
                Button(onClick = {
                    onSave(
                        RouteAssignmentEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            partyId = party.id,
                            partyName = party.name,
                            areaRoute = route.trim(),
                            salesmanName = salesman.trim(),
                            visitDay = visitDay,
                            targetCollection = (targetText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            visitSeq = seqText.toIntOrNull() ?: 0
                        )
                    )
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BeatOrderEntryDialog(
    firmId: Long,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    nextSeq: Int,
    todayIso: String,
    onSave: (BeatOrderEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var orderNo by remember { mutableStateOf("BO-$nextSeq") }
    var pExpanded by remember { mutableStateOf(false) }
    var partyId by remember { mutableStateOf(0L) }
    var partyName by remember { mutableStateOf("") }
    var route by remember { mutableStateOf("") }
    var salesman by remember { mutableStateOf("") }
    var itemsSummary by remember { mutableStateOf("") }
    var totalText by remember { mutableStateOf("") }
    var collText by remember { mutableStateOf("0") }
    var payMode by remember { mutableStateOf("Cash") }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("New Beat Order / Collection", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = orderNo, onValueChange = { orderNo = it }, label = { Text("Order No.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ExposedDropdownMenuBox(expanded = pExpanded, onExpandedChange = { pExpanded = !pExpanded }) {
                    OutlinedTextField(
                        value = partyName,
                        onValueChange = { partyName = it; pExpanded = true; err = "" },
                        label = { Text("Party / Shop *") },
                        singleLine = true,
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    val pHits = parties.filter { partyName.isBlank() || it.name.contains(partyName, true) }.take(6)
                    if (pHits.isNotEmpty()) {
                        ExposedDropdownMenu(expanded = pExpanded, onDismissRequest = { pExpanded = false }) {
                            pHits.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { partyId = p.id; partyName = p.name; if (route.isBlank()) route = p.groupName; pExpanded = false }
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = route, onValueChange = { route = it }, label = { Text("Route / Area") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = salesman, onValueChange = { salesman = it }, label = { Text("Salesman") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = itemsSummary, onValueChange = { itemsSummary = it }, label = { Text("Items Summary (e.g. 5 Box Vest 85)") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = totalText, onValueChange = { totalText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Order Amt (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = collText, onValueChange = { collText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Collected (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Cash", "Bank / UPI", "Cheque").forEach { pm ->
                        FilterChip(selected = payMode == pm, onClick = { payMode = pm }, label = { Text(pm, fontSize = 11.sp) })
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (err.isNotBlank()) Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (partyName.trim().isEmpty()) {
                    err = "Party name zaroori hai."
                    return@Button
                }
                onSave(
                    BeatOrderEntity(
                        id = AccountingEngine.nextId(),
                        firmId = firmId,
                        orderNo = orderNo.trim().ifBlank { "BO-$nextSeq" },
                        orderDate = todayIso,
                        salesmanName = salesman.trim(),
                        areaRoute = route.trim(),
                        partyId = partyId,
                        partyName = partyName.trim(),
                        itemsSummary = itemsSummary.trim(),
                        itemsJson = "[]",
                        totalAmount = (totalText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        collectedAmt = (collText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        payMode = payMode,
                        status = "Pending",
                        note = note.trim()
                    )
                )
            }) { Text("Save Order") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
