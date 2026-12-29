package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

private fun fmtPerfRs(v: Double, cur: String = "₹"): String {
    val neg = v < -0.005
    val a = abs(v)
    val s = when {
        a >= 1_00_00_000.0 -> "$cur %.2fCr".format(Locale.US, a / 1_00_00_000.0)
        a >= 1_00_000.0 -> "$cur %.2fL".format(Locale.US, a / 1_00_000.0)
        else -> "$cur %.0f".format(Locale.US, a)
    }
    return if (neg) "-$s" else s
}

private fun fmtPerfExactRs(v: Double, cur: String = "₹"): String {
    val neg = v < -0.005
    val a = abs(v)
    val s = if (a % 1.0 == 0.0) "$cur %.0f".format(Locale.US, a) else "$cur %.2f".format(Locale.US, a)
    return if (neg) "-$s" else s
}

private fun fmtPerfQty(v: Double): String = AccountingEngine.formatQtyCompact4(v)

private fun badgeColorsFor(badge: String): Pair<Color, Color> = when (badge) {
    "Top VIP", "Best Seller" -> Color(0xFFB45309) to Color(0xFFFEF3C7)
    "High Margin" -> SuccessGreen to SuccessLight
    "Regular", "Fast Moving" -> BrandBlue to BrandBlueLight
    "High Return", "Dead Stock", "Low Stock" -> SaleRed to SaleRedLight
    "Slow Pay", "Slow Moving" -> WarningOrange to WarningLight
    "Supplier" -> Color(0xFF475569) to SurfaceTonal
    else -> TextMuted to SurfaceTonal
}

private fun rankColorsFor(rank: Int): Pair<Color, Color> = when (rank) {
    1 -> Color(0xFF92400E) to Color(0xFFFEF3C7)
    2 -> Color(0xFF334155) to Color(0xFFE2E8F0)
    3 -> Color(0xFF9A3412) to Color(0xFFFFEDD5)
    else -> TextMuted to SurfaceTonal
}

@Composable
private fun PerfDatePresetBar(
    preset: String,
    fromDate: String,
    toDate: String,
    onSelectPreset: (String) -> Unit,
    onPickFrom: (String) -> Unit,
    onPickTo: (String) -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("This Month", "Last Month", "This Quarter", "This FY", "Last FY", "All Time", "Custom").forEach { p ->
                FilterChip(
                    selected = preset == p,
                    onClick = { onSelectPreset(p) },
                    label = { Text(p, fontSize = 11.sp, maxLines = 1) }
                )
            }
        }
        if (preset == "Custom") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.weight(1f).clickable {
                        showAndroidDatePicker(context, fromDate) { onPickFrom(it) }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("From", fontSize = 10.sp, color = TextMuted)
                            Text(if (fromDate.isNotBlank()) formatDisplayDateSlash(fromDate) else "Start", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        }
                        Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                    }
                }
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.weight(1f).clickable {
                        showAndroidDatePicker(context, toDate) { onPickTo(it) }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("To", fontSize = 10.sp, color = TextMuted)
                            Text(if (toDate.isNotBlank()) formatDisplayDateSlash(toDate) else "Today", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        }
                        Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PerfMiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        color = Color.White,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 10.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PerfMetricCell(label: String, value: String, valueColor: Color = TextDark, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, fontSize = 10.5.sp, color = TextMuted, maxLines = 1)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PerfRankBadge(rank: Int) {
    val (fg, bg) = rankColorsFor(rank)
    Surface(color = bg, shape = CircleShape, modifier = Modifier.size(32.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text("#$rank", fontSize = if (rank >= 100) 10.sp else 11.sp, fontWeight = FontWeight.ExtraBold, color = fg)
        }
    }
}

@Composable
private fun PerfBadgePill(badge: String) {
    val (fg, bg) = badgeColorsFor(badge)
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            badge,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun PerfDetailRow(label: String, value: String, valueColor: Color = TextDark) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.5.sp, color = TextMuted, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(value, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

// ---------- PARTY PERFORMANCE SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartyPerformanceSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity> = emptyList(),
    banks: List<BankEntity> = emptyList(),
    productions: List<ProductionEntity> = emptyList(),
    cheques: List<ChequeEntity> = emptyList(),
    loans: List<LoanEntity> = emptyList(),
    assets: List<AssetEntity> = emptyList(),
    godowns: List<GodownEntity> = emptyList(),
    onOpenParty: (PartyEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val todayIso = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var preset by remember { mutableStateOf("This FY") }
    var fromDate by remember { mutableStateOf(computeDatePresetRange("This FY").first) }
    var toDate by remember { mutableStateOf(computeDatePresetRange("This FY").second) }
    var mode by remember { mutableStateOf("customers") } // "customers" or "suppliers"
    var sortBy by remember { mutableStateOf("score") } // score, sale, profit, bills, due, returns
    var badgeFilter by remember { mutableStateOf("All") }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showExportMenu by remember { mutableStateOf(false) }
    var selectedRow by remember { mutableStateOf<AccountingEngine.PartyPerformanceRow?>(null) }

    val allRows = remember(parties, items, txns, fromDate, toDate, todayIso) {
        AccountingEngine.computePartyPerformance(parties, items, txns, fromDate, toDate, todayIso)
    }

    val customerActiveRows = remember(allRows) {
        allRows.filter { it.billCount > 0 || it.returnCount > 0 || it.netSaleTaxable > 0.005 }
    }
    val supplierRows = remember(allRows) {
        allRows.filter { it.purchaseTaxable > 0.005 }.sortedByDescending { it.purchaseTaxable }
    }
    val inactiveCount = remember(allRows) {
        allRows.count { it.partyId > 0L && it.badge == "Inactive" }
    }
    val totalNetSale = remember(customerActiveRows) { customerActiveRows.sumOf { it.netSaleTaxable } }
    val totalEstProfit = remember(customerActiveRows) { customerActiveRows.sumOf { it.estProfit } }
    val totalPurchase = remember(supplierRows) { supplierRows.sumOf { it.purchaseTaxable } }
    val anyMissingCost = remember(customerActiveRows) { customerActiveRows.any { it.hasMissingCost } }
    val bestCustomer = customerActiveRows.firstOrNull()
    val bestSupplier = supplierRows.firstOrNull()

    val shownRows = remember(allRows, mode, badgeFilter, sortBy, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val base = if (mode == "suppliers") {
            allRows.filter { it.purchaseTaxable > 0.005 }
        } else {
            when (badgeFilter) {
                "All" -> allRows.filter { it.billCount > 0 || it.returnCount > 0 || it.netSaleTaxable > 0.005 }
                "Inactive" -> allRows.filter { it.badge == "Inactive" }
                else -> allRows.filter { it.badge == badgeFilter }
            }
        }
        val searched = if (q.isEmpty()) base else base.filter {
            it.partyName.lowercase(Locale.US).contains(q) ||
                it.groupName.lowercase(Locale.US).contains(q) ||
                it.topItemName.lowercase(Locale.US).contains(q)
        }
        when {
            mode == "suppliers" -> searched.sortedByDescending { it.purchaseTaxable }
            sortBy == "sale" -> searched.sortedByDescending { it.netSaleTaxable }
            sortBy == "profit" -> searched.sortedByDescending { it.estProfit }
            sortBy == "bills" -> searched.sortedWith(compareByDescending<AccountingEngine.PartyPerformanceRow> { it.billCount }.thenByDescending { it.netSaleTaxable })
            sortBy == "due" -> searched.sortedByDescending { it.currentBalance }
            sortBy == "returns" -> searched.sortedByDescending { it.returnRatePct }
            else -> searched.sortedWith(compareByDescending<AccountingEngine.PartyPerformanceRow> { it.performanceScore }.thenByDescending { it.netSaleTaxable })
        }
    }

    fun exportPerf(asExcel: Boolean) {
        if (fromDate.isNotBlank() && toDate.isNotBlank() && fromDate > toDate) {
            Toast.makeText(context, "From date, To date se pehle honi chahiye", Toast.LENGTH_SHORT).show()
            return
        }
        val def = ALL_REPORT_DEFS.find { it.id == "party_performance" } ?: return
        val ds = buildReportDataset(
            def = def, firm = firm, parties = parties, items = items, txns = txns,
            boms = boms, banks = banks, productions = productions, cheques = cheques,
            loans = loans, assets = assets, godowns = godowns,
            filter = ReportFilterState(preset = preset, fromDate = fromDate, toDate = toDate)
        )
        if (asExcel) NativeExportUtils.exportXlsxReport(context, firm, ds)
        else NativeExportUtils.generateMultiPageReportPdf(context, firm, ds, orientation = "Landscape")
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
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        if (searchOpen) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = TextDark, fontSize = 15.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) Text("Search party, group, item...", color = TextMuted, fontSize = 14.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Column {
                                Text("Party Performance", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Kaunsi party best hai • Score / 100", fontSize = 11.sp, color = TextMuted)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = !searchOpen
                        }) {
                            Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search", tint = TextDark)
                        }
                        Box {
                            IconButton(onClick = { showExportMenu = true }) {
                                Icon(Icons.Default.Share, contentDescription = "Export", tint = primaryTone)
                            }
                            DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Export PDF Report") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = SaleRed) },
                                    onClick = { showExportMenu = false; exportPerf(asExcel = false) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Excel (.xlsx)") },
                                    leadingIcon = { Icon(Icons.Default.TableChart, null, tint = SuccessGreen) },
                                    onClick = { showExportMenu = false; exportPerf(asExcel = true) }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                PerfDatePresetBar(
                    preset = preset,
                    fromDate = fromDate,
                    toDate = toDate,
                    onSelectPreset = { p ->
                        preset = p
                        if (p != "Custom") {
                            val r = computeDatePresetRange(p)
                            fromDate = r.first
                            toDate = r.second
                        }
                    },
                    onPickFrom = { fromDate = it },
                    onPickTo = { toDate = it }
                )
            }

            // Customers / Suppliers Toggle
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val custSel = mode == "customers"
                    Surface(
                        color = if (custSel) primaryTone else Color.Transparent,
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f).clickable { mode = "customers"; badgeFilter = "All" }
                    ) {
                        Text(
                            "Customers (${customerActiveRows.size})",
                            color = if (custSel) Color.White else TextMuted,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 9.dp).wrapContentWidth(Alignment.CenterHorizontally)
                        )
                    }
                    Surface(
                        color = if (!custSel) primaryTone else Color.Transparent,
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f).clickable { mode = "suppliers"; badgeFilter = "All" }
                    ) {
                        Text(
                            "Suppliers (${supplierRows.size})",
                            color = if (!custSel) Color.White else TextMuted,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 9.dp).wrapContentWidth(Alignment.CenterHorizontally)
                        )
                    }
                }
            }

            // Best Performer Spotlight Card
            item {
                if (mode == "customers" && bestCustomer != null) {
                    Surface(
                        color = Color(0xFFFFFBEB),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFFFCD34D)),
                        modifier = Modifier.fillMaxWidth().clickable { selectedRow = bestCustomer }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(color = Color(0xFFFEF3C7), shape = CircleShape, modifier = Modifier.size(34.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.EmojiEvents, null, tint = Color(0xFFB45309), modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("BEST PERFORMING PARTY", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF92400E), letterSpacing = 0.4.sp)
                                    Text(bestCustomer.partyName, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(color = Color(0xFF92400E), shape = RoundedCornerShape(10.dp)) {
                                    Text("${bestCustomer.performanceScore}/100", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PerfMetricCell("Net Sale", fmtPerfRs(bestCustomer.netSaleTaxable, curSym), SuccessGreen, Modifier.weight(1f))
                                PerfMetricCell("Est. Profit", fmtPerfRs(bestCustomer.estProfit, curSym), if (bestCustomer.estProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
                                PerfMetricCell("Bills / Share", "${bestCustomer.billCount} (${"%.0f".format(Locale.US, bestCustomer.saleSharePct)}%)", BrandBlue, Modifier.weight(1f))
                            }
                        }
                    }
                } else if (mode == "suppliers" && bestSupplier != null) {
                    Surface(
                        color = BrandBlueLight,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth().clickable { selectedRow = bestSupplier }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("TOP SUPPLIER (BY PURCHASE)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, letterSpacing = 0.4.sp)
                            Text(bestSupplier.partyName, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Net Purchase: ${fmtPerfExactRs(bestSupplier.purchaseTaxable, curSym)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SuccessGreen)
                        }
                    }
                }
            }

            // Summary KPI Strip
            item {
                if (mode == "customers") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PerfMiniStat("Total Net Sale", fmtPerfRs(totalNetSale, curSym), SuccessGreen, Modifier.weight(1f))
                        PerfMiniStat("Est. Profit", fmtPerfRs(totalEstProfit, curSym), if (totalEstProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
                        PerfMiniStat("Inactive", "$inactiveCount parties", if (inactiveCount > 0) WarningOrange else TextMuted, Modifier.weight(1f))
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PerfMiniStat("Total Purchase", fmtPerfRs(totalPurchase, curSym), BrandBlue, Modifier.weight(1f))
                        PerfMiniStat("Suppliers", "${supplierRows.size}", TextDark, Modifier.weight(1f))
                    }
                }
            }

            if (mode == "customers" && anyMissingCost) {
                item {
                    Surface(
                        color = WarningLight,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Note: Kuch sold items ka Purchase Cost ${curSym}0 hai — unka profit estimate zyada dikh sakta hai. Exact profit ke liye item ka Purch Cost set karein.",
                            fontSize = 11.sp,
                            color = Color(0xFF92400E),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Filter & Sort Chips (Customers Mode)
            if (mode == "customers") {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("All", "Top VIP", "High Margin", "Regular", "High Return", "Slow Pay", "Inactive").forEach { bf ->
                                FilterChip(
                                    selected = badgeFilter == bf,
                                    onClick = { badgeFilter = bf },
                                    label = { Text(bf, fontSize = 10.8.sp, maxLines = 1) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Sort:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            listOf(
                                "score" to "Best Score",
                                "sale" to "Net Sale",
                                "profit" to "Profit",
                                "bills" to "Bills",
                                "due" to "Due Bal",
                                "returns" to "Return %"
                            ).forEach { (k, lbl) ->
                                AssistChip(
                                    onClick = { sortBy = k },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = if (sortBy == k) BrandBlueLight else Color.White,
                                        labelColor = if (sortBy == k) BrandBlue else TextMuted
                                    ),
                                    label = { Text(lbl, fontSize = 10.5.sp, fontWeight = if (sortBy == k) FontWeight.Bold else FontWeight.Normal) }
                                )
                            }
                        }
                    }
                }
            }

            if (shownRows.isEmpty()) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(32.dp), contentAlignment = Alignment.Center) {
                            Text("Selected period/filter me koi party data nahi mila.", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                itemsIndexed(shownRows, key = { _, r -> "${r.partyId}_${r.partyName.trim().lowercase(Locale.US)}" }) { idx, r ->
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (idx == 0 && mode == "customers" && r.performanceScore > 0) Color(0xFFFCD34D) else BorderSubtle),
                        modifier = Modifier.fillMaxWidth().clickable { selectedRow = r }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PerfRankBadge(idx + 1)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(r.partyName, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        PerfBadgePill(if (mode == "suppliers") "Supplier" else r.badge)
                                        Text(r.groupName, fontSize = 10.5.sp, color = TextMuted, maxLines = 1)
                                    }
                                }
                                if (mode == "customers") {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("${r.performanceScore}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone)
                                        Text("Score", fontSize = 10.5.sp, color = TextMuted)
                                    }
                                } else {
                                    Text(fmtPerfExactRs(r.purchaseTaxable, curSym), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                }
                            }

                            if (mode == "customers") {
                                val progress = (r.saleSharePct / 100.0).toFloat().coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                    color = if (idx == 0) Color(0xFFD97706) else primaryTone,
                                    trackColor = SurfaceTonal
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PerfMetricCell("Net Sale (${"%.0f".format(Locale.US, r.saleSharePct)}%)", fmtPerfRs(r.netSaleTaxable, curSym), SuccessGreen, Modifier.weight(1.1f))
                                    PerfMetricCell("Profit (${"%.0f".format(Locale.US, r.profitMarginPct)}%)", fmtPerfRs(r.estProfit, curSym), if (r.estProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
                                    PerfMetricCell("Bills", "${r.billCount} (Avg ${fmtPerfRs(r.avgBillValue, curSym)})", TextDark, Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val dueLabel = if (r.maxOverdueDays > 30) "Due (${r.maxOverdueDays}d)" else "Balance"
                                    val dueVal = if (r.currentBalance > 0.005) fmtPerfRs(r.currentBalance, curSym) else if (r.currentBalance < -0.005) "Give ${fmtPerfRs(abs(r.currentBalance), curSym)}" else "Clear"
                                    PerfMetricCell(dueLabel, dueVal, if (r.maxOverdueDays > 60) SaleRed else if (r.currentBalance > 0.005) WarningOrange else SuccessGreen, Modifier.weight(1f))
                                    PerfMetricCell("Return %", "${"%.1f".format(Locale.US, r.returnRatePct)}%", if (r.returnRatePct >= 15.0) SaleRed else TextDark, Modifier.weight(0.8f))
                                    PerfMetricCell("Top Item", r.topItemName.ifBlank { "-" }, BrandBlue, Modifier.weight(1.2f))
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PerfMetricCell("Net Purchase", fmtPerfRs(r.purchaseTaxable, curSym), BrandBlue, Modifier.weight(1f))
                                    PerfMetricCell("Live Balance", if (r.currentBalance < -0.005) "Give ${fmtPerfRs(abs(r.currentBalance), curSym)}" else fmtPerfRs(r.currentBalance, curSym), if (r.currentBalance < -0.005) WarningOrange else TextDark, Modifier.weight(1f))
                                    PerfMetricCell("Last Txn", r.lastTxnDate.ifBlank { "-" }, TextMuted, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    selectedRow?.let { r ->
        ModalBottomSheet(onDismissRequest = { selectedRow = null }, containerColor = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(r.partyName, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PerfBadgePill(r.badge)
                            Text("Group: ${r.groupName}", fontSize = 11.5.sp, color = TextMuted)
                        }
                    }
                    Surface(color = BrandBlueLight, shape = RoundedCornerShape(10.dp)) {
                        Text("${r.performanceScore}/100", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = BorderSubtle)
                PerfDetailRow("Gross Sale (Excl. GST)", fmtPerfExactRs(r.grossSaleTaxable, curSym))
                PerfDetailRow("Sale Returns", fmtPerfExactRs(r.returnTaxable, curSym), if (r.returnTaxable > 0.005) SaleRed else TextDark)
                PerfDetailRow("Net Sale (Excl. GST)", fmtPerfExactRs(r.netSaleTaxable, curSym), SuccessGreen)
                PerfDetailRow("Sale Share", "${"%.1f".format(Locale.US, r.saleSharePct)}%", BrandBlue)
                PerfDetailRow("Est. Gross Profit", "${fmtPerfExactRs(r.estProfit, curSym)} (${"%.1f".format(Locale.US, r.profitMarginPct)}%)", if (r.estProfit >= 0) SuccessGreen else SaleRed)
                PerfDetailRow("Invoices / Returns", "${r.billCount} bills / ${r.returnCount} ret (${"%.1f".format(Locale.US, r.returnRatePct)}%)")
                PerfDetailRow("Average Bill Value", fmtPerfExactRs(r.avgBillValue, curSym))
                PerfDetailRow("Period Collected", fmtPerfExactRs(r.periodCollected, curSym), SuccessGreen)
                PerfDetailRow("Net Purchase", fmtPerfExactRs(r.purchaseTaxable, curSym))
                PerfDetailRow(
                    "Live Balance",
                    if (r.currentBalance > 0.005) "You'll Get ${fmtPerfExactRs(r.currentBalance, curSym)}" else if (r.currentBalance < -0.005) "You'll Give ${fmtPerfExactRs(abs(r.currentBalance), curSym)}" else "Settled (${curSym}0)",
                    if (r.currentBalance > 0.005) WarningOrange else SuccessGreen
                )
                if (r.maxOverdueDays > 0L) PerfDetailRow("Oldest Pending Bill", "${r.maxOverdueDays} days", if (r.maxOverdueDays > 60) SaleRed else WarningOrange)
                PerfDetailRow("Last Activity", if (r.daysSinceLastSale >= 0) "${r.lastTxnDate} (${r.daysSinceLastSale}d ago)" else r.lastTxnDate.ifBlank { "-" })
                if (r.topItemName.isNotBlank()) PerfDetailRow("Most Bought Item", r.topItemName, BrandBlue)
                if (r.hasMissingCost) {
                    Text(
                        "* Kuch items ka Purchase Cost ${curSym}0 hone se profit estimate approximate hai.",
                        fontSize = 11.sp,
                        color = WarningOrange
                    )
                }
                Spacer(Modifier.height(8.dp))
                val partyObj = parties.find { it.id == r.partyId } ?: parties.find { it.name.equals(r.partyName, true) }
                if (partyObj != null) {
                    Button(
                        onClick = {
                            selectedRow = null
                            onOpenParty(partyObj)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.Person, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Party Ledger", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ---------- ITEM PERFORMANCE SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemPerformanceSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity> = emptyList(),
    banks: List<BankEntity> = emptyList(),
    productions: List<ProductionEntity> = emptyList(),
    cheques: List<ChequeEntity> = emptyList(),
    loans: List<LoanEntity> = emptyList(),
    assets: List<AssetEntity> = emptyList(),
    godowns: List<GodownEntity> = emptyList(),
    onOpenItem: (ItemEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val todayIso = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var preset by remember { mutableStateOf("This FY") }
    var fromDate by remember { mutableStateOf(computeDatePresetRange("This FY").first) }
    var toDate by remember { mutableStateOf(computeDatePresetRange("This FY").second) }
    var includeDead by remember { mutableStateOf(true) }
    var badgeFilter by remember { mutableStateOf("All") }
    var sortBy by remember { mutableStateOf("score") } // score, sale, profit, qty, margin, buyers, returns, slow
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showExportMenu by remember { mutableStateOf(false) }
    var selectedRow by remember { mutableStateOf<AccountingEngine.ItemPerformanceRow?>(null) }

    val allRows = remember(items, txns, fromDate, toDate, todayIso) {
        AccountingEngine.computeItemPerformance(items, txns, fromDate, toDate, todayIso, includeZeroSale = true)
    }
    val soldRows = remember(allRows) { allRows.filter { it.invoiceCount > 0 || abs(it.soldQty) > 0.0001 } }
    val deadCount = remember(allRows) { allRows.count { it.badge == "Dead Stock" } }
    val totalNetSale = remember(soldRows) { soldRows.sumOf { it.netSaleTaxable } }
    val totalEstProfit = remember(soldRows) { soldRows.sumOf { it.estProfit } }
    val anyMissingCost = remember(soldRows) { soldRows.any { it.hasMissingCost } }
    val bestItem = soldRows.firstOrNull()

    val shownRows = remember(allRows, includeDead, badgeFilter, sortBy, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val scopeList = if (includeDead) allRows else allRows.filter { it.invoiceCount > 0 || abs(it.soldQty) > 0.0001 }
        val filtered = if (badgeFilter == "All") scopeList else scopeList.filter { it.badge == badgeFilter }
        val searched = if (q.isEmpty()) filtered else filtered.filter {
            it.itemName.lowercase(Locale.US).contains(q) ||
                it.hsn.lowercase(Locale.US).contains(q) ||
                it.topVariantName.lowercase(Locale.US).contains(q) ||
                it.topBuyerName.lowercase(Locale.US).contains(q)
        }
        when (sortBy) {
            "sale" -> searched.sortedByDescending { it.netSaleTaxable }
            "profit" -> searched.sortedByDescending { it.estProfit }
            "qty" -> searched.sortedByDescending { it.soldQty }
            "margin" -> searched.sortedByDescending { it.marginPct }
            "buyers" -> searched.sortedByDescending { it.uniqueBuyerCount }
            "returns" -> searched.sortedByDescending { it.returnRatePct }
            "slow" -> searched.sortedWith(compareBy<AccountingEngine.ItemPerformanceRow> { it.soldQty }.thenByDescending { it.stockValue })
            else -> searched.sortedWith(compareByDescending<AccountingEngine.ItemPerformanceRow> { it.performanceScore }.thenByDescending { it.netSaleTaxable })
        }
    }

    fun exportPerf(asExcel: Boolean) {
        if (fromDate.isNotBlank() && toDate.isNotBlank() && fromDate > toDate) {
            Toast.makeText(context, "From date, To date se pehle honi chahiye", Toast.LENGTH_SHORT).show()
            return
        }
        val def = ALL_REPORT_DEFS.find { it.id == "item_performance" } ?: return
        val ds = buildReportDataset(
            def = def, firm = firm, parties = parties, items = items, txns = txns,
            boms = boms, banks = banks, productions = productions, cheques = cheques,
            loans = loans, assets = assets, godowns = godowns,
            filter = ReportFilterState(preset = preset, fromDate = fromDate, toDate = toDate)
        )
        if (asExcel) NativeExportUtils.exportXlsxReport(context, firm, ds)
        else NativeExportUtils.generateMultiPageReportPdf(context, firm, ds, orientation = "Landscape")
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
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        if (searchOpen) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = TextDark, fontSize = 15.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) Text("Search item, HSN, size, buyer...", color = TextMuted, fontSize = 14.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Column {
                                Text("Item Performance", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Best Seller, Margin & Dead Stock", fontSize = 11.sp, color = TextMuted)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = !searchOpen
                        }) {
                            Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search", tint = TextDark)
                        }
                        Box {
                            IconButton(onClick = { showExportMenu = true }) {
                                Icon(Icons.Default.Share, contentDescription = "Export", tint = primaryTone)
                            }
                            DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Export PDF Report") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = SaleRed) },
                                    onClick = { showExportMenu = false; exportPerf(asExcel = false) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Excel (.xlsx)") },
                                    leadingIcon = { Icon(Icons.Default.TableChart, null, tint = SuccessGreen) },
                                    onClick = { showExportMenu = false; exportPerf(asExcel = true) }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                PerfDatePresetBar(
                    preset = preset,
                    fromDate = fromDate,
                    toDate = toDate,
                    onSelectPreset = { p ->
                        preset = p
                        if (p != "Custom") {
                            val r = computeDatePresetRange(p)
                            fromDate = r.first
                            toDate = r.second
                        }
                    },
                    onPickFrom = { fromDate = it },
                    onPickTo = { toDate = it }
                )
            }

            // Best Item Hero Card
            if (bestItem != null) {
                item {
                    Surface(
                        color = SuccessLight,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().clickable { selectedRow = bestItem }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(color = Color.White, shape = CircleShape, modifier = Modifier.size(34.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Star, null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("BEST PERFORMING ITEM", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = SuccessGreen, letterSpacing = 0.4.sp)
                                    Text(bestItem.itemName, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(color = SuccessGreen, shape = RoundedCornerShape(10.dp)) {
                                    Text("${bestItem.performanceScore}/100", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PerfMetricCell("Sold Qty", "${fmtPerfQty(bestItem.soldQty)} ${bestItem.unit}", TextDark, Modifier.weight(1f))
                                PerfMetricCell("Net Sale", fmtPerfRs(bestItem.netSaleTaxable, curSym), SuccessGreen, Modifier.weight(1f))
                                PerfMetricCell(
                                    if (bestItem.topVariantName.isNotBlank()) "Top Size" else "Margin",
                                    if (bestItem.topVariantName.isNotBlank()) bestItem.topVariantName else "${"%.1f".format(Locale.US, bestItem.marginPct)}%",
                                    BrandBlue,
                                    Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Summary KPI Strip
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PerfMiniStat("Net Sale", fmtPerfRs(totalNetSale, curSym), SuccessGreen, Modifier.weight(1f))
                    PerfMiniStat("Est. Profit", fmtPerfRs(totalEstProfit, curSym), if (totalEstProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
                    PerfMiniStat("Dead Stock", "$deadCount items", if (deadCount > 0) SaleRed else TextMuted, Modifier.weight(1f))
                }
            }

            if (anyMissingCost) {
                item {
                    Surface(
                        color = WarningLight,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Note: Kuch items ka Purchase Cost ${curSym}0 hai — exact Margin % dekhne ke liye item edit karke Purch Cost bharein.",
                            fontSize = 11.sp,
                            color = Color(0xFF92400E),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Badge Filters & Sold/Dead toggle + Sort Chips
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = includeDead,
                            onClick = { includeDead = !includeDead },
                            label = { Text(if (includeDead) "Incl. Dead Stock" else "Sold Only", fontSize = 10.8.sp) }
                        )
                        listOf("All", "Best Seller", "High Margin", "Fast Moving", "High Return", "Low Stock", "Dead Stock", "Slow Moving").forEach { bf ->
                            FilterChip(
                                selected = badgeFilter == bf,
                                onClick = { badgeFilter = bf },
                                label = { Text(bf, fontSize = 10.8.sp, maxLines = 1) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Sort:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                        listOf(
                            "score" to "Best Score",
                            "sale" to "Net Sale",
                            "profit" to "Profit",
                            "qty" to "Qty Sold",
                            "margin" to "Margin %",
                            "buyers" to "Buyers",
                            "returns" to "Return %",
                            "slow" to "Slow/Dead"
                        ).forEach { (k, lbl) ->
                            AssistChip(
                                onClick = { sortBy = k },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (sortBy == k) BrandBlueLight else Color.White,
                                    labelColor = if (sortBy == k) BrandBlue else TextMuted
                                ),
                                label = { Text(lbl, fontSize = 10.5.sp, fontWeight = if (sortBy == k) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                }
            }

            if (shownRows.isEmpty()) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(32.dp), contentAlignment = Alignment.Center) {
                            Text("Selected period/filter me koi item data nahi mila.", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                itemsIndexed(shownRows, key = { _, r -> "${r.itemId}_${r.itemName.trim().lowercase(Locale.US)}" }) { idx, r ->
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (idx == 0 && r.performanceScore > 0) SuccessGreen.copy(alpha = 0.5f) else BorderSubtle),
                        modifier = Modifier.fillMaxWidth().clickable { selectedRow = r }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PerfRankBadge(idx + 1)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(r.itemName, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        PerfBadgePill(r.badge)
                                        if (r.topVariantName.isNotBlank()) {
                                            Text("Top: ${r.topVariantName}", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("${r.performanceScore}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone)
                                    Text("Score", fontSize = 10.5.sp, color = TextMuted)
                                }
                            }

                            val progress = (r.saleSharePct / 100.0).toFloat().coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                color = if (r.badge == "Dead Stock") SaleRed else if (idx == 0) SuccessGreen else primaryTone,
                                trackColor = SurfaceTonal
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val qtyLbl = if (r.freeQty > 0.001) "${fmtPerfQty(r.soldQty)} (+${fmtPerfQty(r.freeQty)}F)" else "${fmtPerfQty(r.soldQty)} ${r.unit}"
                                PerfMetricCell("Sold Qty", qtyLbl, TextDark, Modifier.weight(1.05f))
                                PerfMetricCell("Net Sale (${"%.0f".format(Locale.US, r.saleSharePct)}%)", fmtPerfRs(r.netSaleTaxable, curSym), SuccessGreen, Modifier.weight(1.1f))
                                PerfMetricCell("Profit (${"%.0f".format(Locale.US, r.marginPct)}%)", fmtPerfRs(r.estProfit, curSym), if (r.estProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val stkSuffix = r.estDaysStockLeft?.let { " (~${"%.0f".format(Locale.US, it)}d)" }.orEmpty()
                                PerfMetricCell("Stock", "${fmtPerfQty(r.currentStock)}$stkSuffix", if (r.currentStock <= 0.0) SaleRed else TextDark, Modifier.weight(1f))
                                PerfMetricCell("Buyers / Ret", "${r.uniqueBuyerCount} / ${"%.0f".format(Locale.US, r.returnRatePct)}%", if (r.returnRatePct >= 15.0) SaleRed else TextDark, Modifier.weight(0.95f))
                                PerfMetricCell("Top Buyer", r.topBuyerName.ifBlank { "-" }, BrandBlue, Modifier.weight(1.15f))
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    selectedRow?.let { r ->
        ModalBottomSheet(onDismissRequest = { selectedRow = null }, containerColor = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(r.itemName, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PerfBadgePill(r.badge)
                            if (r.hsn.isNotBlank()) Text("HSN: ${r.hsn}", fontSize = 11.5.sp, color = TextMuted)
                        }
                    }
                    Surface(color = SuccessLight, shape = RoundedCornerShape(10.dp)) {
                        Text("${r.performanceScore}/100", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = SuccessGreen, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = BorderSubtle)
                PerfDetailRow("Net Qty Sold", "${fmtPerfQty(r.soldQty)} ${r.unit}${if (r.freeQty > 0.001) " (+${fmtPerfQty(r.freeQty)} Free)" else ""}")
                PerfDetailRow("Avg Selling Rate", "${fmtPerfExactRs(r.avgSellingRate, curSym)} / ${r.unit}")
                PerfDetailRow("Gross Sale (Excl. GST)", fmtPerfExactRs(r.grossSaleTaxable, curSym))
                PerfDetailRow("Returns", "${fmtPerfExactRs(r.returnTaxable, curSym)} (${"%.1f".format(Locale.US, r.returnRatePct)}%)", if (r.returnRatePct >= 15.0) SaleRed else TextDark)
                PerfDetailRow("Net Sale (Share ${"%.1f".format(Locale.US, r.saleSharePct)}%)", fmtPerfExactRs(r.netSaleTaxable, curSym), SuccessGreen)
                PerfDetailRow("Est. Cost", fmtPerfExactRs(r.estCost, curSym))
                PerfDetailRow("Est. Profit / Margin", "${fmtPerfExactRs(r.estProfit, curSym)} (${"%.1f".format(Locale.US, r.marginPct)}%)", if (r.estProfit >= 0) SuccessGreen else SaleRed)
                PerfDetailRow("Invoices / Unique Buyers", "${r.invoiceCount} bills / ${r.uniqueBuyerCount} buyers", BrandBlue)
                PerfDetailRow("Sales Speed (per 30d)", "${fmtPerfQty(r.velocityPer30d)} ${r.unit}")
                PerfDetailRow("Current Stock", "${fmtPerfQty(r.currentStock)} ${r.unit} (Val: ${fmtPerfRs(r.stockValue, curSym)})", if (r.currentStock <= 0.0) SaleRed else TextDark)
                r.estDaysStockLeft?.let { dLeft ->
                    PerfDetailRow("Est. Days of Stock Left", "~${"%.0f".format(Locale.US, dLeft)} days", if (dLeft < 15.0) WarningOrange else SuccessGreen)
                }
                if (r.topVariantName.isNotBlank()) PerfDetailRow("Best Size / Variant", r.topVariantName, BrandBlue)
                if (r.topBuyerName.isNotBlank()) PerfDetailRow("Top Buyer", r.topBuyerName, BrandBlue)
                PerfDetailRow("Last Sold Date", if (r.daysSinceLastSale >= 0) "${r.lastSoldDate} (${r.daysSinceLastSale}d ago)" else "No sales in range")
                if (r.hasMissingCost) {
                    Text(
                        "* Purchase Cost ${curSym}0 set hai — Margin % exact ke liye item edit karein.",
                        fontSize = 11.sp,
                        color = WarningOrange
                    )
                }
                Spacer(Modifier.height(8.dp))
                val itemObj = items.find { it.id == r.itemId } ?: items.find { it.name.equals(r.itemName, true) }
                if (itemObj != null) {
                    Button(
                        onClick = {
                            selectedRow = null
                            onOpenItem(itemObj)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.Inventory2, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Item Details", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
