package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
fun FirmSettingsDialog(
    firm: FirmEntity,
    onDismiss: () -> Unit,
    onSave: (FirmEntity) -> Unit
) {
    var name by remember { mutableStateOf(firm.name) }
    var gstin by remember { mutableStateOf(firm.gstin) }
    var phone by remember { mutableStateOf(firm.phone) }
    var addr by remember { mutableStateOf(firm.addr) }
    var bank by remember { mutableStateOf(firm.bank) }
    var upi by remember { mutableStateOf(firm.upi) }
    var prefix by remember { mutableStateOf(firm.invPrefix) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Firm Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Firm Name *") }, singleLine = true)
                OutlinedTextField(value = gstin, onValueChange = { gstin = it }, label = { Text("GSTIN") }, singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
                OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") })
                OutlinedTextField(value = bank, onValueChange = { bank = it }, label = { Text("Bank Name") }, singleLine = true)
                OutlinedTextField(value = upi, onValueChange = { upi = it }, label = { Text("UPI ID") }, singleLine = true)
                OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Invoice Prefix") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            firm.copy(
                                name = name.trim(),
                                gstin = gstin.trim().uppercase(),
                                phone = phone.trim(),
                                addr = addr.trim(),
                                bank = bank.trim(),
                                upi = upi.trim(),
                                invPrefix = prefix.trim()
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailEditSheet(
    firm: FirmEntity,
    txn: TxnEntity,
    dao: AppDao,
    partyShipAddr: String = "",
    onEditFullItems: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var no by remember { mutableStateOf(txn.no) }
    var date by remember { mutableStateOf(txn.date) }
    var totalText by remember { mutableStateOf(txn.total.toString()) }
    var paidText by remember { mutableStateOf(txn.paidAmt.toString()) }
    var payMode by remember { mutableStateOf(txn.payMode) }
    var note by remember { mutableStateOf(txn.note) }
    var confirmDelete by remember { mutableStateOf(false) }
    var includeBankSign by remember { mutableStateOf(true) }
    var pdfTemplate by remember { mutableStateOf("Classic") }

    suspend fun rollbackTxn(old: TxnEntity) {
        val party = if (old.partyId != 0L) dao.getPartyById(old.partyId) else null
        if (party != null) {
            val revBal = when (old.type) {
                "Sale", "Delivery Challan" -> party.bal - old.balDue
                "Purchase" -> party.bal + old.balDue
                "Payment-In" -> party.bal + old.total
                "Payment-Out" -> party.bal - old.total
                "Sale Return" -> party.bal + old.total
                "Purchase Return" -> party.bal - old.total
                else -> party.bal
            }
            dao.insertParty(party.copy(bal = revBal))
        }
        val lines: List<BillLine> = try {
            val t = object : TypeToken<List<BillLine>>() {}.type
            Gson().fromJson(old.itemsJson, t) ?: emptyList()
        } catch (_: Exception) { emptyList() }
        lines.forEach { l ->
            val item = dao.getItemById(l.itemId)
            if (item != null) {
                val revStock = when (old.type) {
                    "Sale", "Delivery Challan", "Purchase Return" -> item.stock + l.qty
                    "Purchase", "Sale Return" -> item.stock - l.qty
                    else -> item.stock
                }
                dao.insertItem(item.copy(stock = revStock))
            }
        }
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                title = { Text("${txn.type} #${txn.no}", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = { NativeExportUtils.generateThermalReceiptPdf(context, firm, txn) }) {
                        Icon(Icons.Default.Receipt, contentDescription = "Thermal 80mm", tint = SuccessGreen)
                    }
                    IconButton(onClick = { NativeExportUtils.generateInvoicePdf(context, firm, txn, includeBankSign, partyShipAddr, pdfTemplate) }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF", tint = BrandBlue)
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Party: ${txn.partyName.ifBlank { txn.type }}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    OutlinedTextField(value = no, onValueChange = { no = it }, label = { Text("Voucher / Bill No") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = totalText, onValueChange = { totalText = it }, label = { Text("Total (₹)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = paidText, onValueChange = { paidText = it }, label = { Text("Paid (₹)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Cash", "Bank / UPI", "Cheque").forEach { m ->
                            FilterChip(selected = payMode == m, onClick = { payMode = m }, label = { Text(m, fontSize = 11.sp) })
                        }
                    }
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note / Reference") }, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = includeBankSign, onClick = { includeBankSign = !includeBankSign }, label = { Text(if (includeBankSign) "Bank/Sign ON" else "Clean PDF", fontSize = 11.sp) })
                        listOf("Classic", "Tally", "Compact").forEach { tpl ->
                            FilterChip(selected = pdfTemplate == tpl, onClick = { pdfTemplate = tpl }, label = { Text(tpl, fontSize = 10.sp) })
                        }
                    }
                }
            }

            if (onEditFullItems != null && txn.type in listOf("Sale", "Purchase", "Sale Return", "Purchase Return", "Delivery Challan")) {
                OutlinedButton(
                    onClick = onEditFullItems,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Edit, null, tint = BrandBlue)
                    Spacer(Modifier.width(6.dp))
                    Text("Edit Bill Items / Qty / Sizes", fontWeight = FontWeight.Bold, color = BrandBlue)
                }
            }

            if (txn.type == "Delivery Challan" || txn.type == "Quotation") {
                OutlinedButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            val convertedNo = if (firm.invPrefix.isNotBlank()) "${firm.invPrefix}${txn.no}" else txn.no
                            dao.insertTxn(txn.copy(type = "Sale", no = convertedNo, note = (txn.note + " [Converted from ${txn.type}]").trim()))
                        }
                        Toast.makeText(context, "Converted to Sale Invoice!", Toast.LENGTH_SHORT).show()
                        onBack()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.SwapHoriz, null, tint = SuccessGreen)
                    Spacer(Modifier.width(6.dp))
                    Text("Convert to Sale Invoice", fontWeight = FontWeight.Bold, color = SuccessGreen)
                }
            }

            Button(
                onClick = {
                    val newTotal = totalText.toDoubleOrNull() ?: txn.total
                    val newPaid = paidText.toDoubleOrNull() ?: txn.paidAmt
                    val newDue = (newTotal - newPaid).coerceAtLeast(0.0)
                    scope.launch(Dispatchers.IO) {
                        rollbackTxn(txn)
                        val updated = txn.copy(no = no.trim(), date = date.trim(), total = newTotal, paidAmt = newPaid, balDue = newDue, payMode = payMode, note = note.trim())
                        dao.insertTxn(updated)
                        val party = if (updated.partyId != 0L) dao.getPartyById(updated.partyId) else null
                        if (party != null) {
                            val applyBal = when (updated.type) {
                                "Sale", "Delivery Challan" -> party.bal + updated.balDue
                                "Purchase" -> party.bal - updated.balDue
                                "Payment-In" -> party.bal - updated.total
                                "Payment-Out" -> party.bal + updated.total
                                "Sale Return" -> party.bal - updated.total
                                "Purchase Return" -> party.bal + updated.total
                                else -> party.bal
                            }
                            dao.insertParty(party.copy(bal = applyBal, lastDate = updated.date))
                        }
                        val lines: List<BillLine> = try {
                            val t = object : TypeToken<List<BillLine>>() {}.type
                            Gson().fromJson(updated.itemsJson, t) ?: emptyList()
                        } catch (_: Exception) { emptyList() }
                        lines.forEach { l ->
                            val item = dao.getItemById(l.itemId)
                            if (item != null) {
                                val applyStock = when (updated.type) {
                                    "Sale", "Delivery Challan", "Purchase Return" -> item.stock - l.qty
                                    "Purchase", "Sale Return" -> item.stock + l.qty
                                    else -> item.stock
                                }
                                dao.insertItem(item.copy(stock = applyStock))
                            }
                        }
                    }
                    Toast.makeText(context, "Transaction Updated & Rolled Back!", Toast.LENGTH_SHORT).show()
                    onBack()
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save Changes & Re-Apply Ledger", fontWeight = FontWeight.Bold) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete & Rollback?") },
            text = { Text("Is voucher ko delete karne par party balance aur stock reverse ho jayega.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        scope.launch(Dispatchers.IO) {
                            rollbackTxn(txn)
                            dao.deleteTxn(txn)
                        }
                        Toast.makeText(context, "Deleted & Rolled Back", Toast.LENGTH_SHORT).show()
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RateCardEditorSheet(
    firm: FirmEntity,
    items: List<ItemEntity>,
    onBack: () -> Unit,
    onSaveItem: (ItemEntity) -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var editingItem by remember { mutableStateOf<ItemEntity?>(null) }
    var wholesaleMode by remember { mutableStateOf(true) }

    val filtered = items.filter { it.name.contains(search, ignoreCase = true) || it.hsn.contains(search, ignoreCase = true) }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                title = { Text("Rate Card Editor", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = { NativeExportUtils.generateRateCardPdf(context, firm, filtered, wholesaleMode) }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF", tint = BrandBlue)
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = wholesaleMode, onClick = { wholesaleMode = true }, label = { Text("Wholesale PDF") })
                FilterChip(selected = !wholesaleMode, onClick = { wholesaleMode = false }, label = { Text("Retail PDF") })
                Spacer(Modifier.weight(1f))
                Text("${filtered.size} Items", fontSize = 12.sp, color = TextMuted)
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search item / HSN...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered) { it ->
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(12.dp),
                        shadowElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable { editingItem = it }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(it.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Unit: ${it.unit} • GST: ${it.gst}% • HSN: ${it.hsn.ifBlank { "-" }}", fontSize = 11.sp, color = TextMuted)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("W: ₹%.2f".format(it.wholeRate), fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.sp)
                                Text("R: ₹%.2f".format(it.saleRate), color = SuccessGreen, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { target ->
        var wholeText by remember { mutableStateOf(target.wholeRate.toString()) }
        var saleText by remember { mutableStateOf(target.saleRate.toString()) }
        var gstText by remember { mutableStateOf(target.gst.toString()) }
        var unitText by remember { mutableStateOf(target.unit) }

        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Edit Rate: ${target.name}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = wholeText, onValueChange = { wholeText = it }, label = { Text("Wholesale Rate (₹)") }, singleLine = true)
                    OutlinedTextField(value = saleText, onValueChange = { saleText = it }, label = { Text("Retail Sale Rate (₹)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = gstText, onValueChange = { gstText = it }, label = { Text("GST %") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = unitText, onValueChange = { unitText = it }, label = { Text("Pack/Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveItem(
                        target.copy(
                            wholeRate = wholeText.toDoubleOrNull() ?: target.wholeRate,
                            saleRate = saleText.toDoubleOrNull() ?: target.saleRate,
                            gst = gstText.toDoubleOrNull() ?: target.gst,
                            unit = unitText.trim().ifBlank { target.unit }
                        )
                    )
                    editingItem = null
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { editingItem = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankingCashDeskSheet(
    firmId: Long,
    banks: List<BankEntity>,
    txns: List<TxnEntity>,
    parties: List<PartyEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    dao: AppDao,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("banks") }
    var showAddBank by remember { mutableStateOf(false) }
    var showCashAdjust by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var showBankTransfer by remember { mutableStateOf(false) }

    val cashBalance = txns.filter { it.payMode == "Cash" }.sumOf {
        when (it.type) {
            "Sale", "Payment-In" -> it.paidAmt.coerceAtLeast(if (it.type == "Payment-In") it.total else 0.0)
            "Purchase", "Payment-Out", "Expense" -> -it.paidAmt.coerceAtLeast(if (it.type != "Sale") it.total else 0.0)
            else -> 0.0
        }
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                title = { Text("Bank, Cash & Desk", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    TextButton(onClick = { showAddBank = true }) { Text("+ Bank", color = BrandBlue, fontWeight = FontWeight.Bold) }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), shadowElevation = 2.dp) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Cash in Hand (Est.)", fontSize = 12.sp, color = TextMuted, maxLines = 1)
                        Text("₹ %.2f".format(cashBalance), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = SuccessGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { showCashAdjust = true }) { Text("Adjust") }
                        Button(onClick = { if (banks.isNotEmpty()) showBankTransfer = true else showTransfer = true }) { Text("Transfer") }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("banks" to "Banks", "cheques" to "Cheques", "loans" to "Loans", "godowns" to "Godowns").forEach { (k, lbl) ->
                    FilterChip(selected = tab == k, onClick = { tab = k }, label = { Text(lbl, fontSize = 11.sp) })
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (tab) {
                    "banks" -> items(banks) { b ->
                        val bankNet = txns.filter { it.payMode == "Bank / UPI" || it.bankName.equals(b.name, ignoreCase = true) }.sumOf { t ->
                            when {
                                t.type == "Bank Transfer" && t.partyName.endsWith("→ ${b.name}") -> t.total
                                t.type == "Bank Transfer" && t.partyName.startsWith("${b.name} →") -> -t.total
                                t.bankName.equals(b.name, ignoreCase = true) && (t.type == "Sale" || t.type == "Payment-In") -> t.paidAmt
                                t.bankName.equals(b.name, ignoreCase = true) && (t.type == "Purchase" || t.type == "Payment-Out" || t.type == "Expense") -> -t.paidAmt
                                else -> 0.0
                            }
                        }
                        val liveBal = b.opening + bankNet
                        ListCard(title = b.name, sub = "A/C: ${b.ac.ifBlank { "-" }} • Op: ₹%.0f".format(b.opening), amount = "₹ %.2f".format(liveBal), tag = "Live Bal", amtColor = if (liveBal >= 0) SuccessGreen else SaleRed)
                    }
                    "cheques" -> items(cheques) { c ->
                        ListCard(title = "${c.partyName} (${c.type})", sub = "Chq #${c.chequeNo} • ${c.date}", amount = "₹ %.2f".format(c.amount), tag = c.status, amtColor = WarningOrange)
                    }
                    "loans" -> items(loans) { l ->
                        ListCard(title = l.title, sub = "${l.lender} • ${l.rate}%", amount = "₹ %.2f".format(l.balance), tag = "Balance", amtColor = SaleRed)
                    }
                    else -> items(godowns) { g ->
                        ListCard(title = g.name, sub = g.location.ifBlank { "Main Location" }, amount = "Godown", tag = "Active", amtColor = BrandBlue)
                    }
                }
            }
        }
    }

    if (showAddBank) {
        var bName by remember { mutableStateOf("") }
        var ac by remember { mutableStateOf("") }
        var opening by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { showAddBank = false },
            title = { Text("Add Bank Account") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Bank Name *") })
                    OutlinedTextField(value = ac, onValueChange = { ac = it }, label = { Text("Account No") })
                    OutlinedTextField(value = opening, onValueChange = { opening = it }, label = { Text("Opening Balance") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (bName.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            dao.insertBank(BankEntity(id = System.currentTimeMillis(), firmId = firmId, name = bName.trim(), ac = ac.trim(), opening = opening.toDoubleOrNull() ?: 0.0))
                        }
                        showAddBank = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddBank = false }) { Text("Cancel") } }
        )
    }

    if (showCashAdjust) {
        var amtText by remember { mutableStateOf("") }
        var isAdd by remember { mutableStateOf(true) }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        AlertDialog(
            onDismissRequest = { showCashAdjust = false },
            title = { Text("Adjust Cash Balance") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Add Cash") })
                        FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Reduce") })
                    }
                    OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Amount (₹)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        scope.launch(Dispatchers.IO) {
                            dao.insertTxn(
                                TxnEntity(
                                    id = System.currentTimeMillis(),
                                    firmId = firmId,
                                    type = if (isAdd) "Payment-In" else "Expense",
                                    date = today,
                                    partyName = if (isAdd) "Cash Adjust (+)" else "Cash Adjust (-)",
                                    total = amt,
                                    paidAmt = amt,
                                    payMode = "Cash"
                                )
                            )
                        }
                        showCashAdjust = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCashAdjust = false }) { Text("Cancel") } }
        )
    }

    if (showBankTransfer && banks.isNotEmpty()) {
        var targetBank by remember { mutableStateOf(banks.first()) }
        var isDeposit by remember { mutableStateOf(true) }
        var amtText by remember { mutableStateOf("") }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        AlertDialog(
            onDismissRequest = { showBankTransfer = false },
            title = { Text("Cash ↔ Bank Transfer") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = isDeposit, onClick = { isDeposit = true }, label = { Text("Cash → Bank") })
                        FilterChip(selected = !isDeposit, onClick = { isDeposit = false }, label = { Text("Bank → Cash") })
                    }
                    Text("Bank: ${targetBank.name}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                    OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Amount (₹)") }, singleLine = true)
                    if (parties.size >= 2) {
                        TextButton(onClick = { showBankTransfer = false; showTransfer = true }) { Text("Or Party-to-Party Transfer →", fontSize = 11.sp) }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        scope.launch(Dispatchers.IO) {
                            dao.insertTxn(
                                TxnEntity(
                                    id = System.currentTimeMillis(),
                                    firmId = firmId,
                                    type = "Bank Transfer",
                                    date = today,
                                    partyName = if (isDeposit) "Cash → ${targetBank.name}" else "${targetBank.name} → Cash",
                                    total = amt,
                                    paidAmt = amt,
                                    payMode = "Cash",
                                    bankName = targetBank.name
                                )
                            )
                        }
                        showBankTransfer = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBankTransfer = false }) { Text("Cancel") } }
        )
    }

    if (showTransfer && parties.size >= 2) {
        var fromP by remember { mutableStateOf(parties.first()) }
        var toP by remember { mutableStateOf(parties.last()) }
        var amtText by remember { mutableStateOf("") }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        AlertDialog(
            onDismissRequest = { showTransfer = false },
            title = { Text("Party-to-Party Balance Transfer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("From: ${fromP.name} → To: ${toP.name}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Transfer Amount (₹)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0 && fromP.id != toP.id) {
                        scope.launch(Dispatchers.IO) {
                            dao.insertParty(fromP.copy(bal = fromP.bal - amt, lastDate = today))
                            dao.insertParty(toP.copy(bal = toP.bal + amt, lastDate = today))
                            dao.insertTxn(
                                TxnEntity(
                                    id = System.currentTimeMillis(),
                                    firmId = firmId,
                                    type = "Transfer",
                                    date = today,
                                    partyId = fromP.id,
                                    partyName = "${fromP.name} → ${toP.name}",
                                    total = amt,
                                    paidAmt = amt,
                                    payMode = "Transfer"
                                )
                            )
                        }
                        showTransfer = false
                    }
                }) { Text("Transfer") }
            },
            dismissButton = { TextButton(onClick = { showTransfer = false }) { Text("Cancel") } }
        )
    }
}
