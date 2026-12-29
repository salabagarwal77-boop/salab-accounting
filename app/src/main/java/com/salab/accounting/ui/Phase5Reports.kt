package com.salab.accounting.ui

import android.graphics.Color as AndroidColor
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PdfBadgeRed = Color(0xFFD93025)
private val XlsBadgeGreen = Color(0xFF1E8E3E)
private val CaBadgeBlue = Color(0xFF1976D2)
private val StarGold = Color(0xFFF59E0B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsAndExportsSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity> = emptyList(),
    loans: List<LoanEntity> = emptyList(),
    assets: List<AssetEntity> = emptyList(),
    godowns: List<GodownEntity> = emptyList(),
    initialReportId: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var favIds by remember { mutableStateOf(AppPrefs.getFavReports(context)) }
    var activeReport by remember(initialReportId) {
        mutableStateOf(initialReportId?.let { id -> ALL_REPORT_DEFS.find { it.id == id } })
    }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showHubMenu by remember { mutableStateOf(false) }

    val currentReport = activeReport
    if (currentReport != null) {
        ReportDetailViewer(
            def = currentReport,
            firm = firm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            onBack = { activeReport = null }
        )
        return
    }

    val filteredDefs = remember(searchQuery) {
        if (searchQuery.isBlank()) ALL_REPORT_DEFS
        else ALL_REPORT_DEFS.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.category.contains(searchQuery, ignoreCase = true)
        }
    }
    val favDefs = remember(favIds, filteredDefs) {
        filteredDefs.filter { it.id in favIds }
    }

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
                                        if (searchQuery.isEmpty()) Text("Search 48 reports...", color = TextMuted, fontSize = 15.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text("Reports", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark)
                        }
                    },
                actions = {
                    IconButton(onClick = {
                        if (searchOpen && searchQuery.isNotEmpty()) searchQuery = ""
                        else searchOpen = !searchOpen
                    }) {
                        Icon(
                            if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "Search Reports",
                            tint = TextDark
                        )
                    }
                    Box {
                        IconButton(onClick = { showHubMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Backup & More", tint = TextDark)
                        }
                        DropdownMenu(expanded = showHubMenu, onDismissRequest = { showHubMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Export Full JSON Backup") },
                                leadingIcon = { Icon(Icons.Default.CloudUpload, null, tint = SuccessGreen) },
                                onClick = {
                                    showHubMenu = false
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                NativeExportUtils.exportJsonBackup(
                                                    context, listOf(firm), parties, items, txns, boms, banks,
                                                    productions, cheques, loans, assets, godowns
                                                )
                                            }
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Backup failed: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Wholesale Rate Card PDF") },
                                leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = PdfBadgeRed) },
                                onClick = {
                                    showHubMenu = false
                                    NativeExportUtils.generateRateCardPdf(context, firm, items, isWholesale = true)
                                }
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
            modifier = Modifier.padding(padding).imePadding().fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (favDefs.isNotEmpty()) {
                item(key = "cat_fav") {
                    ReportCategoryCard(
                        title = "Favourite Reports",
                        reports = favDefs,
                        favIds = favIds,
                        onToggleFav = { id -> favIds = AppPrefs.toggleFavReport(context, id) },
                        onOpenReport = { def -> activeReport = def }
                    )
                }
            }

            REPORT_CATEGORIES.forEach { cat ->
                val catReports = filteredDefs.filter { it.category == cat }
                if (catReports.isNotEmpty()) {
                    item(key = "cat_$cat") {
                        ReportCategoryCard(
                            title = cat,
                            reports = catReports,
                            favIds = favIds,
                            onToggleFav = { id -> favIds = AppPrefs.toggleFavReport(context, id) },
                            onOpenReport = { def -> activeReport = def }
                        )
                    }
                }
            }

            if (filteredDefs.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        Text("Koi report \"$searchQuery\" se match nahi hua.", color = TextMuted, fontSize = 14.sp)
                    }
                }
            }

            // Bottom Full Backup Convenience Card
            if (searchQuery.isBlank()) {
                item {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                NativeExportUtils.exportJsonBackup(
                                                    context, listOf(firm), parties, items, txns, boms, banks,
                                                    productions, cheques, loans, assets, godowns
                                                )
                                            }
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Backup failed: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Full App Backup (JSON)", fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = SuccessGreen)
                                Text("Saare firms, parties, items, bills & banks save karein", fontSize = 11.5.sp, color = TextMuted)
                            }
                            Icon(Icons.Default.CloudUpload, contentDescription = null, tint = SuccessGreen)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun ReportCategoryCard(
    title: String,
    reports: List<ReportDef>,
    favIds: Set<String>,
    onToggleFav: (String) -> Unit,
    onOpenReport: (ReportDef) -> Unit
) {
    val primaryTone = MaterialTheme.colorScheme.primary
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                title.uppercase(),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.5.sp,
                letterSpacing = 0.4.sp,
                color = primaryTone,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f), thickness = 0.7.dp)
            reports.forEach { def ->
                val isFav = def.id in favIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenReport(def) }
                        .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        def.title,
                        fontSize = 14.5.sp,
                        color = TextDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    IconButton(
                        modifier = Modifier.size(40.dp),
                        onClick = { onToggleFav(def.id) }
                    ) {
                        Icon(
                            if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "Favourite",
                            tint = if (isFav) StarGold else Color(0xFFCBD5E1),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

// ---------- INDIVIDUAL REPORT DETAIL VIEWER (MATCHES PARTY STATEMENT SCREENSHOTS) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportDetailViewer(
    def: ReportDef,
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val initialPreset = if (def.id == "gstr_9" || def.id == "trial_balance" || def.id == "balance_sheet") "This FY" else "This Month"
    val initialRange = remember(def.id) { computeDatePresetRange(initialPreset) }

    var filterState by remember(def.id) {
        mutableStateOf(
            ReportFilterState(
                preset = initialPreset,
                fromDate = initialRange.first,
                toDate = initialRange.second,
                selectedBankName = banks.firstOrNull()?.name ?: ""
            )
        )
    }

    var presetMenuExpanded by remember { mutableStateOf(false) }
    var showFiltersSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showPartyPicker by remember { mutableStateOf(false) }
    var showBankPicker by remember { mutableStateOf(false) }
    var showLoanPicker by remember { mutableStateOf(false) }
    var saveDirectlyToDownloads by remember { mutableStateOf(false) }

    val dataset = remember(def.id, filterState, parties, items, txns, boms, banks, productions, cheques, loans, assets, godowns) {
        buildReportDataset(def, firm, parties, items, txns, boms, banks, productions, cheques, loans, assets, godowns, filterState)
    }

    val selectedParty = parties.find { it.id == filterState.selectedPartyId }
    val selectedLoan = loans.find { it.id == filterState.selectedLoanId }
    val partyMissing = def.needsParty && selectedParty == null

    fun ensureReadyAndExport(action: (ReportDataset) -> Unit) {
        if (partyMissing) {
            Toast.makeText(context, "Pehle ek party select karein", Toast.LENGTH_SHORT).show()
            showPartyPicker = true
            return
        }
        action(dataset)
    }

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
                        Text(
                            def.title,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            letterSpacing = (-0.2).sp,
                            color = TextDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                actions = {
                    // CA Share Badge
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(width = 32.dp, height = 34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { ensureReadyAndExport { showExportSheet = true } },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "CA Share", tint = CaBadgeBlue, modifier = Modifier.size(14.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(CaBadgeBlue)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text("CA", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }

                    // Pdf Badge
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .border(1.3.dp, PdfBadgeRed, RoundedCornerShape(5.dp))
                            .clip(RoundedCornerShape(5.dp))
                            .clickable {
                                ensureReadyAndExport { d ->
                                    NativeExportUtils.generateMultiPageReportPdf(context, firm, d, filterState.pdfOrientation, saveDirectlyToDownloads)
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Pdf", color = PdfBadgeRed, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                    }

                    // xls Badge (exports real .xlsx workbook!)
                    Box(
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .background(XlsBadgeGreen, RoundedCornerShape(5.dp))
                            .clip(RoundedCornerShape(5.dp))
                            .clickable {
                                ensureReadyAndExport { d ->
                                    NativeExportUtils.exportXlsxReport(context, firm, d, saveDirectlyToDownloads)
                                }
                            }
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("xls", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                    }
                }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // Date Preset & Range Bar (White)
            Surface(color = Color.White, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column {
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable { presetMenuExpanded = true }
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    filterState.preset,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextDark,
                                    maxLines = 1
                                )
                                Icon(Icons.Default.ArrowDropDown, null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(expanded = presetMenuExpanded, onDismissRequest = { presetMenuExpanded = false }) {
                                DATE_PRESETS.forEach { preset ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                preset,
                                                fontWeight = if (preset == filterState.preset) FontWeight.Bold else FontWeight.Normal,
                                                color = if (preset == filterState.preset) BrandBlue else TextDark
                                            )
                                        },
                                        onClick = {
                                            presetMenuExpanded = false
                                            if (preset == "Custom") {
                                                filterState = filterState.copy(preset = "Custom")
                                            } else {
                                                val (f, t) = computeDatePresetRange(preset)
                                                filterState = filterState.copy(preset = preset, fromDate = f, toDate = t)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.width(1.dp).height(20.dp).background(Color(0xFFCBD5E1)))
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Default.CalendarToday, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (filterState.fromDate.isNotBlank()) formatDisplayDateSlash(filterState.fromDate) else "Start",
                                fontSize = 12.5.sp,
                                color = TextDark,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    showAndroidDatePicker(context, filterState.fromDate) { picked ->
                                        filterState = filterState.copy(preset = "Custom", fromDate = picked)
                                    }
                                }.padding(vertical = 2.dp, horizontal = 2.dp)
                            )
                            Text("  TO  ", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            Text(
                                if (filterState.toDate.isNotBlank()) formatDisplayDateSlash(filterState.toDate) else "End",
                                fontSize = 12.5.sp,
                                color = TextDark,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    showAndroidDatePicker(context, filterState.toDate) { picked ->
                                        filterState = filterState.copy(preset = "Custom", toDate = picked)
                                    }
                                }.padding(vertical = 2.dp, horizontal = 2.dp)
                            )
                        }
                    }

                    // Filters Applied + Filters Pill Button
                    HorizontalDivider(color = Color(0xFFF1F5F9))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Filters Applied:", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TextDark)
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                color = Color.White,
                                modifier = Modifier.clickable { showFiltersSheet = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.FilterList, null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Filters", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (def.supportsTheme) {
                                AppliedFilterChip("Theme - ${filterState.viewTheme}") { showFiltersSheet = true }
                            }
                            if (filterState.pdfOrientation != "Auto") {
                                AppliedFilterChip("PDF - ${filterState.pdfOrientation}") { showFiltersSheet = true }
                            }
                            if (def.supportsTxnFilter && filterState.txnTypeFilter != "All") {
                                AppliedFilterChip("Type - ${filterState.txnTypeFilter}") { showFiltersSheet = true }
                            }
                            if (def.supportsGstFilter && filterState.gstSlabFilter != "All") {
                                AppliedFilterChip("GST - ${filterState.gstSlabFilter}") { showFiltersSheet = true }
                            }
                            if (saveDirectlyToDownloads) {
                                AppliedFilterChip("Mode - Save to Downloads") { showFiltersSheet = true }
                            }
                            if (!def.supportsTheme && filterState.pdfOrientation == "Auto" && filterState.txnTypeFilter == "All" && filterState.gstSlabFilter == "All" && !saveDirectlyToDownloads) {
                                AppliedFilterChip("Period - ${filterState.preset}") { showFiltersSheet = true }
                            }
                        }
                    }
                }
            }

            // Blue Gradient Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f), canvasBg, canvasBg)))
            ) {
                LazyColumn(
                    modifier = Modifier.imePadding().fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Party Selector (matches screenshots 1000179691 & 1000179692!)
                    if (def.needsParty) {
                        item {
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable { showPartyPicker = true }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    if (selectedParty == null) {
                                        Text("Select Party", fontSize = 15.sp, color = TextMuted)
                                        Icon(Icons.Default.ArrowDropDown, null, tint = BrandBlue)
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(Icons.Default.Search, null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                selectedParty.name.uppercase(),
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextDark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { filterState = filterState.copy(selectedPartyId = null) }
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear Party", tint = TextMuted, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bank Selector
                    if (def.needsBank && banks.isNotEmpty()) {
                        item {
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable { showBankPicker = true }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.AccountBalance, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            filterState.selectedBankName.ifBlank { banks.first().name },
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = TextDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(Icons.Default.ArrowDropDown, null, tint = BrandBlue)
                                }
                            }
                        }
                    }

                    // Loan Selector
                    if (def.needsLoan && loans.isNotEmpty()) {
                        item {
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable { showLoanPicker = true }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        selectedLoan?.title ?: "All Loans (${loans.size})",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(Icons.Default.ArrowDropDown, null, tint = BrandBlue)
                                }
                            }
                        }
                    }

                    // Empty Party State Illustration (matches screenshot 1000179691!)
                    if (partyMissing) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 64.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                StatementIllustration()
                                Text(
                                    "To see the statement in full detail,\nplease select a party.",
                                    fontSize = 14.5.sp,
                                    color = Color(0xFF475569),
                                    textAlign = TextAlign.Center,
                                    lineHeight = 20.sp
                                )
                                Button(
                                    onClick = { showPartyPicker = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                    shape = RoundedCornerShape(24.dp)
                                ) {
                                    Text("Select Party", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        // 3 KPI Summary Cards Row
                        if (dataset.kpis.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    dataset.kpis.take(3).forEach { kpi ->
                                        val c = remember(kpi.colorHex) {
                                            try { Color(AndroidColor.parseColor(kpi.colorHex)) } catch (_: Exception) { BrandBlue }
                                        }
                                        Surface(
                                            color = Color.White,
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, BorderSubtle),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    kpi.label,
                                                    fontSize = 10.5.sp,
                                                    color = TextMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    kpi.value,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = c,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Scrollable Report Data Table Card
                        item {
                            ReportTableCard(dataset = dataset)
                        }

                        // Optional Footnote (elevated amber warning style when GST/data warning present)
                        if (dataset.footnote.isNotBlank()) {
                            val isWarnNote = dataset.footnote.contains("Warning:", ignoreCase = true)
                            item {
                                Surface(
                                    color = if (isWarnNote) Color(0xFFFEF3C7) else Color(0xFFF8FAFC),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, if (isWarnNote) WarningOrange.copy(alpha = 0.65f) else Color(0xFFCBD5E1)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(
                                            if (isWarnNote) Icons.Default.Warning else Icons.Default.Info,
                                            null,
                                            tint = if (isWarnNote) WarningOrange else BrandBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            dataset.footnote,
                                            fontSize = 11.sp,
                                            color = if (isWarnNote) Color(0xFF92400E) else TextMuted,
                                            fontWeight = if (isWarnNote) FontWeight.Medium else FontWeight.Normal,
                                            lineHeight = 15.sp
                                        )
                                    }
                                }
                            }
                        }

                        // Quick Multi-Format Download Strip
                        item {
                            Surface(color = Color.White, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Easy Download / Share", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextDark)
                                        Text(
                                            if (saveDirectlyToDownloads) "Saving to Downloads" else "Share Mode",
                                            fontSize = 10.5.sp,
                                            color = BrandBlue,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.clickable { saveDirectlyToDownloads = !saveDirectlyToDownloads }
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ExportPillBtn("PDF", PdfBadgeRed, Modifier.weight(1f)) {
                                            NativeExportUtils.generateMultiPageReportPdf(context, firm, dataset, filterState.pdfOrientation, saveDirectlyToDownloads)
                                        }
                                        ExportPillBtn("XLSX", XlsBadgeGreen, Modifier.weight(1f)) {
                                            NativeExportUtils.exportXlsxReport(context, firm, dataset, saveDirectlyToDownloads)
                                        }
                                        ExportPillBtn("CSV", BrandBlue, Modifier.weight(1f)) {
                                            NativeExportUtils.exportReportCsv(context, firm, dataset, saveDirectlyToDownloads)
                                        }
                                        ExportPillBtn("JSON", Color(0xFF475569), Modifier.weight(1f)) {
                                            NativeExportUtils.exportReportJson(context, firm, dataset, saveDirectlyToDownloads)
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(14.dp)) }
                    }
                }
            }
        }
    }

    // ---------- MODAL BOTTOM SHEETS ----------

    if (showExportSheet) {
        ModalBottomSheet(onDismissRequest = { showExportSheet = false }, containerColor = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Export & Share — ${def.title}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Save Directly to Downloads", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = TextDark)
                            Text("ON = Downloads/SalabAccounting • OFF = Share menu", fontSize = 10.5.sp, color = TextMuted)
                        }
                        Switch(checked = saveDirectlyToDownloads, onCheckedChange = { saveDirectlyToDownloads = it })
                    }
                }
                ExportOptionRow(Icons.Default.PictureAsPdf, "Multi-Page PDF (.pdf)", "Auto ${if (filterState.pdfOrientation == "Auto") (if (dataset.headers.size >= 6) "Landscape" else "Portrait") else filterState.pdfOrientation} • Repeating headers • Page X of Y", PdfBadgeRed) {
                    showExportSheet = false
                    NativeExportUtils.generateMultiPageReportPdf(context, firm, dataset, filterState.pdfOrientation, saveDirectlyToDownloads)
                }
                ExportOptionRow(Icons.Default.TableChart, "Excel Workbook (.xlsx)", "Formatted table, bold header, numbers & totals", XlsBadgeGreen) {
                    showExportSheet = false
                    NativeExportUtils.exportXlsxReport(context, firm, dataset, saveDirectlyToDownloads)
                }
                if (def.id in setOf("gstr_1", "gstr1_b2b", "gstr1_b2c", "gstr1_cdnr", "sale_summary_hsn")) {
                    ExportOptionRow(Icons.Default.TableChart, "GSTR-1 CA Bundle (.xlsx — 4 Sheets)", "B2B, B2C, CDNR & HSN sheets for ${dataset.dateRangeLabel}", XlsBadgeGreen) {
                        showExportSheet = false
                        val sheets = buildGstr1ExcelSheets(
                            firm = firm,
                            parties = parties,
                            items = items,
                            txns = txns,
                            boms = boms,
                            banks = banks,
                            productions = productions,
                            cheques = cheques,
                            loans = loans,
                            assets = assets,
                            godowns = godowns,
                            filter = filterState
                        )
                        NativeExportUtils.exportMultiSheetXlsxReport(
                            context = context,
                            firm = firm,
                            sheets = sheets,
                            fileNameTitle = "GSTR1_Bundle",
                            dateRangeLabel = dataset.dateRangeLabel,
                            saveToDownloads = saveDirectlyToDownloads
                        )
                    }
                }
                if (def.id in setOf("gstr_2", "gstr_3b", "gst_rate_report")) {
                    ExportOptionRow(Icons.Default.TableChart, "GSTR-2 CA Bundle (.xlsx — 3 Sheets)", "GSTR-2, GSTR-3B & GST-Rates sheets for ${dataset.dateRangeLabel}", XlsBadgeGreen) {
                        showExportSheet = false
                        val sheets = buildGstr2ExcelSheets(
                            firm = firm,
                            parties = parties,
                            items = items,
                            txns = txns,
                            boms = boms,
                            banks = banks,
                            productions = productions,
                            cheques = cheques,
                            loans = loans,
                            assets = assets,
                            godowns = godowns,
                            filter = filterState
                        )
                        NativeExportUtils.exportMultiSheetXlsxReport(
                            context = context,
                            firm = firm,
                            sheets = sheets,
                            fileNameTitle = "GSTR2_Bundle",
                            dateRangeLabel = dataset.dateRangeLabel,
                            saveToDownloads = saveDirectlyToDownloads
                        )
                    }
                }
                ExportOptionRow(Icons.Default.Description, "Spreadsheet CSV (.csv)", "UTF-8 BOM — Excel / Google Sheets / Tally ready", BrandBlue) {
                    showExportSheet = false
                    NativeExportUtils.exportReportCsv(context, firm, dataset, saveDirectlyToDownloads)
                }
                ExportOptionRow(Icons.Default.Code, "Structured JSON (.json)", "Full KPIs + rows + metadata for CA / software", Color(0xFF475569)) {
                    showExportSheet = false
                    NativeExportUtils.exportReportJson(context, firm, dataset, saveDirectlyToDownloads)
                }
                ExportOptionRow(Icons.Default.Share, "Share Text Summary (WhatsApp / CA)", "Instant KPIs + top rows message", SuccessGreen) {
                    showExportSheet = false
                    NativeExportUtils.shareReportTextSummary(context, firm, dataset)
                }
            }
        }
    }

    if (showFiltersSheet) {
        ModalBottomSheet(onDismissRequest = { showFiltersSheet = false }, containerColor = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Report Filters", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = TextDark)

                if (def.supportsTheme) {
                    Text("Display Theme", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Accounting View", "Detailed View").forEach { th ->
                            FilterChip(
                                selected = filterState.viewTheme == th,
                                onClick = { filterState = filterState.copy(viewTheme = th) },
                                label = { Text(th, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                Text("PDF Page Orientation", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Auto", "Portrait", "Landscape").forEach { ori ->
                        FilterChip(
                            selected = filterState.pdfOrientation == ori,
                            onClick = { filterState = filterState.copy(pdfOrientation = ori) },
                            label = { Text(ori, fontSize = 12.sp) }
                        )
                    }
                }

                if (def.supportsTxnFilter) {
                    Text("Voucher Type", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All", "Sale", "Purchase", "Payment-In", "Payment-Out", "Opening Adj", "Expense", "Sale Return", "Purchase Return", "Delivery Challan").forEach { tf ->
                            FilterChip(
                                selected = filterState.txnTypeFilter == tf,
                                onClick = { filterState = filterState.copy(txnTypeFilter = tf) },
                                label = { Text(tf, fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                if (def.supportsGstFilter) {
                    val dynamicSlabOptions = remember(items, txns, showFiltersSheet) {
                        val allRates = linkedSetOf<Double>()
                        allRates.addAll(AppPrefs.getTaxGstSettings(context).taxSlabs)
                        items.forEach { allRates.add(AccountingEngine.round2(it.gst)) }
                        txns.forEach { t ->
                            AccountingEngine.safeParseBillLines(t.itemsJson).forEach { l -> allRates.add(AccountingEngine.round2(l.gst)) }
                        }
                        listOf("All") + allRates.filter { it in 0.0..100.0 }.sorted().map { AccountingEngine.formatGstPct(it) }
                    }
                    Text("GST Slab Filter", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        dynamicSlabOptions.forEach { sl ->
                            FilterChip(
                                selected = filterState.gstSlabFilter == sl,
                                onClick = { filterState = filterState.copy(gstSlabFilter = sl) },
                                label = { Text(sl, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Save exports directly to Downloads", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextDark)
                    Switch(checked = saveDirectlyToDownloads, onCheckedChange = { saveDirectlyToDownloads = it })
                }

                Button(
                    onClick = { showFiltersSheet = false },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Apply Filters", fontWeight = FontWeight.Bold) }
            }
        }
    }

    if (showPartyPicker) {
        var pQuery by remember { mutableStateOf("") }
        val matches = parties.filter {
            pQuery.isBlank() || it.name.contains(pQuery, true) || it.phone.contains(pQuery, true)
        }.sortedBy { it.name.lowercase() }
        ModalBottomSheet(onDismissRequest = { showPartyPicker = false }, containerColor = Color.White) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().heightIn(max = 480.dp).padding(horizontal = 16.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Select Party", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                OutlinedTextField(
                    value = pQuery,
                    onValueChange = { pQuery = it },
                    placeholder = { Text("Search party name / phone...") },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(matches, key = { it.id }) { p ->
                        Surface(
                            color = if (p.id == filterState.selectedPartyId) BrandBlueLight else BgLight,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                filterState = filterState.copy(selectedPartyId = p.id)
                                showPartyPicker = false
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(p.name.uppercase(), fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(p.phone.ifBlank { p.state }, fontSize = 11.sp, color = TextMuted)
                                }
                                Text(
                                    "₹ %.0f".format(kotlin.math.abs(p.bal)),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (p.bal >= 0) SuccessGreen else WarningOrange
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBankPicker) {
        ModalBottomSheet(onDismissRequest = { showBankPicker = false }, containerColor = Color.White) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select Bank Account", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                banks.forEach { b ->
                    Surface(
                        color = if (b.name.equals(filterState.selectedBankName, true)) BrandBlueLight else BgLight,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            filterState = filterState.copy(selectedBankName = b.name)
                            showBankPicker = false
                        }
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(b.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            Text("₹ %.0f".format(calcBankLiveBalance(b, txns)), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = BrandBlue)
                        }
                    }
                }
            }
        }
    }

    if (showLoanPicker) {
        ModalBottomSheet(onDismissRequest = { showLoanPicker = false }, containerColor = Color.White) {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Select Loan Account", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                Surface(
                    color = if (filterState.selectedLoanId == null) BrandBlueLight else BgLight,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().clickable {
                        filterState = filterState.copy(selectedLoanId = null)
                        showLoanPicker = false
                    }
                ) {
                    Text("All Loans (${loans.size})", fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
                }
                loans.forEach { l ->
                    Surface(
                        color = if (l.id == filterState.selectedLoanId) BrandBlueLight else BgLight,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            filterState = filterState.copy(selectedLoanId = l.id)
                            showLoanPicker = false
                        }
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(l.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Bal: ₹ %.0f".format(l.balance), fontSize = 12.5.sp, color = SaleRed, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppliedFilterChip(label: String, onClick: () -> Unit) {
    Surface(
        color = Color(0xFFF1F5F9),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            color = Color(0xFF475569),
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun ExportPillBtn(label: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = color,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ExportOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        color = SurfaceTonal,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                Text(subtitle, fontSize = 11.sp, color = TextMuted, maxLines = 2)
            }
            Icon(Icons.Default.ChevronRight, null, tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ReportTableCard(dataset: ReportDataset) {
    val colCount = dataset.headers.size.coerceAtLeast(1)
    val useHScroll = colCount >= 5
    val colWidthsDp: List<Dp> = remember(dataset.headers, dataset.colWeights) {
        dataset.headers.indices.map { idx ->
            val w = dataset.colWeights.getOrElse(idx) { 1f }
            if (useHScroll) (w * 78f).coerceIn(66f, 175f).dp else Dp.Unspecified
        }
    }

    Surface(
        color = Color.White,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (!useHScroll) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .background(SurfaceTonal)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    dataset.headers.forEachIndexed { idx, h ->
                        val isNum = idx in dataset.numericCols
                        Text(
                            h,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDark.copy(alpha = 0.78f),
                            textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(dataset.colWeights.getOrElse(idx) { 1f }).padding(end = 4.dp)
                        )
                    }
                }
                HorizontalDivider(color = BorderSubtle)

                if (dataset.rows.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("Selected period me koi record nahi mila.", fontSize = 13.sp, color = TextMuted)
                    }
                } else {
                    dataset.rows.forEachIndexed { rIdx, row ->
                        Row(
                            modifier = Modifier
                                .background(if (rIdx % 2 == 1) SurfaceTonal else Color.White)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            dataset.headers.indices.forEach { cIdx ->
                                val isNum = cIdx in dataset.numericCols
                                val valStr = row.getOrElse(cIdx) { "" }
                                Text(
                                    valStr,
                                    fontSize = 12.sp,
                                    fontWeight = if (cIdx == 1) FontWeight.Medium else FontWeight.Normal,
                                    color = if (valStr.startsWith("-")) SaleRed else TextDark,
                                    textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(dataset.colWeights.getOrElse(cIdx) { 1f }).padding(end = 4.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.55f))
                    }
                }

                if (dataset.totalsRow.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dataset.headers.indices.forEach { cIdx ->
                            val isNum = cIdx in dataset.numericCols
                            val valStr = dataset.totalsRow.getOrElse(cIdx) { "" }
                            Text(
                                valStr,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(dataset.colWeights.getOrElse(cIdx) { 1f }).padding(end = 4.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // Wide table (5+ cols): pin Column 0 (sticky) while Columns 1..N scroll smoothly with fixed aligned row heights
            val hScrollState = rememberScrollState()
            val hdrH = 42.dp
            val rowH = 44.dp
            val totH = 42.dp
            val pinW = colWidthsDp[0].coerceIn(82.dp, 148.dp)
            if (dataset.rows.isEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .background(SurfaceTonal)
                            .horizontalScroll(hScrollState)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dataset.headers.forEachIndexed { idx, h ->
                            val isNum = idx in dataset.numericCols
                            Text(
                                h,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextDark.copy(alpha = 0.78f),
                                textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(colWidthsDp[idx]).padding(end = 6.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = BorderSubtle)
                    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("Selected period me koi record nahi mila.", fontSize = 13.sp, color = TextMuted)
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth()) {
                    // Sticky Column 0
                    Column(modifier = Modifier.width(pinW).background(Color.White)) {
                        val isNum0 = 0 in dataset.numericCols
                        Box(
                            modifier = Modifier.fillMaxWidth().height(hdrH).background(SurfaceTonal).padding(horizontal = 8.dp),
                            contentAlignment = if (isNum0) Alignment.CenterEnd else Alignment.CenterStart
                        ) {
                            Text(
                                dataset.headers[0],
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextDark.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        HorizontalDivider(color = BorderSubtle)
                        dataset.rows.forEachIndexed { rIdx, row ->
                            val valStr = row.getOrElse(0) { "" }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowH)
                                    .background(if (rIdx % 2 == 1) SurfaceTonal else Color.White)
                                    .padding(horizontal = 8.dp),
                                contentAlignment = if (isNum0) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                Text(
                                    valStr,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (valStr.startsWith("-")) SaleRed else TextDark,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.55f))
                        }
                        if (dataset.totalsRow.isNotEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(totH).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp),
                                contentAlignment = if (isNum0) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                Text(
                                    dataset.totalsRow.getOrElse(0) { "" },
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    // Subtle vertical hairline divider separating pinned column from scrollable columns
                    Box(modifier = Modifier.width(1.dp).background(BorderSubtle))
                    // Scrollable Columns 1..N
                    Column(modifier = Modifier.weight(1f).horizontalScroll(hScrollState)) {
                        Row(
                            modifier = Modifier.height(hdrH).background(SurfaceTonal).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (idx in 1 until dataset.headers.size) {
                                val isNum = idx in dataset.numericCols
                                Text(
                                    dataset.headers[idx],
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextDark.copy(alpha = 0.78f),
                                    textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(colWidthsDp[idx]).padding(end = 6.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = BorderSubtle)
                        dataset.rows.forEachIndexed { rIdx, row ->
                            Row(
                                modifier = Modifier
                                    .height(rowH)
                                    .background(if (rIdx % 2 == 1) SurfaceTonal else Color.White)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (cIdx in 1 until dataset.headers.size) {
                                    val isNum = cIdx in dataset.numericCols
                                    val valStr = row.getOrElse(cIdx) { "" }
                                    Text(
                                        valStr,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (cIdx == 1) FontWeight.Medium else FontWeight.Normal,
                                        color = if (valStr.startsWith("-")) SaleRed else TextDark,
                                        textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(colWidthsDp[cIdx]).padding(end = 6.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.55f))
                        }
                        if (dataset.totalsRow.isNotEmpty()) {
                            Row(
                                modifier = Modifier.height(totH).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (cIdx in 1 until dataset.headers.size) {
                                    val isNum = cIdx in dataset.numericCols
                                    val valStr = dataset.totalsRow.getOrElse(cIdx) { "" }
                                    Text(
                                        valStr,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(colWidthsDp[cIdx]).padding(end = 6.dp)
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

@Composable
private fun StatementIllustration() {
    Canvas(modifier = Modifier.size(120.dp)) {
        val w = size.width
        val h = size.height
        // Back tilted sheet
        rotate(degrees = -12f, pivot = Offset(w * 0.42f, h * 0.5f)) {
            drawRoundRect(
                color = Color(0xFFD6E9FA),
                topLeft = Offset(w * 0.14f, h * 0.12f),
                size = Size(w * 0.52f, h * 0.72f),
                cornerRadius = CornerRadius(8f, 8f)
            )
            repeat(4) { i ->
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.2f, h * (0.24f + i * 0.11f)),
                    size = Size(w * 0.36f, 6f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            }
        }
        // Front tilted sheet
        rotate(degrees = 10f, pivot = Offset(w * 0.6f, h * 0.52f)) {
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.34f, h * 0.12f),
                size = Size(w * 0.54f, h * 0.74f),
                cornerRadius = CornerRadius(8f, 8f)
            )
            repeat(5) { i ->
                drawRoundRect(
                    color = Color(0xFFBBDCFA),
                    topLeft = Offset(w * 0.42f, h * (0.26f + i * 0.1f)),
                    size = Size(w * 0.24f, 6f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
                drawRoundRect(
                    color = Color(0xFF90CAF9),
                    topLeft = Offset(w * 0.72f, h * (0.26f + i * 0.1f)),
                    size = Size(w * 0.08f, 6f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            }
            drawRoundRect(
                color = Color(0xFF1976D2),
                topLeft = Offset(w * 0.62f, h * 0.74f),
                size = Size(w * 0.18f, 7f),
                cornerRadius = CornerRadius(3.5f, 3.5f)
            )
        }
    }
}

// Keep shared cards available for Phase12CashBankDrawer (BusinessDashboardSheet & VerifyDataDialog)
@Composable
fun ReportCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val primaryTone = MaterialTheme.colorScheme.primary
    Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, letterSpacing = (-0.1).sp, color = primaryTone)
            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f), thickness = 0.7.dp)
            content()
        }
    }
}

@Composable
fun ReportRow(label: String, value: String, valueColor: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1, softWrap = false)
    }
}
