package com.salab.accounting.features.projects

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.ProjectEntryEntity
import com.salab.accounting.data.ProjectSiteEntity
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.showAndroidDatePicker
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ProjectAndRentalPrefs {
    private const val PREF_NAME = "salab_projects_rental_prefs"
    private const val KEY_PROJECT_PNL = "project_pnl_enabled"
    private const val KEY_RENTAL_LEDGER = "rental_ledger_enabled"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isProjectPnlEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PROJECT_PNL, false)

    fun setProjectPnlEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PROJECT_PNL, enabled).apply()
    }

    fun isRentalLedgerEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RENTAL_LEDGER, false)

    fun setRentalLedgerEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_RENTAL_LEDGER, enabled).apply()
    }
}

internal fun shareModuleFile(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
    return try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
        true
    } catch (e: Exception) {
        Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_LONG).show()
        false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectPnlSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    projects: List<ProjectSiteEntity>,
    entries: List<ProjectEntryEntity>,
    hideProfit: Boolean = false,
    hidePurchaseCost: Boolean = false,
    lockDelete: Boolean = false,
    onSaveProject: suspend (ProjectSiteEntity) -> Unit,
    onDeleteProject: suspend (ProjectSiteEntity) -> Unit,
    onSaveEntry: suspend (ProjectEntryEntity) -> Unit,
    onDeleteEntry: suspend (ProjectEntryEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var selectedProjectId by remember { mutableStateOf<Long?>(null) }
    var statusFilter by remember { mutableStateOf("All") }
    var showProjectDialog by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectSiteEntity?>(null) }
    var showEntryDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<ProjectEntryEntity?>(null) }
    var entryDefaultProjectId by remember { mutableStateOf(0L) }

    val projInputs = remember(projects) {
        projects.map { ProjectSiteInput(it.id, it.name, it.clientName, it.location, it.budget, it.contractValue, it.startDate, it.endDate, it.status) }
    }
    val entryInputs = remember(entries) {
        entries.map { ProjectEntryInput(it.id, it.projectId, it.entryType, it.title, it.partyName, it.amount, it.entryDate, it.payMode, it.refNo) }
    }
    val pnlMap = remember(projInputs, entryInputs) {
        projInputs.associate { it.id to ProjectPnlCalculator.computeProjectPnl(it, entryInputs) }
    }
    val allSummaries = remember(pnlMap) { pnlMap.values.toList() }
    val portfolio = remember(allSummaries) { ProjectPnlCalculator.summarizePortfolio(allSummaries) }

    val activeProject = selectedProjectId?.let { id -> projects.find { it.id == id } }
    val filteredProjects = remember(projects, statusFilter) {
        projects.filter { statusFilter == "All" || it.status.equals(statusFilter, true) }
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
                        IconButton(onClick = {
                            if (activeProject != null) selectedProjectId = null else onBack()
                        }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        Column {
                            Text(
                                activeProject?.name ?: "Project / Site / Vehicle P&L",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.5.sp,
                                color = TextDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                activeProject?.let { "${it.status}${if (it.clientName.isNotBlank()) " • ${it.clientName}" else ""}" }
                                    ?: "Site & vehicle-wise income, cost & margin",
                                fontSize = 11.sp,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (activeProject != null) {
                            IconButton(onClick = {
                                editingProject = activeProject
                                showProjectDialog = true
                            }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Project", tint = primaryTone)
                            }
                        } else if (allSummaries.isNotEmpty()) {
                            IconButton(onClick = {
                                val csv = ProjectPnlCalculator.buildProjectPnlCsv(allSummaries)
                                val dir = File(context.cacheDir, "project_exports").apply { if (!exists()) mkdirs() }
                                val f = File(dir, "Salab_Project_PnL.csv")
                                f.writeText("\uFEFF$csv", Charsets.UTF_8)
                                shareModuleFile(context, f, "text/csv", "Share Project P&L CSV")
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
                onClick = {
                    if (activeProject != null) {
                        editingEntry = null
                        entryDefaultProjectId = activeProject.id
                        showEntryDialog = true
                    } else {
                        editingProject = null
                        showProjectDialog = true
                    }
                },
                containerColor = primaryTone,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = if (activeProject != null) "Add Entry" else "New Project")
            }
        }
    ) { padding ->
        if (activeProject != null) {
            val pSum = pnlMap[activeProject.id]
            val pEntries = entries.filter { it.projectId == activeProject.id }
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (pSum != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProjectStatCard("Income", "$curSym ${"%.0f".format(Locale.US, pSum.totalIncome)}", "${pSum.entryCount} entries", SuccessGreen, SuccessLight, Modifier.weight(1f))
                            ProjectStatCard("Total Cost", if (hidePurchaseCost) "•••" else "$curSym ${"%.0f".format(Locale.US, pSum.totalCost)}", if (pSum.isOverBudget) "Over budget!" else "Mat/Lab/Exp", if (pSum.isOverBudget) SaleRed else WarningOrange, if (pSum.isOverBudget) SaleRedLight else WarningLight, Modifier.weight(1f))
                            ProjectStatCard(
                                if (pSum.netProfit >= 0.0) "Profit" else "Loss",
                                if (hideProfit) "•••" else "$curSym ${"%.0f".format(Locale.US, pSum.netProfit)}",
                                if (hideProfit) "" else "${"%.1f".format(Locale.US, pSum.marginPct)}%",
                                if (pSum.netProfit >= 0.0) SuccessGreen else SaleRed,
                                if (pSum.netProfit >= 0.0) SuccessLight else SaleRedLight,
                                Modifier.weight(1f)
                            )
                        }
                        if (!hidePurchaseCost) {
                            Text(
                                "Material: $curSym ${"%.0f".format(Locale.US, pSum.materialCost)}  •  Labour: $curSym ${"%.0f".format(Locale.US, pSum.labourCost)}  •  Expense: $curSym ${"%.0f".format(Locale.US, pSum.otherExpense)}",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        }
                        if (pSum.budget > 0.0) {
                            val progress = (pSum.budgetUsedPct / 100.0).toFloat().coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                color = if (pSum.isOverBudget) SaleRed else primaryTone,
                                trackColor = SurfaceTonal,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                "Budget: $curSym ${"%.0f".format(Locale.US, pSum.budget)} • Used ${"%.1f".format(Locale.US, pSum.budgetUsedPct)}%${if (pSum.contractValue > 0.0) " • Contract Bal: $curSym ${"%.0f".format(Locale.US, pSum.contractBalance)}" else ""}",
                                fontSize = 10.5.sp,
                                color = if (pSum.isOverBudget) SaleRed else TextMuted,
                                fontWeight = if (pSum.isOverBudget) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                }

                if (pEntries.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("Abhi is project me koi entry nahi hai. + dabakar Income, Material, Labour ya Expense add karein.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(pEntries, key = { it.id }) { e ->
                            val isInc = e.entryType.equals("Income", true)
                            val (bg, fg) = when (e.entryType) {
                                "Income" -> SuccessLight to SuccessGreen
                                "Material" -> primarySoft to primaryTone
                                "Labour" -> WarningLight to WarningOrange
                                else -> SaleRedLight to SaleRed
                            }
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(13.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    editingEntry = e
                                    entryDefaultProjectId = e.projectId
                                    showEntryDialog = true
                                }
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(e.title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${ProjectRentalDateMath.formatDisplaySlash(e.entryDate)}${if (e.partyName.isNotBlank()) " • ${e.partyName}" else ""} • ${e.payMode}",
                                            fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            if (!isInc && hidePurchaseCost) "•••" else "${if (isInc) "+" else "-"}$curSym ${"%.0f".format(Locale.US, e.amount)}",
                                            fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = fg
                                        )
                                        Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                                            Text(e.entryType, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = fg, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Portfolio view
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProjectStatCard("Active", "${portfolio.activeCount}", "${projects.size} total", primaryTone, primarySoft, Modifier.weight(1f))
                        ProjectStatCard("Income", "$curSym ${"%.0f".format(Locale.US, portfolio.totalIncome)}", "Billed", SuccessGreen, SuccessLight, Modifier.weight(1f))
                        ProjectStatCard(
                            "Net P&L",
                            if (hideProfit) "•••" else "$curSym ${"%.0f".format(Locale.US, portfolio.totalNetProfit)}",
                            if (hideProfit) "" else "${"%.1f".format(Locale.US, portfolio.overallMarginPct)}%",
                            if (portfolio.totalNetProfit >= 0.0) SuccessGreen else SaleRed,
                            if (portfolio.totalNetProfit >= 0.0) SuccessLight else SaleRedLight,
                            Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (listOf("All") + ProjectPnlCalculator.PROJECT_STATUSES).forEach { st ->
                            FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st, fontSize = 11.5.sp) })
                        }
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

                if (filteredProjects.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("Abhi koi project / site / vehicle add nahi hai. + button dabakar pehla project banayein.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredProjects, key = { it.id }) { proj ->
                            val s = pnlMap[proj.id]
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(if (s?.isOverBudget == true) 1.dp else 0.8.dp, if (s?.isOverBudget == true) SaleRed.copy(alpha = 0.4f) else BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable { selectedProjectId = proj.id }
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(proj.name, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                listOfNotNull(proj.clientName.takeIf { it.isNotBlank() }, proj.location.takeIf { it.isNotBlank() }).joinToString(" • ").ifBlank { proj.status },
                                                fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Surface(
                                            color = when (proj.status) {
                                                "Completed" -> SuccessLight
                                                "On Hold" -> WarningLight
                                                else -> primarySoft
                                            },
                                            shape = RoundedCornerShape(7.dp)
                                        ) {
                                            Text(
                                                proj.status,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = when (proj.status) {
                                                    "Completed" -> SuccessGreen
                                                    "On Hold" -> WarningOrange
                                                    else -> primaryTone
                                                },
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    if (s != null) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("In: $curSym ${"%.0f".format(Locale.US, s.totalIncome)}  •  Cost: ${if (hidePurchaseCost) "•••" else "$curSym ${"%.0f".format(Locale.US, s.totalCost)}"}", fontSize = 11.5.sp, color = TextMuted)
                                            Text(
                                                if (hideProfit) "•••" else "${if (s.netProfit >= 0.0) "+" else ""}$curSym ${"%.0f".format(Locale.US, s.netProfit)} (${"%.1f".format(Locale.US, s.marginPct)}%)",
                                                fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = if (s.netProfit >= 0.0) SuccessGreen else SaleRed
                                            )
                                        }
                                        if (s.budget > 0.0) {
                                            LinearProgressIndicator(
                                                progress = { (s.budgetUsedPct / 100.0).toFloat().coerceIn(0f, 1f) },
                                                color = if (s.isOverBudget) SaleRed else primaryTone,
                                                trackColor = SurfaceTonal,
                                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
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

    if (showProjectDialog) {
        ProjectEditorDialog(
            firmId = firm.id,
            parties = parties,
            existing = editingProject,
            todayIso = today,
            canDelete = !lockDelete && editingProject != null,
            onSave = { entity ->
                showProjectDialog = false
                editingProject = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveProject(entity) }
                    Toast.makeText(context, "Project saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                val hasLockedEntry = entries.any {
                    it.projectId == entity.id && it.entryDate.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, it.entryDate)
                }
                if (hasLockedEntry || (entity.startDate.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, entity.startDate))) {
                    Toast.makeText(context, "Project / entries locked date (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) me hain. Delete blocked.", Toast.LENGTH_LONG).show()
                    return@ProjectEditorDialog
                }
                showProjectDialog = false
                editingProject = null
                if (selectedProjectId == entity.id) selectedProjectId = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteProject(entity) }
                    Toast.makeText(context, "Project deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showProjectDialog = false; editingProject = null }
        )
    }

    if (showEntryDialog) {
        ProjectEntryDialog(
            firmId = firm.id,
            projectId = entryDefaultProjectId,
            parties = parties,
            existing = editingEntry,
            todayIso = today,
            canDelete = !lockDelete && editingEntry != null,
            onSave = { entity ->
                val prevDt = editingEntry?.entryDate.orEmpty()
                if ((entity.entryDate.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, entity.entryDate)) ||
                    (prevDt.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, prevDt))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@ProjectEntryDialog
                }
                showEntryDialog = false
                editingEntry = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveEntry(entity) }
                    Toast.makeText(context, "Entry saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                if (entity.entryDate.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, entity.entryDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Delete blocked.", Toast.LENGTH_LONG).show()
                    return@ProjectEntryDialog
                }
                showEntryDialog = false
                editingEntry = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteEntry(entity) }
                    Toast.makeText(context, "Entry deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showEntryDialog = false; editingEntry = null }
        )
    }
}

@Composable
private fun ProjectEditorDialog(
    firmId: Long,
    parties: List<PartyEntity>,
    existing: ProjectSiteEntity?,
    todayIso: String,
    canDelete: Boolean,
    onSave: (ProjectSiteEntity) -> Unit,
    onDelete: (ProjectSiteEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var clientName by remember(existing?.id) { mutableStateOf(existing?.clientName ?: "") }
    var location by remember(existing?.id) { mutableStateOf(existing?.location ?: "") }
    var budgetText by remember(existing?.id) { mutableStateOf(existing?.budget?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var contractText by remember(existing?.id) { mutableStateOf(existing?.contractValue?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var startDate by remember(existing?.id) { mutableStateOf(existing?.startDate ?: todayIso) }
    var status by remember(existing?.id) { mutableStateOf(existing?.status ?: "Active") }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text(if (existing == null) "New Project / Site / Vehicle" else "Edit Project", fontWeight = FontWeight.Bold, color = TextDark, fontSize = 15.5.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it; err = "" }, label = { Text("Name (e.g. Agra Site A / UP80AB1234) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = clientName, onValueChange = { clientName = it }, label = { Text("Client / Owner") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location / Route") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = budgetText, onValueChange = { budgetText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Cost Budget (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = contractText, onValueChange = { contractText = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Contract Val (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = startDate,
                    onValueChange = { startDate = it },
                    label = { Text("Start Date") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showAndroidDatePicker(context, startDate.ifBlank { todayIso }) { startDate = it } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProjectPnlCalculator.PROJECT_STATUSES.forEach { st ->
                        FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st, fontSize = 11.sp) })
                    }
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
                    if (name.trim().isEmpty()) {
                        err = "Project / Site / Vehicle ka naam zaroori hai."
                        return@Button
                    }
                    onSave(
                        ProjectSiteEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            name = name.trim(),
                            clientName = clientName.trim(),
                            location = location.trim(),
                            budget = (budgetText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            contractValue = (contractText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            startDate = startDate.trim().ifBlank { todayIso },
                            endDate = existing?.endDate ?: "",
                            status = status,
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
private fun ProjectEntryDialog(
    firmId: Long,
    projectId: Long,
    parties: List<PartyEntity>,
    existing: ProjectEntryEntity?,
    todayIso: String,
    canDelete: Boolean,
    onSave: (ProjectEntryEntity) -> Unit,
    onDelete: (ProjectEntryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var entryType by remember(existing?.id) { mutableStateOf(existing?.entryType ?: "Expense") }
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var partyName by remember(existing?.id) { mutableStateOf(existing?.partyName ?: "") }
    var amountText by remember(existing?.id) { mutableStateOf(existing?.amount?.takeIf { it > 0.0 }?.let { fmtItemNum(it) } ?: "") }
    var entryDate by remember(existing?.id) { mutableStateOf(existing?.entryDate ?: todayIso) }
    var payMode by remember(existing?.id) { mutableStateOf(existing?.payMode ?: "Cash") }
    var refNo by remember(existing?.id) { mutableStateOf(existing?.refNo ?: "") }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text(if (existing == null) "Add Project Entry" else "Edit Entry", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProjectPnlCalculator.ENTRY_TYPES.forEach { t ->
                        FilterChip(selected = entryType == t, onClick = { entryType = t }, label = { Text(t, fontSize = 11.sp) })
                    }
                }
                OutlinedTextField(value = title, onValueChange = { title = it; err = "" }, label = { Text("Description (e.g. Diesel / Cement / Advance) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = amountText, onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' }; err = "" }, label = { Text("Amount (₹) *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = entryDate,
                        onValueChange = { entryDate = it },
                        label = { Text("Date") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, entryDate.ifBlank { todayIso }) { entryDate = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(value = partyName, onValueChange = { partyName = it }, label = { Text("Vendor / Labour / Client") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Cash", "Bank / UPI", "Credit").forEach { pm ->
                        FilterChip(selected = payMode == pm, onClick = { payMode = pm }, label = { Text(pm, fontSize = 11.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = refNo, onValueChange = { refNo = it }, label = { Text("Ref / Bill No.") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true, modifier = Modifier.weight(1f))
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
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (title.trim().isEmpty() || amt <= 0.0) {
                        err = "Description aur Amount (>0) zaroori hain."
                        return@Button
                    }
                    onSave(
                        ProjectEntryEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            projectId = existing?.projectId ?: projectId,
                            entryType = entryType,
                            title = title.trim(),
                            partyName = partyName.trim(),
                            amount = amt,
                            entryDate = entryDate.trim().ifBlank { todayIso },
                            payMode = payMode,
                            refNo = refNo.trim(),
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
internal fun ProjectStatCard(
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
            Text(mainValue, fontSize = 13.sp, color = TextDark, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subValue.isNotBlank()) Text(subValue, fontSize = 10.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
