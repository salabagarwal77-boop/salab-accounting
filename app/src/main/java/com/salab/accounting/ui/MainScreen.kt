package com.salab.accounting.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(db: AppDatabase) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = db.dao()

    var savedPin by remember { mutableStateOf(AppPrefs.getPin(context)) }
    var isUnlocked by remember { mutableStateOf(savedPin.isBlank()) }
    var showPinDialog by remember { mutableStateOf(false) }
    var dismissBackupBanner by remember { mutableStateOf(false) }

    if (!isUnlocked && savedPin.isNotBlank()) {
        PinLockScreen(expectedPin = savedPin, onUnlocked = { isUnlocked = true })
        return
    }

    val firms by dao.observeFirms().collectAsState(initial = emptyList())
    var activeFirmId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(firms) {
        if (activeFirmId == null && firms.isNotEmpty()) {
            activeFirmId = firms.first().id
        }
    }

    val activeFirm = firms.find { it.id == activeFirmId }
    val parties by (activeFirmId?.let { dao.observeParties(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val items by (activeFirmId?.let { dao.observeItems(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val txns by (activeFirmId?.let { dao.observeTxns(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val boms by (activeFirmId?.let { dao.observeBoms(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val productions by (activeFirmId?.let { dao.observeProductions(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val banks by (activeFirmId?.let { dao.observeBanks(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val cheques by (activeFirmId?.let { dao.observeCheques(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val loans by (activeFirmId?.let { dao.observeLoans(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val assets by (activeFirmId?.let { dao.observeAssets(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())
    val godowns by (activeFirmId?.let { dao.observeGodowns(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
        .collectAsState(initial = emptyList())

    var selectedTab by remember { mutableStateOf("parties") }
    var searchQuery by remember { mutableStateOf("") }
    var partyFilter by remember { mutableStateOf("all") } // all, recv, pay
    var txnTypeFilter by remember { mutableStateOf("All") }
    var txnDateFilter by remember { mutableStateOf("All") } // All, Today, Month
    var sortByAZ by remember { mutableStateOf(true) }

    var showAddFirmDialog by remember { mutableStateOf(false) }
    var showPartyDialog by remember { mutableStateOf(false) }
    var editingParty by remember { mutableStateOf<PartyEntity?>(null) }
    var viewingParty by remember { mutableStateOf<PartyEntity?>(null) }

    var showItemDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ItemEntity?>(null) }
    var adjustingItem by remember { mutableStateOf<ItemEntity?>(null) }

    var paymentDialogType by remember { mutableStateOf<String?>(null) }
    var invoiceSheetType by remember { mutableStateOf<String?>(null) }
    var showManufacturing by remember { mutableStateOf(false) }
    var showReports by remember { mutableStateOf(false) }
    var showRateCardEditor by remember { mutableStateOf(false) }
    var showBankingDesk by remember { mutableStateOf(false) }
    var showFirmSettings by remember { mutableStateOf(false) }
    var editingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var showDeskCrud by remember { mutableStateOf(false) }
    var matrixItem by remember { mutableStateOf<ItemEntity?>(null) }
    var justSavedTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var editingInvoiceTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var historyItem by remember { mutableStateOf<ItemEntity?>(null) }
    var showQuickAddSheet by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val sum = withContext(Dispatchers.IO) {
                        val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        JsonBackupImporter.importJson(json, dao)
                    }
                    if (sum.firstFirmId != null) activeFirmId = sum.firstFirmId
                    Toast.makeText(
                        context,
                        "Imported: ${sum.firms} Firm, ${sum.parties} Parties, ${sum.items} Items, ${sum.txns} Bills!",
                        Toast.LENGTH_LONG
                    ).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Import error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // If viewing Party Details full screen
    viewingParty?.let { p ->
        val latestParty = parties.find { it.id == p.id } ?: p
        PartyDetailsSheet(
            firm = activeFirm,
            party = latestParty,
            partyTxns = txns.filter { it.partyId == latestParty.id },
            onBack = { viewingParty = null },
            onEdit = {
                editingParty = latestParty
                showPartyDialog = true
            },
            onDelete = {
                scope.launch(Dispatchers.IO) { dao.deleteParty(latestParty) }
                viewingParty = null
            }
        )
    }

    if (invoiceSheetType != null && activeFirm != null) {
        val nextNo = (txns.count { it.type == invoiceSheetType } + 1).toString()
        InvoiceEntrySheet(
            firm = activeFirm,
            type = invoiceSheetType!!,
            nextNo = nextNo,
            parties = parties,
            items = items,
            txns = txns,
            editingTxn = editingInvoiceTxn,
            onBack = { invoiceSheetType = null; editingInvoiceTxn = null },
            onQuickAddParty = { newP ->
                scope.launch(Dispatchers.IO) { dao.insertParty(newP) }
                Toast.makeText(context, "Party Added: ${newP.name}", Toast.LENGTH_SHORT).show()
            },
            onSave = { txn, partyUpd, itemUpds ->
                scope.launch(Dispatchers.IO) {
                    dao.insertTxn(txn)
                    if (partyUpd != null) dao.insertParty(partyUpd)
                    if (itemUpds.isNotEmpty()) dao.insertItems(itemUpds)
                }
                invoiceSheetType = null
                editingInvoiceTxn = null
                selectedTab = "txns"
                justSavedTxn = txn
                Toast.makeText(context, "${txn.type} Bill #${txn.no} Saved!", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showManufacturing && activeFirmId != null) {
        ManufacturingSheet(
            firmId = activeFirmId!!,
            items = items,
            boms = boms,
            productions = productions,
            onBack = { showManufacturing = false },
            onSaveBom = { bom -> scope.launch(Dispatchers.IO) { dao.insertBom(bom) } },
            onDeleteBom = { bom -> scope.launch(Dispatchers.IO) { dao.deleteBom(bom) } },
            onProduce = { prod, updItems ->
                scope.launch(Dispatchers.IO) {
                    dao.insertProduction(prod)
                    if (updItems.isNotEmpty()) dao.insertItems(updItems)
                }
                Toast.makeText(context, "Produced ${prod.qtyProduced} ${prod.fgName}!", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showReports && activeFirm != null) {
        ReportsAndExportsSheet(
            firm = activeFirm,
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
            onBack = { showReports = false }
        )
    }

    editingTxn?.let { t ->
        if (activeFirm != null) {
            val pShip = parties.find { it.id == t.partyId }?.shipAddr ?: ""
            TransactionDetailEditSheet(
                firm = activeFirm,
                txn = t,
                dao = dao,
                partyShipAddr = pShip,
                onEditFullItems = {
                    editingInvoiceTxn = t
                    invoiceSheetType = t.type
                    editingTxn = null
                },
                onBack = { editingTxn = null }
            )
        }
    }
    if (showRateCardEditor && activeFirm != null) {
        RateCardEditorSheet(
            firm = activeFirm,
            items = items,
            onBack = { showRateCardEditor = false },
            onSaveItem = { upd -> scope.launch(Dispatchers.IO) { dao.insertItem(upd) } }
        )
    }
    if (showDeskCrud && activeFirmId != null) {
        DeskCrudManagerSheet(
            firmId = activeFirmId!!,
            banks = banks,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            items = items,
            dao = dao,
            onBack = { showDeskCrud = false }
        )
    }
    if (showBankingDesk && activeFirmId != null) {
        BankingCashDeskSheet(
            firmId = activeFirmId!!,
            banks = banks,
            txns = txns,
            parties = parties,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            dao = dao,
            onBack = { showBankingDesk = false }
        )
    }

    if (viewingParty == null && invoiceSheetType == null && !showManufacturing && !showReports && !showRateCardEditor && !showBankingDesk && !showDeskCrud && editingTxn == null) {
        val totGet = parties.filter { it.bal > 0 }.sumOf { it.bal }
        val totGive = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
        val curMonth = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
        val todayDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val monthSale = txns.filter { it.type == "Sale" && it.date.startsWith(curMonth) }.sumOf { it.total }
        val todaySale = txns.filter { it.type == "Sale" && it.date == todayDateStr }.sumOf { it.total }
        val allSale = txns.filter { it.type == "Sale" }.sumOf { it.total }
        val pendingRecvCount = parties.count { it.bal > 0 }
        val topItemName = remember(txns) {
            val counts = mutableMapOf<String, Double>()
            txns.filter { it.type == "Sale" }.forEach { t ->
                try {
                    val tType = object : TypeToken<List<BillLine>>() {}.type
                    val ls: List<BillLine> = Gson().fromJson(t.itemsJson, tType) ?: emptyList()
                    ls.forEach { l -> counts[l.name] = (counts[l.name] ?: 0.0) + l.qty }
                } catch (_: Exception) {}
            }
            counts.maxByOrNull { it.value }?.key?.take(14) ?: "-"
        }

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(modifier = Modifier.width(290.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp)
                    ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BrandBlue)
                            .padding(20.dp)
                    ) {
                        Column {
                            Text(
                                text = activeFirm?.name ?: "No Firm Added",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeFirm?.gstin?.ifBlank { activeFirm.state } ?: "Tap below to add or import",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    NavigationDrawerItem(
                        label = { Text("Add New Firm") },
                        icon = { Icon(Icons.Default.Business, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            showAddFirmDialog = true
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Add Purchase Bill") },
                        icon = { Icon(Icons.Default.ShoppingCart, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (activeFirmId != null) invoiceSheetType = "Purchase"
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Payment-Out") },
                        icon = { Icon(Icons.Default.ArrowUpward, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (activeFirmId != null) paymentDialogType = "Payment-Out"
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Add Expense") },
                        icon = { Icon(Icons.Default.ReceiptLong, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (activeFirmId != null) paymentDialogType = "Expense"
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Manufacturing & BOM") },
                        icon = { Icon(Icons.Default.PrecisionManufacturing, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (activeFirmId != null) showManufacturing = true
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Sale Return") },
                        icon = { Icon(Icons.Default.AssignmentReturn, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirmId != null) invoiceSheetType = "Sale Return" }
                    )
                    NavigationDrawerItem(
                        label = { Text("Purchase Return") },
                        icon = { Icon(Icons.Default.Undo, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirmId != null) invoiceSheetType = "Purchase Return" }
                    )
                    NavigationDrawerItem(
                        label = { Text("Quotation / Challan") },
                        icon = { Icon(Icons.Default.Description, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirmId != null) invoiceSheetType = "Delivery Challan" }
                    )
                    NavigationDrawerItem(
                        label = { Text("Rate Card Editor") },
                        icon = { Icon(Icons.Default.PriceChange, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirm != null) showRateCardEditor = true }
                    )
                    NavigationDrawerItem(
                        label = { Text("Bank, Cash & Desk") },
                        icon = { Icon(Icons.Default.AccountBalance, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirmId != null) showBankingDesk = true }
                    )
                    NavigationDrawerItem(
                        label = { Text("Cheques / Loans / Godowns") },
                        icon = { Icon(Icons.Default.Warehouse, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirmId != null) showDeskCrud = true }
                    )
                    NavigationDrawerItem(
                        label = { Text("App Lock (PIN)") },
                        icon = { Icon(Icons.Default.Lock, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; showPinDialog = true }
                    )
                    NavigationDrawerItem(
                        label = { Text("Firm Settings") },
                        icon = { Icon(Icons.Default.Settings, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = { scope.launch { drawerState.close() }; if (activeFirm != null) showFirmSettings = true }
                    )
                    NavigationDrawerItem(
                        label = { Text("Reports, PDF & Backup") },
                        icon = { Icon(Icons.Default.Assessment, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (activeFirm != null) showReports = true
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Import JSON Backup") },
                        icon = { Icon(Icons.Default.CloudDownload, null) },
                        selected = false,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                        onClick = {
                            scope.launch { drawerState.close() }
                            backupPicker.launch("*/*")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        "FIRMS (${firms.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    firms.forEach { f ->
                        NavigationDrawerItem(
                            label = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            selected = f.id == activeFirmId,
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).height(46.dp),
                            onClick = {
                                activeFirmId = f.id
                                scope.launch { drawerState.close() }
                            }
                        )
                    }
                    }
                }
            }
        ) {
            Scaffold(
                containerColor = BgLight,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.White,
                            titleContentColor = TextDark
                        ),
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, contentDescription = "Menu")
                            }
                        },
                        title = {
                            Column(modifier = Modifier.clickable { showAddFirmDialog = true }) {
                                Text(
                                    text = activeFirm?.name ?: "ADD YOUR FIRM",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeFirm?.gstin?.ifBlank { activeFirm.state } ?: "Salab Accounting: GST & BOM",
                                    fontSize = 11.sp,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { backupPicker.launch("*/*") }) {
                                Icon(Icons.Default.UploadFile, contentDescription = "Import Backup", tint = BrandBlue)
                            }
                        }
                    )
                },
                bottomBar = {
                    Surface(color = Color.White, shadowElevation = 8.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { if (activeFirmId != null) paymentDialogType = "Payment-In" else showAddFirmDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                shape = RoundedCornerShape(24.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Take Payment", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(BrandBlue)
                                    .clickable {
                                        if (activeFirmId == null) {
                                            showAddFirmDialog = true
                                        } else {
                                            showQuickAddSheet = true
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Quick Add Menu", tint = Color.White, modifier = Modifier.size(26.dp))
                            }
                            Button(
                                onClick = { if (activeFirmId != null) invoiceSheetType = "Sale" else showAddFirmDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                                shape = RoundedCornerShape(24.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Add Sale", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            ) { padding ->
                Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                    // Compact Tabs + Search pinned so switching/typing never loses focus
                    if (activeFirm != null) {
                        Surface(color = Color.White, shadowElevation = 1.dp) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TabPill("Parties", selectedTab == "parties", Modifier.weight(1f)) { selectedTab = "parties" }
                                    TabPill("Transactions", selectedTab == "txns", Modifier.weight(1f)) { selectedTab = "txns" }
                                    TabPill("Items", selectedTab == "items", Modifier.weight(1f)) { selectedTab = "items" }
                                }
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("Search ${selectedTab}...", maxLines = 1) },
                                    leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Main scrollable screen (Summary Cards + Banner + Analytics + Filters + List all slide smoothly up/down)
                    if (activeFirm == null) {
                        Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Abhi koi firm add nahi hai", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Spacer(Modifier.height(10.dp))
                                Button(onClick = { showAddFirmDialog = true }) {
                                    Text("+ Add Your Firm")
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = { backupPicker.launch("*/*") }) {
                                    Text("Import Existing JSON Backup")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    SummaryCard(
                                        title = "You'll Get",
                                        value = "₹ %.0f".format(totGet),
                                        sub = "You'll Give: ₹ %.0f".format(totGive),
                                        subColor = WarningOrange,
                                        modifier = Modifier.weight(1f).clickable { selectedTab = "parties" }
                                    )
                                    SummaryCard(
                                        title = "Sale (This Month)",
                                        value = "₹ %.0f".format(monthSale),
                                        sub = "Total: ₹ %.0f".format(allSale),
                                        subColor = TextMuted,
                                        modifier = Modifier.weight(1f).clickable { selectedTab = "txns" }
                                    )
                                }
                            }

                            if (!dismissBackupBanner && AppPrefs.isBackupDue(context, txns.size)) {
                                item {
                                    Surface(
                                        color = BrandBlueLight,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Backup pending! Save local JSON", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            TextButton(onClick = {
                                                NativeExportUtils.exportJsonBackup(context, listOf(activeFirm), parties, items, txns, boms, banks, productions, cheques, loans, assets, godowns)
                                                dismissBackupBanner = true
                                            }) { Text("Backup", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                            IconButton(onClick = { dismissBackupBanner = true }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Surface(
                                    color = CardWhite,
                                    shape = RoundedCornerShape(12.dp),
                                    shadowElevation = 1.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Today's Sale", fontSize = 10.sp, color = TextMuted, maxLines = 1)
                                            Text("₹ %.0f".format(todaySale), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SuccessGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Pending Parties", fontSize = 10.sp, color = TextMuted, maxLines = 1)
                                            Text("$pendingRecvCount Due", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = WarningOrange, maxLines = 1)
                                        }
                                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                            Text("Top Item", fontSize = 10.sp, color = TextMuted, maxLines = 1)
                                            Text(topItemName, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }

                            if (selectedTab == "parties") {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            FilterChip(selected = partyFilter == "all", onClick = { partyFilter = "all" }, label = { Text("All", fontSize = 11.sp) })
                                            FilterChip(selected = partyFilter == "recv", onClick = { partyFilter = "recv" }, label = { Text("Get", fontSize = 11.sp) })
                                            FilterChip(selected = partyFilter == "pay", onClick = { partyFilter = "pay" }, label = { Text("Give", fontSize = 11.sp) })
                                        }
                                        TextButton(onClick = { sortByAZ = !sortByAZ }) {
                                            Text(if (sortByAZ) "A-Z" else "Latest", fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            } else if (selectedTab == "txns") {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            listOf("All", "Sale", "Purchase", "Payment-In", "Expense", "Sale Return").forEach { tf ->
                                                FilterChip(
                                                    selected = txnTypeFilter == tf,
                                                    onClick = { txnTypeFilter = tf },
                                                    label = { Text(if (tf == "Payment-In") "Pay-In" else if (tf == "Sale Return") "Return" else tf, fontSize = 11.sp) }
                                                )
                                            }
                                        }
                                        TextButton(onClick = {
                                            txnDateFilter = when (txnDateFilter) {
                                                "All" -> "Month"
                                                "Month" -> "Today"
                                                else -> "All"
                                            }
                                        }) { Text(txnDateFilter, fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Bold) }
                                    }
                                }
                            }
                            when (selectedTab) {
                                "parties" -> {
                                    val filtered = parties
                                        .filter { it.name.contains(searchQuery, ignoreCase = true) }
                                        .filter {
                                            when (partyFilter) {
                                                "recv" -> it.bal > 0
                                                "pay" -> it.bal < 0
                                                else -> true
                                            }
                                        }
                                        .let { list ->
                                            if (sortByAZ) list.sortedBy { it.name.lowercase() }
                                            else list.sortedByDescending { it.id }
                                        }
                                    items(filtered) { p ->
                                        Box(modifier = Modifier.clickable { viewingParty = p }) {
                                            ListCard(
                                                title = p.name.uppercase(),
                                                sub = "${p.groupName} • ${p.phone.ifBlank { p.state }}",
                                                amount = "₹ %.2f".format(kotlin.math.abs(p.bal)),
                                                tag = if (p.bal >= 0) "You'll Get" else "You'll Give",
                                                amtColor = if (p.bal >= 0) SuccessGreen else WarningOrange
                                            )
                                        }
                                    }
                                }
                                "items" -> {
                                    val filtered = items.filter { it.name.contains(searchQuery, ignoreCase = true) }
                                    items(filtered) { it ->
                                        val varsCount = parseVariants(it.variantsJson).size
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(modifier = Modifier.weight(1f).clickable { if (varsCount > 0) matrixItem = it else adjustingItem = it }) {
                                                ListCard(
                                                    title = it.name,
                                                    sub = "Sale: ₹${it.saleRate} | GST: ${it.gst}%${if (varsCount > 0) " | $varsCount Sizes" else ""}",
                                                    amount = "${it.stock} ${it.unit}",
                                                    tag = if (it.stock <= it.minStock && it.minStock > 0) "Low Stock" else "Tap to Adjust",
                                                    amtColor = if (it.stock <= it.minStock && it.minStock > 0) SaleRed else SuccessGreen
                                                )
                                            }
                                            IconButton(onClick = { historyItem = it }) {
                                                Icon(Icons.Default.History, contentDescription = "Stock History", tint = BrandBlue)
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                                    val filtered = txns
                                        .filter {
                                            it.partyName.contains(searchQuery, ignoreCase = true) ||
                                                it.no.contains(searchQuery, ignoreCase = true)
                                        }
                                        .filter { txnTypeFilter == "All" || it.type == txnTypeFilter }
                                        .filter {
                                            when (txnDateFilter) {
                                                "Today" -> it.date == todayStr
                                                "Month" -> it.date.startsWith(curMonth)
                                                else -> true
                                            }
                                        }
                                    items(filtered) { t ->
                                        Box(modifier = Modifier.clickable { editingTxn = t }) {
                                            ListCard(
                                                title = t.partyName.ifBlank { t.type },
                                                sub = "${t.type} ${if (t.no.isNotBlank()) "#${t.no}" else ""} • ${t.date}",
                                                amount = "₹ %.2f".format(t.total),
                                                tag = "Edit / PDF",
                                                amtColor = BrandBlue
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


    if (showQuickAddSheet && activeFirm != null) {
        QuickAddBottomSheet(
            onDismiss = { showQuickAddSheet = false },
            onAction = { action ->
                showQuickAddSheet = false
                when (action) {
                    "sale" -> invoiceSheetType = "Sale"
                    "pay_in" -> paymentDialogType = "Payment-In"
                    "sale_ret" -> invoiceSheetType = "Sale Return"
                    "challan" -> invoiceSheetType = "Delivery Challan"
                    "rate_card" -> showRateCardEditor = true
                    "purchase" -> invoiceSheetType = "Purchase"
                    "pay_out" -> paymentDialogType = "Payment-Out"
                    "purch_ret" -> invoiceSheetType = "Purchase Return"
                    "expense" -> paymentDialogType = "Expense"
                    "add_party" -> { editingParty = null; showPartyDialog = true }
                    "add_item" -> { editingItem = null; showItemDialog = true }
                    "bom" -> showManufacturing = true
                    "bank" -> showBankingDesk = true
                    "godown" -> showDeskCrud = true
                    "reports" -> showReports = true
                }
            }
        )
    }

    if (showPinDialog) {
        AppPinSettingsDialog(
            currentPin = savedPin,
            onDismiss = { showPinDialog = false },
            onSaved = { newPin ->
                savedPin = newPin
                showPinDialog = false
            }
        )
    }
    if (showFirmSettings && activeFirm != null) {
        FirmSettingsDialog(
            firm = activeFirm,
            onDismiss = { showFirmSettings = false },
            onSave = { upd ->
                scope.launch(Dispatchers.IO) { dao.insertFirm(upd) }
                showFirmSettings = false
            }
        )
    }
    if (showAddFirmDialog) {
        var name by remember { mutableStateOf("") }
        var gstin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddFirmDialog = false },
            title = { Text("Add New Firm") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Firm Name *") })
                    OutlinedTextField(value = gstin, onValueChange = { gstin = it }, label = { Text("GSTIN (Optional)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            val newId = System.currentTimeMillis()
                            dao.insertFirm(FirmEntity(id = newId, name = name.trim(), gstin = gstin.trim().uppercase()))
                            withContext(Dispatchers.Main) {
                                activeFirmId = newId
                                showAddFirmDialog = false
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFirmDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showPartyDialog && activeFirmId != null) {
        AddEditPartyDialog(
            firmId = activeFirmId!!,
            existing = editingParty,
            onDismiss = { showPartyDialog = false },
            onSave = { party ->
                scope.launch(Dispatchers.IO) { dao.insertParty(party) }
                showPartyDialog = false
            }
        )
    }

    if (showItemDialog && activeFirmId != null) {
        AddEditItemDialog(
            firmId = activeFirmId!!,
            existing = editingItem,
            onDismiss = { showItemDialog = false },
            onSave = { item ->
                scope.launch(Dispatchers.IO) { dao.insertItem(item) }
                showItemDialog = false
            }
        )
    }

    matrixItem?.let { item ->
        SizeStockMatrixDialog(
            item = item,
            onDismiss = { matrixItem = null },
            onSave = { upd ->
                scope.launch(Dispatchers.IO) { dao.insertItem(upd) }
                matrixItem = null
            }
        )
    }
    historyItem?.let { item ->
        ItemStockHistoryDialog(
            item = item,
            txns = txns,
            productions = productions,
            onDismiss = { historyItem = null }
        )
    }
    adjustingItem?.let { item ->
        StockAdjustDialog(
            item = item,
            onDismiss = { adjustingItem = null },
            onAdjust = { updated ->
                scope.launch(Dispatchers.IO) { dao.insertItem(updated) }
                adjustingItem = null
            }
        )
    }

    justSavedTxn?.let { saved ->
        if (activeFirm != null) {
            AlertDialog(
                onDismissRequest = { justSavedTxn = null },
                title = { Text("${saved.type} #${saved.no} Saved!", fontWeight = FontWeight.Bold) },
                text = { Text("Total: ₹ %.2f | Party: ${saved.partyName}\nAbhi invoice share karna chahte hain?".format(saved.total)) },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            NativeExportUtils.generateThermalReceiptPdf(context, activeFirm, saved)
                            justSavedTxn = null
                        }) { Text("80mm") }
                        Button(onClick = {
                            NativeExportUtils.generateInvoicePdf(context, activeFirm, saved, true)
                            justSavedTxn = null
                        }) { Text("A4 PDF") }
                    }
                },
                dismissButton = { TextButton(onClick = { justSavedTxn = null }) { Text("Done") } }
            )
        }
    }

    if (paymentDialogType != null && activeFirmId != null) {
        PaymentEntryDialog(
            firmId = activeFirmId!!,
            type = paymentDialogType!!,
            parties = parties,
            onDismiss = { paymentDialogType = null },
            onSave = { txn, partyUpd ->
                scope.launch(Dispatchers.IO) {
                    dao.insertTxn(txn)
                    if (partyUpd != null) dao.insertParty(partyUpd)
                }
                paymentDialogType = null
                selectedTab = "txns"
                Toast.makeText(context, "${txn.type} Saved!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
fun SummaryCard(title: String, value: String, sub: String, subColor: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = CardWhite,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, fontSize = 12.sp, color = TextMuted, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(sub, fontSize = 11.sp, color = subColor, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun TabPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = if (active) BrandBlueLight else Color.White,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 1.dp
    ) {
        Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) BrandBlue else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ListCard(title: String, sub: String, amount: String, tag: String, amtColor: Color) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(amount, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = amtColor, maxLines = 1, softWrap = false)
                Text(tag, fontSize = 11.sp, color = TextMuted, maxLines = 1, softWrap = false)
            }
        }
    }
}


private data class QuickAction(val key: String, val label: String, val icon: ImageVector, val tint: Color)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAddBottomSheet(
    onDismiss: () -> Unit,
    onAction: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Quick Add — Daily Actions", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                }
            }

            QuickActionSection(
                title = "SALES & INCOME",
                actions = listOf(
                    QuickAction("sale", "Add Sale", Icons.Default.Receipt, SaleRed),
                    QuickAction("pay_in", "Payment-In", Icons.Default.ArrowDownward, SuccessGreen),
                    QuickAction("sale_ret", "Sale Return", Icons.Default.AssignmentReturn, WarningOrange),
                    QuickAction("challan", "Quotation / Challan", Icons.Default.Description, BrandBlue),
                    QuickAction("rate_card", "Rate Card Editor", Icons.Default.PriceChange, BrandBlue)
                ),
                onAction = onAction
            )

            QuickActionSection(
                title = "PURCHASE & EXPENSE",
                actions = listOf(
                    QuickAction("purchase", "Add Purchase", Icons.Default.ShoppingCart, BrandBlue),
                    QuickAction("pay_out", "Payment-Out", Icons.Default.ArrowUpward, SaleRed),
                    QuickAction("purch_ret", "Purchase Return", Icons.Default.Undo, WarningOrange),
                    QuickAction("expense", "Add Expense", Icons.Default.ReceiptLong, WarningOrange)
                ),
                onAction = onAction
            )

            QuickActionSection(
                title = "MASTERS, STOCK & DESK",
                actions = listOf(
                    QuickAction("add_party", "Add Party", Icons.Default.PersonAdd, BrandBlue),
                    QuickAction("add_item", "Add Item", Icons.Default.Add, SuccessGreen),
                    QuickAction("bom", "Mfg / BOM", Icons.Default.PrecisionManufacturing, BrandBlue),
                    QuickAction("bank", "Bank & Cash", Icons.Default.AccountBalance, SuccessGreen),
                    QuickAction("godown", "Cheques / Godown", Icons.Default.Warehouse, BrandBlue),
                    QuickAction("reports", "Reports / PDF", Icons.Default.Assessment, BrandBlue)
                ),
                onAction = onAction
            )
        }
    }
}

@Composable
private fun QuickActionSection(
    title: String,
    actions: List<QuickAction>,
    onAction: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
        actions.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { act ->
                    Surface(
                        color = BgLight,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).clickable { onAction(act.key) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(act.tint.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(act.icon, contentDescription = act.label, tint = act.tint, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                act.label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                lineHeight = 13.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
