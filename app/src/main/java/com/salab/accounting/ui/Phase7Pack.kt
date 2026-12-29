package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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

@Composable
fun SizeStockMatrixDialog(
    item: ItemEntity,
    onDismiss: () -> Unit,
    onSaveVariants: (List<SizeVariant>) -> Unit
) {
    val context = LocalContext.current
    val initialVars = remember(item.id) { parseVariants(item.variantsJson) }
    val varStocks = remember(item.id) {
        mutableStateListOf<SizeVariant>().apply {
            if (initialVars.isNotEmpty()) addAll(initialVars)
            else add(SizeVariant(name = "Standard", stock = item.stock, rate = item.saleRate))
        }
    }
    var newSizeName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Size Stock Matrix: ${item.name}", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Total: ${varStocks.sumOf { it.stock }} ${item.unit}", fontWeight = FontWeight.SemiBold, color = BrandBlue)
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(varStocks.size) { idx ->
                        val v = varStocks[idx]
                        Surface(color = BgLight, shape = RoundedCornerShape(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${v.name}: ${v.stock}", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SmallFloatingActionButton(onClick = {
                                        varStocks[idx] = v.copy(stock = (v.stock - 1.0).coerceAtLeast(0.0))
                                    }) { Icon(Icons.Default.Remove, null, modifier = Modifier.size(16.dp)) }
                                    SmallFloatingActionButton(onClick = {
                                        varStocks[idx] = v.copy(stock = v.stock + 1.0)
                                    }) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)) }
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newSizeName,
                        onValueChange = { newSizeName = it },
                        label = { Text("New Size") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val clean = newSizeName.trim()
                        if (clean.isNotBlank()) {
                            if (varStocks.any { it.name.trim().equals(clean, ignoreCase = true) }) {
                                Toast.makeText(context, "Size \"$clean\" pehle se maujood hai", Toast.LENGTH_SHORT).show()
                            } else {
                                varStocks.add(SizeVariant(name = clean, stock = 0.0, rate = item.saleRate))
                                newSizeName = ""
                            }
                        }
                    }) { Text("+") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val dups = AccountingEngine.findDuplicateVariantNames(varStocks.map { it.name })
                if (dups.isNotEmpty()) {
                    Toast.makeText(context, "Duplicate size naam hatayein: ${dups.joinToString(", ")}", Toast.LENGTH_LONG).show()
                } else {
                    onSaveVariants(varStocks.toList())
                }
            }) { Text("Save Matrix") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeskCrudManagerSheet(
    firmId: Long,
    banks: List<BankEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    items: List<ItemEntity> = emptyList(),
    parties: List<PartyEntity> = emptyList(),
    dao: AppDao,
    initialSection: String = "cheques",
    openAddOnStart: Boolean = false,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { AppDatabase.get(context) }
    val scope = rememberCoroutineScope()
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    var section by remember(initialSection) { mutableStateOf(initialSection) }
    var showAddDialog by remember(initialSection, openAddOnStart) { mutableStateOf(openAddOnStart) }
    var showGodownTransfer by remember { mutableStateOf(false) }

    var clearingCheque by remember { mutableStateOf<ChequeEntity?>(null) }
    var payingLoan by remember { mutableStateOf<LoanEntity?>(null) }
    var deletingLoan by remember { mutableStateOf<LoanEntity?>(null) }
    var sellingAsset by remember { mutableStateOf<AssetEntity?>(null) }
    var deletingAsset by remember { mutableStateOf<AssetEntity?>(null) }
    var deletingGodown by remember { mutableStateOf<GodownEntity?>(null) }

    var f1 by remember { mutableStateOf("") }
    var f2 by remember { mutableStateOf("") }
    var f3 by remember { mutableStateOf("") }
    var f4 by remember { mutableStateOf("") }
    var selParty by remember { mutableStateOf<PartyEntity?>(parties.firstOrNull()) }
    var selBank by remember { mutableStateOf<BankEntity?>(banks.firstOrNull()) }
    var chequeType by remember { mutableStateOf("Received") }
    var payMode by remember { mutableStateOf(if (banks.isNotEmpty()) "Bank / UPI" else "Cash") }
    var linkMoneyEntry by remember { mutableStateOf(false) }
    var partyExp by remember { mutableStateOf(false) }
    var bankExp by remember { mutableStateOf(false) }
    var pendingLowGodownXfer by remember { mutableStateOf<Triple<ItemEntity, Pair<String, String>, Pair<Double, Double>>?>(null) }

    LaunchedEffect(banks) {
        if (selBank == null || banks.none { it.id == selBank?.id }) {
            selBank = banks.firstOrNull()
        } else {
            selBank = banks.find { it.id == selBank?.id }
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = { Text("Cheques, Loans & Godowns", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        if (section == "godowns" && godowns.size >= 2 && items.isNotEmpty()) {
                            TextButton(onClick = { showGodownTransfer = true }) {
                                Text("Transfer", color = SuccessGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.24f)),
                            modifier = Modifier.padding(end = 10.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                f1 = ""; f2 = ""; f3 = ""; f4 = ""
                                selParty = parties.firstOrNull()
                                selBank = banks.firstOrNull()
                                chequeType = "Received"
                                payMode = if (banks.isNotEmpty()) "Bank / UPI" else "Cash"
                                linkMoneyEntry = false
                                showAddDialog = true
                            }
                        ) {
                            Text("+ Add", color = primaryTone, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).imePadding().fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("cheques" to "Cheques", "loans" to "Loans", "assets" to "Assets", "godowns" to "Godowns").forEach { (k, lbl) ->
                        TabPill(lbl, section == k, Modifier.weight(1f)) { section = k }
                    }
                }
            }
            LazyColumn(modifier = Modifier.navigationBarsPadding(), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (section) {
                    "cheques" -> items(cheques, key = { it.id }) { c ->
                        val statusColor = when (c.status) {
                            "Cleared" -> SuccessGreen
                            "Bounced" -> SaleRed
                            else -> WarningOrange
                        }
                        val statusBg = when (c.status) {
                            "Cleared" -> SuccessLight
                            "Bounced" -> SaleRedLight
                            else -> WarningLight
                        }
                        Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderSubtle)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${c.partyName} (${c.type})", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Chq #${c.chequeNo.ifBlank { "-" }} • ${c.bankName.ifBlank { "No Bank" }} • ${c.date}", fontSize = 11.sp, color = TextMuted)
                                    }
                                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("₹ %.2f".format(c.amount), fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, color = statusColor)
                                        Surface(color = statusBg, shape = RoundedCornerShape(6.dp), border = BorderStroke(0.7.dp, statusColor.copy(alpha = 0.3f))) {
                                            Text(c.status, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = statusColor, modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp))
                                        }
                                    }
                                }
                                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.65f), thickness = 0.7.dp)
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    if (c.status == "Pending") {
                                        TextButton(onClick = { clearingCheque = c }) { Text("Clear", color = SuccessGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                                        TextButton(onClick = {
                                            if (AppPrefs.isDateLocked(context, firmId, c.date)) {
                                                Toast.makeText(context, "Locked date (<= ${AppPrefs.getFirmLockDate(context, firmId)}).", Toast.LENGTH_LONG).show()
                                                return@TextButton
                                            }
                                            scope.launch(Dispatchers.IO) {
                                                try {
                                                    AccountingEngine.reverseChequeStatus(db, c, "Bounced")
                                                    AppPrefs.recordAuditLog(context, firmId, "EDIT", "Cheque", c.chequeNo, c.partyName, c.amount, c.amount, "Status: Pending → Bounced • Date: ${c.date}")
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Marked Bounced", Toast.LENGTH_SHORT).show()
                                                    }
                                                } catch (e: Exception) {
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Cheque update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        }) { Text("Bounce", color = WarningOrange, fontSize = 11.5.sp) }
                                    } else if (c.status == "Cleared") {
                                        TextButton(onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                try {
                                                    val linkedDates = AccountingEngine.findLinkedChequeTxns(dao.getTxnsForFirm(firmId), c.id)
                                                        .map { it.date }
                                                        .filter { AppPrefs.isDateLocked(context, firmId, it) }
                                                        .distinct()
                                                    if (AppPrefs.isDateLocked(context, firmId, c.date) || linkedDates.isNotEmpty()) {
                                                        val lockMsg = if (linkedDates.isNotEmpty()) "linked cleared entry (${linkedDates.joinToString(", ")})" else "cheque (${c.date})"
                                                        withContext(Dispatchers.Main) {
                                                            Toast.makeText(context, "Reverse blocked: locked $lockMsg (<= ${AppPrefs.getFirmLockDate(context, firmId)}).", Toast.LENGTH_LONG).show()
                                                        }
                                                        return@launch
                                                    }
                                                    AccountingEngine.reverseChequeStatus(db, c, "Bounced")
                                                    AppPrefs.recordAuditLog(context, firmId, "EDIT", "Cheque", c.chequeNo, c.partyName, c.amount, 0.0, "Reversed Cleared → Bounced • Date: ${c.date}")
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Reversed Bank & Party entry (Bounced)!", Toast.LENGTH_SHORT).show()
                                                    }
                                                } catch (e: Exception) {
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Cheque reverse failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        }) { Text("Bounce / Reverse", color = WarningOrange, fontSize = 11.sp) }
                                    } else {
                                        TextButton(onClick = {
                                            if (AppPrefs.isDateLocked(context, firmId, c.date)) {
                                                Toast.makeText(context, "Locked date (<= ${AppPrefs.getFirmLockDate(context, firmId)}).", Toast.LENGTH_LONG).show()
                                                return@TextButton
                                            }
                                            scope.launch(Dispatchers.IO) {
                                                try {
                                                    AccountingEngine.reverseChequeStatus(db, c, "Pending")
                                                    AppPrefs.recordAuditLog(context, firmId, "EDIT", "Cheque", c.chequeNo, c.partyName, c.amount, c.amount, "Status: Bounced → Pending • Date: ${c.date}")
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Cheque set to Pending", Toast.LENGTH_SHORT).show()
                                                    }
                                                } catch (e: Exception) {
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Cheque update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        }) { Text("Set Pending", color = BrandBlue, fontSize = 11.sp) }
                                    }
                                    IconButton(modifier = Modifier.size(40.dp), onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            try {
                                                val linkedDates = AccountingEngine.findLinkedChequeTxns(dao.getTxnsForFirm(firmId), c.id)
                                                    .map { it.date }
                                                    .filter { AppPrefs.isDateLocked(context, firmId, it) }
                                                    .distinct()
                                                if (AppPrefs.isDateLocked(context, firmId, c.date) || linkedDates.isNotEmpty()) {
                                                    val lockMsg = if (linkedDates.isNotEmpty()) "linked cleared entry (${linkedDates.joinToString(", ")})" else "cheque (${c.date})"
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Delete blocked: locked $lockMsg (<= ${AppPrefs.getFirmLockDate(context, firmId)}).", Toast.LENGTH_LONG).show()
                                                    }
                                                    return@launch
                                                }
                                                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                                                val deletedTxns = AccountingEngine.deleteChequeWithRollback(db, c)
                                                val gTrash = Gson()
                                                deletedTxns.forEach { t ->
                                                    AppPrefs.addTrashEntry(
                                                        context,
                                                        TrashEntry(
                                                            id = t.id,
                                                            firmId = firmId,
                                                            kind = "TXN",
                                                            title = "${t.type} #${t.no.ifBlank { "-" }}",
                                                            subtitle = t.partyName.ifBlank { t.date },
                                                            amount = t.total,
                                                            deletedAt = delTime,
                                                            payloadJson = gTrash.toJson(t)
                                                        )
                                                    )
                                                    AppPrefs.removeReconciledTxnId(context, firmId, t.id)
                                                    AppPrefs.recordAuditLog(context, firmId, "DELETE", t.type, t.no, t.partyName, t.total, 0.0, "Cheque deleted (#${c.chequeNo}) • Date: ${t.date}")
                                                }
                                                AppPrefs.recordAuditLog(context, firmId, "DELETE", "Cheque", c.chequeNo, c.partyName, c.amount, 0.0, "${c.type} (${c.status}) • Date: ${c.date} • RollbackTxns: ${deletedTxns.size}")
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(
                                                        context,
                                                        if (deletedTxns.isNotEmpty()) "Cheque deleted (${deletedTxns.size} linked txn moved to Recycle Bin)" else "Cheque deleted & reversed",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            } catch (e: Exception) {
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(context, "Cheque delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    }) { Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }

                    "loans" -> items(loans, key = { it.id }) { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(l.title, "${l.lender} • ${l.rate}% • Prin: ₹${"%.0f".format(Locale.US, l.principal)}", "₹ %.2f".format(Locale.US, l.balance), "Loan Bal", SaleRed)
                            }
                            TextButton(onClick = { payingLoan = l }) {
                                Text("Pay EMI", fontSize = 11.5.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { deletingLoan = l }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }

                    "assets" -> items(assets, key = { it.id }) { a ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(a.name, "${a.category} • ${a.date}", "₹ %.2f".format(a.value), "Asset", SuccessGreen)
                            }
                            TextButton(onClick = { sellingAsset = a }) {
                                Text("Sell", fontSize = 11.5.sp, color = WarningOrange, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { deletingAsset = a }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }

                    else -> items(godowns, key = { it.id }) { g ->
                        val gTotalQty = remember(items, g.name) {
                            items.sumOf { itm ->
                                val gm = AccountingEngine.parseGodownMap(itm.godownStocksJson)
                                gm.entries.firstOrNull { it.key.trim().equals(g.name.trim(), ignoreCase = true) }?.value ?: 0.0
                            }
                        }
                        val gQtyRounded = AccountingEngine.round2(gTotalQty)
                        val gQtyLabel = when {
                            kotlin.math.abs(gQtyRounded) < 0.0001 -> "0 Qty"
                            gQtyRounded % 1.0 == 0.0 -> "${"%.0f".format(Locale.US, gQtyRounded)} Qty"
                            else -> "${"%.2f".format(Locale.US, gQtyRounded).trimEnd('0').trimEnd('.')} Qty"
                        }
                        val gQtyColor = if (gQtyRounded < 0.0) SaleRed else BrandBlue
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(g.name, g.location.ifBlank { "Godown" }, gQtyLabel, "Store", gQtyColor)
                            }
                            IconButton(onClick = { deletingGodown = g }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }
                }
            }
        }
    }

    // Add Cheque / Loan / Asset / Godown Dialog
    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add ${section.replaceFirstChar { it.uppercase() }}", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (section) {
                        "cheques" -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = chequeType == "Received", onClick = { chequeType = "Received" }, label = { Text("Received") })
                                FilterChip(selected = chequeType == "Issued", onClick = { chequeType = "Issued" }, label = { Text("Issued") })
                            }
                            if (parties.isNotEmpty()) {
                                ExposedDropdownMenuBox(expanded = partyExp, onExpandedChange = { partyExp = !partyExp }) {
                                    OutlinedTextField(
                                        value = selParty?.name ?: f1,
                                        onValueChange = { f1 = it },
                                        label = { Text("Party *") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = partyExp, onDismissRequest = { partyExp = false }) {
                                        parties.forEach { p ->
                                            DropdownMenuItem(text = { Text(p.name) }, onClick = { selParty = p; f1 = p.name; partyExp = false })
                                        }
                                    }
                                }
                            } else {
                                OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Party Name *") })
                            }
                            if (banks.isNotEmpty()) {
                                ExposedDropdownMenuBox(expanded = bankExp, onExpandedChange = { bankExp = !bankExp }) {
                                    OutlinedTextField(
                                        value = selBank?.name ?: "Select Bank",
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Deposit / Issue Bank") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = bankExp, onDismissRequest = { bankExp = false }) {
                                        banks.forEach { b ->
                                            DropdownMenuItem(text = { Text(b.name) }, onClick = { selBank = b; bankExp = false })
                                        }
                                    }
                                }
                            }
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Cheque No") }, singleLine = true)
                            OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Amount (₹) *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        }
                        "loans" -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Loan Title *") }, singleLine = true)
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Lender / Bank") }, singleLine = true)
                            OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Loan Amount (₹) *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            OutlinedTextField(value = f4, onValueChange = { f4 = it }, label = { Text("Interest % p.a.") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = linkMoneyEntry, onCheckedChange = { linkMoneyEntry = it })
                                Text("Loan amount Bank/Cash me receive hua hai?", fontSize = 11.5.sp)
                            }
                            if (linkMoneyEntry) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected = payMode == "Cash", onClick = { payMode = "Cash" }, label = { Text("Cash") })
                                    FilterChip(selected = payMode == "Bank / UPI", onClick = { payMode = "Bank / UPI" }, label = { Text("Bank / UPI") })
                                }
                                if (payMode == "Bank / UPI") {
                                    if (banks.isNotEmpty()) {
                                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            banks.forEach { b ->
                                                FilterChip(selected = selBank?.id == b.id, onClick = { selBank = b }, label = { Text(b.name, fontSize = 11.sp) })
                                            }
                                        }
                                    } else {
                                        Text("Koi Bank Account nahi mila — pehle Bank add karein ya Cash select karein.", fontSize = 11.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        "assets" -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Asset Name *") }, singleLine = true)
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Category (Machinery/Vehicle)") }, singleLine = true)
                            OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Book Value (₹) *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = linkMoneyEntry, onCheckedChange = { linkMoneyEntry = it })
                                Text("Abhi Cash/Bank se kharida? (OFF = Opening Asset)", fontSize = 11.5.sp)
                            }
                            if (linkMoneyEntry) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected = payMode == "Cash", onClick = { payMode = "Cash" }, label = { Text("Cash") })
                                    FilterChip(selected = payMode == "Bank / UPI", onClick = { payMode = "Bank / UPI" }, label = { Text("Bank / UPI") })
                                }
                                if (payMode == "Bank / UPI") {
                                    if (banks.isNotEmpty()) {
                                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            banks.forEach { b ->
                                                FilterChip(selected = selBank?.id == b.id, onClick = { selBank = b }, label = { Text(b.name, fontSize = 11.sp) })
                                            }
                                        }
                                    } else {
                                        Text("Koi Bank Account nahi mila — pehle Bank add karein ya Cash select karein.", fontSize = 11.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        else -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Godown Name *") }, singleLine = true)
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Location") }, singleLine = true)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (section != "godowns" && AppPrefs.isDateLocked(context, firmId, today)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val pName = if (section == "cheques") (f1.trim().ifBlank { selParty?.name ?: "" }) else f1.trim()
                    if (pName.isBlank()) {
                        Toast.makeText(context, "Naam required hai", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    when (section) {
                        "cheques" -> {
                            val amt = AccountingEngine.parseFiniteDoubleOrNull(f3)
                            if (amt == null || amt <= 0.0) {
                                Toast.makeText(context, "Valid Cheque Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            scope.launch(Dispatchers.IO) {
                                try {
                                    dao.insertCheque(
                                        ChequeEntity(AccountingEngine.nextId(), firmId, pName, bankName = selBank?.name ?: "", chequeNo = f2.trim(), amount = amt, date = today, type = chequeType, status = "Pending")
                                    )
                                    withContext(Dispatchers.Main) { showAddDialog = false }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                        "loans" -> {
                            val amt = AccountingEngine.parseFiniteDoubleOrNull(f3)
                            if (amt == null || amt <= 0.0) {
                                Toast.makeText(context, "Valid Loan Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val rateVal = if (f4.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(f4)
                            if (rateVal == null || rateVal < 0.0 || rateVal > 1000.0) {
                                Toast.makeText(context, "Valid Interest % (0–1000) dalein", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            if (linkMoneyEntry && payMode == "Bank / UPI" && selBank == null) {
                                Toast.makeText(context, "Bank/UPI ke liye pehle Bank Account select/add karein ya Cash chunein", Toast.LENGTH_LONG).show()
                                return@Button
                            }
                            val chosenBankName = if (payMode == "Bank / UPI") selBank?.name.orEmpty() else ""
                            scope.launch(Dispatchers.IO) {
                                try {
                                    AccountingEngine.createLoanWithOptionalReceipt(
                                        db = db,
                                        loan = LoanEntity(AccountingEngine.nextId(), firmId, pName, lender = f2.trim(), principal = amt, balance = amt, rate = rateVal, date = today),
                                        creditToMoney = linkMoneyEntry,
                                        payMode = payMode,
                                        bankName = chosenBankName
                                    )
                                    withContext(Dispatchers.Main) { showAddDialog = false }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Loan save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                        "assets" -> {
                            val v = AccountingEngine.parseFiniteDoubleOrNull(f3)
                            if (v == null || v <= 0.0) {
                                Toast.makeText(context, "Valid Book Value (> 0) dalein", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            if (linkMoneyEntry && payMode == "Bank / UPI" && selBank == null) {
                                Toast.makeText(context, "Bank/UPI ke liye pehle Bank Account select/add karein ya Cash chunein", Toast.LENGTH_LONG).show()
                                return@Button
                            }
                            val chosenBankName = if (payMode == "Bank / UPI") selBank?.name.orEmpty() else ""
                            scope.launch(Dispatchers.IO) {
                                try {
                                    AccountingEngine.saveAssetWithOptionalPurchase(
                                        db = db,
                                        asset = AssetEntity(AccountingEngine.nextId(), firmId, pName, category = f2.ifBlank { "Equipment" }, value = v, date = today),
                                        recordPurchasePayment = linkMoneyEntry,
                                        payMode = payMode,
                                        bankName = chosenBankName
                                    )
                                    withContext(Dispatchers.Main) { showAddDialog = false }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Asset save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                        else -> {
                            scope.launch(Dispatchers.IO) {
                                try {
                                    dao.insertGodown(GodownEntity(AccountingEngine.nextId(), firmId, pName, location = f2.trim()))
                                    withContext(Dispatchers.Main) { showAddDialog = false }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Godown save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    // Clear Cheque Dialog (Creates linked Payment-In / Payment-Out in Bank + updates Party!)
    clearingCheque?.let { c ->
        var chosenBank by remember(c.id) { mutableStateOf(banks.find { it.name.equals(c.bankName, true) } ?: banks.firstOrNull()) }
        var clearDate by remember(c.id) { mutableStateOf(today) }
        AlertDialog(
            onDismissRequest = { clearingCheque = null },
            title = { Text("Clear Cheque #${c.chequeNo}?", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${c.partyName} • ₹%.2f (${c.type})".format(c.amount), fontWeight = FontWeight.SemiBold, color = BrandBlue)
                    Text(
                        if (c.type.equals("Issued", true)) "Bank se withdraw aur Party ledger debit (Payment-Out) auto record hoga."
                        else "Bank me deposit aur Party ledger credit (Payment-In) auto record hoga.",
                        fontSize = 11.5.sp, color = TextMuted
                    )
                    if (banks.isNotEmpty()) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            banks.forEach { b ->
                                FilterChip(selected = chosenBank?.id == b.id, onClick = { chosenBank = b }, label = { Text(b.name, fontSize = 11.sp) })
                            }
                        }
                    } else {
                        Text("Koi Bank Account nahi hai — pehle Drawer → Bank Accounts me Bank add karein.", fontSize = 11.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedTextField(value = clearDate, onValueChange = { clearDate = it }, label = { Text("Clear Date") }, singleLine = true, trailingIcon = {
                        IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, clearDate) { clearDate = it } }) { Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp)) }
                    })
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen), onClick = {
                    if (AppPrefs.isDateLocked(context, firmId, clearDate.ifBlank { today })) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (chosenBank == null) {
                        Toast.makeText(context, "Cheque clear karne ke liye Bank Account select/add karein", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val matchedPartyId = parties.find { it.name.trim().equals(c.partyName.trim(), true) }?.id ?: 0L
                    val targetBankName = chosenBank?.name.orEmpty()
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.settleChequeCleared(db, c, matchedPartyId, targetBankName, clearDate)
                            AppPrefs.recordAuditLog(context, firmId, "EDIT", "Cheque", c.chequeNo, c.partyName, c.amount, c.amount, "Cleared → Bank: ${targetBankName.ifBlank { "-" }} • Date: ${clearDate.ifBlank { today }}")
                            withContext(Dispatchers.Main) {
                                clearingCheque = null
                                Toast.makeText(context, "Cheque Cleared & Bank/Party Adjusted!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Cheque clear failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Mark Cleared") }
            },
            dismissButton = { TextButton(onClick = { clearingCheque = null }) { Text("Cancel") } }
        )
    }

    // Pay Loan EMI Dialog (EXACT Principal vs Interest Split!)
    payingLoan?.let { l ->
        var prinText by remember(l.id) { mutableStateOf("%.0f".format((l.balance * 0.1).coerceAtLeast(0.0).coerceAtMost(l.balance))) }
        var intText by remember(l.id) { mutableStateOf("0") }
        var emiMode by remember(l.id) { mutableStateOf(if (banks.isNotEmpty()) "Bank / UPI" else "Cash") }
        var emiBank by remember(l.id) { mutableStateOf(banks.firstOrNull()) }
        var emiDate by remember(l.id) { mutableStateOf(today) }
        var emiNote by remember(l.id) { mutableStateOf("") }
        val parsedPrin = if (prinText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(prinText)
        val parsedInt = if (intText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(intText)
        val prin = (parsedPrin ?: 0.0).coerceIn(0.0, l.balance)
        val intr = (parsedInt ?: 0.0).coerceAtLeast(0.0)
        AlertDialog(
            onDismissRequest = { payingLoan = null },
            title = { Text("Pay Loan EMI: ${l.title}", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Remaining Principal: ₹%.2f".format(l.balance), color = SaleRed, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    OutlinedTextField(value = prinText, onValueChange = { prinText = it }, label = { Text("Principal Portion (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = intText, onValueChange = { intText = it }, label = { Text("Interest Expense (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Total EMI Paid: ₹%.2f\n(Loan reduces by Prin ₹%.0f; P&L expense = Int ₹%.0f)".format(prin + intr, prin, intr), fontSize = 11.sp, color = BrandBlue, modifier = Modifier.padding(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = emiMode == "Cash", onClick = { emiMode = "Cash" }, label = { Text("Cash") })
                        FilterChip(selected = emiMode == "Bank / UPI", onClick = { emiMode = "Bank / UPI" }, label = { Text("Bank / UPI") })
                    }
                    if (emiMode == "Bank / UPI") {
                        if (banks.isNotEmpty()) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                banks.forEach { b -> FilterChip(selected = emiBank?.id == b.id, onClick = { emiBank = b }, label = { Text(b.name, fontSize = 11.sp) }) }
                            }
                        } else {
                            Text("Koi Bank Account nahi hai — pehle Bank add karein ya Cash chunein.", fontSize = 11.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    OutlinedTextField(value = emiDate, onValueChange = { emiDate = it }, label = { Text("Date") }, singleLine = true, trailingIcon = {
                        IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, emiDate) { emiDate = it } }) { Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp)) }
                    })
                    OutlinedTextField(value = emiNote, onValueChange = { emiNote = it }, label = { Text("Note (Opt)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = BrandBlue), onClick = {
                    if (AppPrefs.isDateLocked(context, firmId, emiDate.ifBlank { today })) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (parsedPrin == null || parsedPrin < 0.0 || parsedInt == null || parsedInt < 0.0) {
                        Toast.makeText(context, "Valid Principal / Interest amount (≥ 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (parsedPrin > l.balance + 0.005) {
                        Toast.makeText(context, "Principal baki balance (₹${"%.2f".format(Locale.US, l.balance)}) se zyada nahi ho sakta", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (emiMode == "Bank / UPI" && emiBank == null) {
                        Toast.makeText(context, "Bank/UPI EMI ke liye pehle Bank Account select/add karein ya Cash chunein", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (prin + intr <= 0.0) {
                        Toast.makeText(context, "Principal ya Interest 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val chosenEmiBank = if (emiMode == "Bank / UPI") emiBank?.name.orEmpty() else ""
                    val newBal = AccountingEngine.round2((l.balance - prin).coerceAtLeast(0.0))
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.payLoanEmiSplit(db, l, prin, intr, emiMode, chosenEmiBank, emiDate.ifBlank { today }, emiNote)
                            AppPrefs.recordAuditLog(context, firmId, "EDIT", "Loan EMI", "", l.title, l.balance, newBal, "P: ₹${"%.2f".format(Locale.US, prin)} I: ₹${"%.2f".format(Locale.US, intr)} • $emiMode • Date: ${emiDate.ifBlank { today }}")
                            withContext(Dispatchers.Main) {
                                payingLoan = null
                                Toast.makeText(context, "EMI Paid! Loan & P&L Interest adjusted", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "EMI save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Pay ₹%.0f".format(prin + intr)) }
            },
            dismissButton = { TextButton(onClick = { payingLoan = null }) { Text("Cancel") } }
        )
    }

    deletingLoan?.let { l ->
        var rollbackLinks by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { deletingLoan = null },
            title = { Text("Delete Loan: ${l.title}?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Current Balance: ₹%.2f".format(l.balance))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rollbackLinks, onCheckedChange = { rollbackLinks = it })
                        Text("Linked Receipt / EMI entries bhi delete karein", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                    val shouldRollback = rollbackLinks
                    val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                    deletingLoan = null
                    scope.launch(Dispatchers.IO) {
                        try {
                            if (shouldRollback) {
                                val linked = AccountingEngine.findLinkedLoanTxns(dao.getTxnsForFirm(firmId), l.id)
                                val lockedDates = linked.map { it.date }.filter { AppPrefs.isDateLocked(context, firmId, it) }.distinct()
                                if (AppPrefs.isDateLocked(context, firmId, l.date) || lockedDates.isNotEmpty()) {
                                    val detail = if (lockedDates.isNotEmpty()) "linked EMI/Receipt (${lockedDates.joinToString(", ")})" else "loan (${l.date})"
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Delete blocked: locked $detail (<= ${AppPrefs.getFirmLockDate(context, firmId)}).", Toast.LENGTH_LONG).show()
                                    }
                                    return@launch
                                }
                            }
                            val deletedTxns = AccountingEngine.deleteLoanWithOptionalRollback(db, l, shouldRollback)
                            val gTrash = Gson()
                            deletedTxns.forEach { t ->
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = t.id,
                                        firmId = firmId,
                                        kind = "TXN",
                                        title = "${t.type} #${t.no.ifBlank { "-" }}",
                                        subtitle = t.partyName.ifBlank { t.date },
                                        amount = t.total,
                                        deletedAt = delTime,
                                        payloadJson = gTrash.toJson(t)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firmId, t.id)
                                AppPrefs.recordAuditLog(context, firmId, "DELETE", t.type, t.no, t.partyName, t.total, 0.0, "Loan deleted (${l.title}) • Date: ${t.date}")
                            }
                            AppPrefs.recordAuditLog(context, firmId, "DELETE", "Loan", "", l.title, l.balance, 0.0, "Lender: ${l.lender.ifBlank { "-" }} • RollbackTxns: ${deletedTxns.size}")
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context,
                                    if (deletedTxns.isNotEmpty()) "Loan deleted (${deletedTxns.size} linked txn moved to Recycle Bin)" else "Loan deleted",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Loan delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingLoan = null }) { Text("Cancel") } }
        )
    }

    // Sell Fixed Asset Dialog (records Gain / Loss automatically in P&L!)
    sellingAsset?.let { a ->
        var saleAmtText by remember(a.id) { mutableStateOf("%.0f".format(a.value)) }
        var sMode by remember(a.id) { mutableStateOf(if (banks.isNotEmpty()) "Bank / UPI" else "Cash") }
        var sBank by remember(a.id) { mutableStateOf(banks.firstOrNull()) }
        val parsedSaleAmt = if (saleAmtText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(saleAmtText)
        val sAmt = parsedSaleAmt ?: 0.0
        val gainLoss = sAmt - a.value
        AlertDialog(
            onDismissRequest = { sellingAsset = null },
            title = { Text("Sell Asset: ${a.name}", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Book Value: ₹%.2f".format(a.value), color = TextMuted, fontSize = 12.sp)
                    OutlinedTextField(value = saleAmtText, onValueChange = { saleAmtText = it }, label = { Text("Sale Proceeds (₹)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Text(if (gainLoss >= 0) "Gain on Sale: ₹%.2f".format(gainLoss) else "Loss on Sale: ₹%.2f".format(-gainLoss), color = if (gainLoss >= 0) SuccessGreen else SaleRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = sMode == "Cash", onClick = { sMode = "Cash" }, label = { Text("Cash") })
                        FilterChip(selected = sMode == "Bank / UPI", onClick = { sMode = "Bank / UPI" }, label = { Text("Bank / UPI") })
                    }
                    if (sMode == "Bank / UPI") {
                        if (banks.isNotEmpty()) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                banks.forEach { b -> FilterChip(selected = sBank?.id == b.id, onClick = { sBank = b }, label = { Text(b.name, fontSize = 11.sp) }) }
                            }
                        } else {
                            Text("Koi Bank Account nahi hai — pehle Bank add karein ya Cash chunein.", fontSize = 11.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = WarningOrange), onClick = {
                    if (AppPrefs.isDateLocked(context, firmId, today)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (parsedSaleAmt == null || parsedSaleAmt < 0.0) {
                        Toast.makeText(context, "Valid Sale Proceeds (≥ 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (sMode == "Bank / UPI" && sBank == null) {
                        Toast.makeText(context, "Bank/UPI sale ke liye pehle Bank Account select/add karein ya Cash chunein", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val chosenSaleBank = if (sMode == "Bank / UPI") sBank?.name.orEmpty() else ""
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.sellAsset(db, a, parsedSaleAmt, sMode, chosenSaleBank, today)
                            AppPrefs.recordAuditLog(context, firmId, "EDIT", "Asset Sale", "", a.name, a.value, parsedSaleAmt, "BookVal ₹${"%.2f".format(Locale.US, a.value)} → Sale ₹${"%.2f".format(Locale.US, parsedSaleAmt)} • $sMode • Date: $today")
                            withContext(Dispatchers.Main) {
                                sellingAsset = null
                                Toast.makeText(context, "Asset Sold & Gain/Loss posted!", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Asset sale failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Confirm Sale") }
            },
            dismissButton = { TextButton(onClick = { sellingAsset = null }) { Text("Cancel") } }
        )
    }

    deletingAsset?.let { a ->
        var rollbackPurch by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { deletingAsset = null },
            title = { Text("Delete Asset: ${a.name}?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = {
                Column {
                    Text("Book Value: ₹%.2f".format(a.value))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rollbackPurch, onCheckedChange = { rollbackPurch = it })
                        Text("Agar Cash/Bank se buy kiya tha to wo entry bhi hatayein", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                    val shouldRollback = rollbackPurch
                    val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                    deletingAsset = null
                    scope.launch(Dispatchers.IO) {
                        try {
                            if (shouldRollback) {
                                val linkedPurch = AccountingEngine.findLinkedAssetPurchaseTxns(dao.getTxnsForFirm(firmId), a.id)
                                val lockedDates = linkedPurch.map { it.date }.filter { AppPrefs.isDateLocked(context, firmId, it) }.distinct()
                                if (AppPrefs.isDateLocked(context, firmId, a.date) || lockedDates.isNotEmpty()) {
                                    val detail = if (lockedDates.isNotEmpty()) "linked purchase (${lockedDates.joinToString(", ")})" else "asset (${a.date})"
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Delete blocked: locked $detail (<= ${AppPrefs.getFirmLockDate(context, firmId)}).", Toast.LENGTH_LONG).show()
                                    }
                                    return@launch
                                }
                            }
                            val deletedTxns = AccountingEngine.deleteAssetWithOptionalRollback(db, a, shouldRollback)
                            val gTrash = Gson()
                            deletedTxns.forEach { t ->
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = t.id,
                                        firmId = firmId,
                                        kind = "TXN",
                                        title = "${t.type} #${t.no.ifBlank { "-" }}",
                                        subtitle = t.partyName.ifBlank { t.date },
                                        amount = t.total,
                                        deletedAt = delTime,
                                        payloadJson = gTrash.toJson(t)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firmId, t.id)
                                AppPrefs.recordAuditLog(context, firmId, "DELETE", t.type, t.no, t.partyName, t.total, 0.0, "Asset deleted (${a.name}) • Date: ${t.date}")
                            }
                            AppPrefs.recordAuditLog(context, firmId, "DELETE", "Fixed Asset", "", a.name, a.value, 0.0, "Cat: ${a.category} • RollbackPurch: ${deletedTxns.size}")
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context,
                                    if (deletedTxns.isNotEmpty()) "Asset deleted (${deletedTxns.size} linked txn moved to Recycle Bin)" else "Asset deleted",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Asset delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingAsset = null }) { Text("Cancel") } }
        )
    }

    deletingGodown?.let { g ->
        val activeStockEntries = remember(items, g.name) {
            AccountingEngine.findGodownActiveStockItems(items, g.name)
        }
        val netActiveQty = AccountingEngine.round2(activeStockEntries.sumOf { it.second })
        if (activeStockEntries.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { deletingGodown = null },
                title = { Text("Cannot Delete \"${g.name}\"", fontWeight = FontWeight.Bold, color = SaleRed) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Is godown me abhi ${activeStockEntries.size} item(s) ka stock hai (Net: ${"%.2f".format(Locale.US, netActiveQty).trimEnd('0').trimEnd('.')} Qty). Delete karne se pehle stock doosre godown me transfer karein.",
                            fontSize = 12.5.sp,
                            color = TextDark
                        )
                        activeStockEntries.take(5).forEach { (itm, qty) ->
                            val qStr = if (qty % 1.0 == 0.0) "%.0f".format(Locale.US, qty) else "%.2f".format(Locale.US, qty).trimEnd('0').trimEnd('.')
                            Text("• ${itm.name}: $qStr ${itm.unit}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = if (qty < 0.0) SaleRed else BrandBlue)
                        }
                        if (activeStockEntries.size > 5) {
                            Text("+ ${activeStockEntries.size - 5} more item(s)", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                },
                confirmButton = {
                    if (godowns.size >= 2 && items.isNotEmpty()) {
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                            onClick = {
                                deletingGodown = null
                                showGodownTransfer = true
                            }
                        ) { Text("Transfer Stock") }
                    } else {
                        TextButton(onClick = { deletingGodown = null }) { Text("OK") }
                    }
                },
                dismissButton = {
                    if (godowns.size >= 2 && items.isNotEmpty()) {
                        TextButton(onClick = { deletingGodown = null }) { Text("Close") }
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { deletingGodown = null },
                title = { Text("Delete Godown: ${g.name}?", fontWeight = FontWeight.Bold, color = SaleRed) },
                text = { Text("Is godown me koi active stock nahi hai. Kya aap ise delete karna chahte hain?") },
                confirmButton = {
                    Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                        scope.launch(Dispatchers.IO) {
                            try {
                                val liveActive = AccountingEngine.findGodownActiveStockItems(dao.getItemsForFirm(firmId), g.name)
                                if (liveActive.isNotEmpty()) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Delete blocked: ${liveActive.size} item(s) still have stock in ${g.name}", Toast.LENGTH_LONG).show()
                                    }
                                } else {
                                    dao.deleteGodown(g)
                                    AppPrefs.recordAuditLog(context, firmId, "DELETE", "Godown", "", g.name, 0.0, 0.0, "Location: ${g.location.ifBlank { "-" }}")
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Godown \"${g.name}\" deleted", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Godown delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        deletingGodown = null
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { deletingGodown = null }) { Text("Cancel") } }
            )
        }
    }

    if (showGodownTransfer && godowns.size >= 2 && items.isNotEmpty()) {
        var selItem by remember { mutableStateOf(items.first()) }
        var itemExp by remember { mutableStateOf(false) }
        var fromG by remember { mutableStateOf(godowns.first()) }
        var toG by remember { mutableStateOf(godowns.last()) }
        var fromExp by remember { mutableStateOf(false) }
        var toExp by remember { mutableStateOf(false) }
        var qtyText by remember { mutableStateOf("1") }

        AlertDialog(
            onDismissRequest = { showGodownTransfer = false },
            title = { Text("Godown Stock Transfer", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(expanded = itemExp, onExpandedChange = { itemExp = !itemExp }) {
                        OutlinedTextField(
                            value = "${selItem.name} (Stk: ${selItem.stock})",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Item") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = itemExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = itemExp, onDismissRequest = { itemExp = false }) {
                            items.forEach { it ->
                                DropdownMenuItem(text = { Text(it.name) }, onClick = { selItem = it; itemExp = false })
                            }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = fromExp, onExpandedChange = { fromExp = !fromExp }) {
                        OutlinedTextField(value = fromG.name, onValueChange = {}, readOnly = true, label = { Text("From Godown") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fromExp) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = fromExp, onDismissRequest = { fromExp = false }) {
                            godowns.forEach { g -> DropdownMenuItem(text = { Text(g.name) }, onClick = { fromG = g; fromExp = false }) }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = toExp, onExpandedChange = { toExp = !toExp }) {
                        OutlinedTextField(value = toG.name, onValueChange = {}, readOnly = true, label = { Text("To Godown") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = toExp) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = toExp, onDismissRequest = { toExp = false }) {
                            godowns.forEach { g -> DropdownMenuItem(text = { Text(g.name) }, onClick = { toG = g; toExp = false }) }
                        }
                    }
                    val defGdnName = godowns.firstOrNull()?.name.orEmpty()
                    val availFromG = AccountingEngine.computeAvailableGodownStock(
                        selItem.godownStocksJson, selItem.stock, fromG.name, defGdnName
                    )
                    Text(
                        "Available in ${fromG.name}: ${AccountingEngine.formatQtyCompact4(availFromG)} ${selItem.unit}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (availFromG <= 0.0) SaleRed else SuccessGreen
                    )
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it }, label = { Text("Transfer Qty (${selItem.unit})") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (AppPrefs.isDateLocked(context, firmId, today)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val q = AccountingEngine.parseFiniteDoubleOrNull(qtyText)
                    if (q == null || q <= 0.0) {
                        Toast.makeText(context, "Valid Transfer Qty (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (fromG.id == toG.id) {
                        Toast.makeText(context, "From aur To godown alag select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val defGdnName = godowns.firstOrNull()?.name.orEmpty()
                    val availFromG = AccountingEngine.computeAvailableGodownStock(
                        selItem.godownStocksJson, selItem.stock, fromG.name, defGdnName
                    )
                    if (q > availFromG + 0.0001) {
                        pendingLowGodownXfer = Triple(selItem, fromG.name to toG.name, q to availFromG)
                        return@Button
                    }
                    scope.launch(Dispatchers.IO) {
                        try {
                            AccountingEngine.createGodownTransfer(db, firmId, selItem, fromG.name, toG.name, q, today)
                            AppPrefs.recordAuditLog(context, firmId, "EDIT", "Godown Transfer", "", "${fromG.name} → ${toG.name}", 0.0, q, "Item: ${selItem.name} • Qty: $q ${selItem.unit} • Date: $today")
                            withContext(Dispatchers.Main) {
                                showGodownTransfer = false
                                Toast.makeText(context, "Transferred $q ${selItem.unit} to ${toG.name}", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Transfer failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Transfer") }
            },
            dismissButton = { TextButton(onClick = { showGodownTransfer = false }) { Text("Cancel") } }
        )
    }

    pendingLowGodownXfer?.let { (xItem, route, qtys) ->
        val (fromName, toName) = route
        val (reqQty, availQty) = qtys
        val afterQty = availQty - reqQty
        AlertDialog(
            onDismissRequest = { pendingLowGodownXfer = null },
            title = { Text("Low Stock in $fromName", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Text(
                    "${xItem.name}: $fromName me sirf ${AccountingEngine.formatQtyCompact4(availQty)} ${xItem.unit} available hai. ${AccountingEngine.formatQtyCompact4(reqQty)} ${xItem.unit} transfer karne par $fromName ka stock ${AccountingEngine.formatQtyCompact4(afterQty)} ho jayega. Continue karein?"
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = WarningOrange),
                    onClick = {
                        pendingLowGodownXfer = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                AccountingEngine.createGodownTransfer(db, firmId, xItem, fromName, toName, reqQty, today)
                                AppPrefs.recordAuditLog(context, firmId, "EDIT", "Godown Transfer", "", "$fromName → $toName", 0.0, reqQty, "Item: ${xItem.name} • Qty: $reqQty ${xItem.unit} • LowStockOverride • Date: $today")
                                withContext(Dispatchers.Main) {
                                    showGodownTransfer = false
                                    Toast.makeText(context, "Transferred $reqQty ${xItem.unit} to $toName", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Transfer failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Transfer Anyway") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLowGodownXfer = null }) { Text("Cancel") }
            }
        )
    }
}
