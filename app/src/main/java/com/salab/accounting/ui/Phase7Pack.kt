package com.salab.accounting.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun SizeStockMatrixDialog(
    item: ItemEntity,
    onDismiss: () -> Unit,
    onSave: (ItemEntity) -> Unit
) {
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
                        if (newSizeName.isNotBlank()) {
                            varStocks.add(SizeVariant(name = newSizeName.trim(), stock = 0.0, rate = item.saleRate))
                            newSizeName = ""
                        }
                    }) { Text("+") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val total = varStocks.sumOf { it.stock }
                val json = if (initialVars.isNotEmpty() || varStocks.size > 1 || varStocks.firstOrNull()?.name != "Standard")
                    variantsToJson(varStocks) else item.variantsJson
                onSave(item.copy(stock = total, variantsJson = json))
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
    dao: AppDao,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showGodownTransfer by remember { mutableStateOf(false) }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    var section by remember { mutableStateOf("cheques") }
    var showDialog by remember { mutableStateOf(false) }

    var f1 by remember { mutableStateOf("") }
    var f2 by remember { mutableStateOf("") }
    var f3 by remember { mutableStateOf("") }
    var f4 by remember { mutableStateOf("") }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                title = { Text("Cheques, Loans & Godowns", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (section == "godowns" && godowns.size >= 2 && items.isNotEmpty()) {
                        TextButton(onClick = { showGodownTransfer = true }) {
                            Text("Transfer", color = SuccessGreen, fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { f1 = ""; f2 = ""; f3 = ""; f4 = ""; showDialog = true }) {
                        Text("+ Add", color = BrandBlue, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("cheques" to "Cheques", "loans" to "Loans", "assets" to "Assets", "godowns" to "Godowns").forEach { (k, lbl) ->
                    FilterChip(selected = section == k, onClick = { section = k }, label = { Text(lbl, fontSize = 11.sp) })
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (section) {
                    "cheques" -> items(cheques) { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(
                                    "${c.partyName} (${c.type})",
                                    "Chq #${c.chequeNo} • ${c.date}",
                                    "₹ %.2f".format(c.amount),
                                    c.status,
                                    if (c.status == "Cleared") SuccessGreen else if (c.status == "Bounced") SaleRed else WarningOrange
                                )
                            }
                            if (c.status == "Pending") {
                                IconButton(onClick = {
                                    scope.launch(Dispatchers.IO) { dao.insertCheque(c.copy(status = "Cleared")) }
                                    Toast.makeText(context, "Cheque Marked Cleared", Toast.LENGTH_SHORT).show()
                                }) { Icon(Icons.Default.CheckCircle, null, tint = SuccessGreen) }
                            }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { dao.deleteCheque(c) } }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }
                    "loans" -> items(loans) { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(l.title, "${l.lender} • ${l.rate}%", "₹ %.2f".format(l.balance), "Loan Bal", SaleRed)
                            }
                            TextButton(onClick = {
                                val emi = (l.balance * 0.1).coerceAtLeast(1000.0).coerceAtMost(l.balance)
                                if (emi > 0) {
                                    scope.launch(Dispatchers.IO) {
                                        dao.insertLoan(l.copy(balance = (l.balance - emi).coerceAtLeast(0.0)))
                                        dao.insertTxn(
                                            TxnEntity(
                                                id = System.currentTimeMillis(),
                                                firmId = firmId,
                                                type = "Expense",
                                                date = today,
                                                partyName = "Loan EMI: ${l.title}",
                                                total = emi,
                                                paidAmt = emi,
                                                payMode = "Bank / UPI"
                                            )
                                        )
                                    }
                                    Toast.makeText(context, "EMI ₹%.0f Paid!".format(emi), Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("Pay EMI", fontSize = 11.sp, color = BrandBlue) }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { dao.deleteLoan(l) } }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }
                    "assets" -> items(assets) { a ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(a.name, "${a.category} • ${a.date}", "₹ %.2f".format(a.value), "Asset", SuccessGreen)
                            }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { dao.deleteAsset(a) } }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }
                    else -> items(godowns) { g ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ListCard(g.name, g.location.ifBlank { "Godown" }, "Active", "Store", BrandBlue)
                            }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { dao.deleteGodown(g) } }) {
                                Icon(Icons.Default.Delete, null, tint = SaleRed)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Add ${section.replaceFirstChar { it.uppercase() }}") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (section) {
                        "cheques" -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Party Name *") })
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Cheque No") })
                            OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Amount (₹)") })
                            OutlinedTextField(value = f4, onValueChange = { f4 = it }, label = { Text("Received / Issued") })
                        }
                        "loans" -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Loan Title *") })
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Lender / Bank") })
                            OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Balance (₹)") })
                            OutlinedTextField(value = f4, onValueChange = { f4 = it }, label = { Text("Interest %") })
                        }
                        "assets" -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Asset Name *") })
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Category") })
                            OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("Value (₹)") })
                        }
                        else -> {
                            OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("Godown Name *") })
                            OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("Location") })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (f1.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            when (section) {
                                "cheques" -> dao.insertCheque(
                                    ChequeEntity(System.currentTimeMillis(), firmId, f1.trim(), chequeNo = f2.trim(), amount = f3.toDoubleOrNull() ?: 0.0, date = today, type = f4.ifBlank { "Received" })
                                )
                                "loans" -> dao.insertLoan(
                                    LoanEntity(System.currentTimeMillis(), firmId, f1.trim(), lender = f2.trim(), principal = f3.toDoubleOrNull() ?: 0.0, balance = f3.toDoubleOrNull() ?: 0.0, rate = f4.toDoubleOrNull() ?: 0.0, date = today)
                                )
                                "assets" -> dao.insertAsset(
                                    AssetEntity(System.currentTimeMillis(), firmId, f1.trim(), category = f2.ifBlank { "Equipment" }, value = f3.toDoubleOrNull() ?: 0.0, date = today)
                                )
                                else -> dao.insertGodown(
                                    GodownEntity(System.currentTimeMillis(), firmId, f1.trim(), location = f2.trim())
                                )
                            }
                        }
                        showDialog = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }

    if (showGodownTransfer && godowns.size >= 2 && items.isNotEmpty()) {
        var selItem by remember { mutableStateOf(items.first()) }
        var itemExp by remember { mutableStateOf(false) }
        var fromG by remember { mutableStateOf(godowns.first()) }
        var toG by remember { mutableStateOf(godowns.last()) }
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
                    Text("From: ${fromG.name} → To: ${toG.name}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            val tmp = fromG; fromG = toG; toG = tmp
                        }) { Text("Swap Godowns", fontSize = 11.sp) }
                    }
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it }, label = { Text("Transfer Qty (${selItem.unit})") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val q = qtyText.toDoubleOrNull() ?: 0.0
                    if (q > 0 && fromG.id != toG.id) {
                        scope.launch(Dispatchers.IO) {
                            val mapType = object : TypeToken<MutableMap<String, Double>>() {}.type
                            val gMap: MutableMap<String, Double> = try {
                                Gson().fromJson(selItem.godownStocksJson, mapType) ?: mutableMapOf()
                            } catch (_: Exception) { mutableMapOf() }
                            gMap[fromG.name] = ((gMap[fromG.name] ?: selItem.stock) - q).coerceAtLeast(0.0)
                            gMap[toG.name] = (gMap[toG.name] ?: 0.0) + q
                            dao.insertItem(selItem.copy(godownStocksJson = Gson().toJson(gMap)))
                            dao.insertTxn(
                                TxnEntity(
                                    id = System.currentTimeMillis(),
                                    firmId = firmId,
                                    type = "Godown Transfer",
                                    date = today,
                                    partyName = "${fromG.name} → ${toG.name}",
                                    total = q,
                                    paidAmt = 0.0,
                                    balDue = 0.0,
                                    payMode = "Stock",
                                    note = "${selItem.name}: $q ${selItem.unit}"
                                )
                            )
                        }
                        Toast.makeText(context, "Transferred $q ${selItem.unit} to ${toG.name}", Toast.LENGTH_SHORT).show()
                        showGodownTransfer = false
                    }
                }) { Text("Transfer") }
            },
            dismissButton = { TextButton(onClick = { showGodownTransfer = false }) { Text("Cancel") } }
        )
    }
}
