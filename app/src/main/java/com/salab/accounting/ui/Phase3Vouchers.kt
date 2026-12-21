package com.salab.accounting.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

data class BillLine(
    val itemId: Long,
    val name: String,
    val unit: String,
    val qty: Double,
    val rate: Double,
    val gst: Double,
    val taxable: Double,
    val tax: Double,
    val total: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentEntryDialog(
    firmId: Long,
    type: String,
    parties: List<PartyEntity>,
    onDismiss: () -> Unit,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?) -> Unit
) {
    var selectedParty by remember { mutableStateOf(parties.firstOrNull()) }
    var partyExpanded by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Cash") }
    var note by remember { mutableStateOf("") }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(type, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (type != "Expense") {
                    ExposedDropdownMenuBox(
                        expanded = partyExpanded,
                        onExpandedChange = { partyExpanded = !partyExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedParty?.name ?: "Select Party",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Party *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = partyExpanded,
                            onDismissRequest = { partyExpanded = false }
                        ) {
                            parties.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} (₹%.0f)".format(p.bal)) },
                                    onClick = {
                                        selectedParty = p
                                        partyExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₹) *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Cash", "Bank / UPI", "Cheque").forEach { m ->
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m, fontSize = 11.sp) })
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (type == "Expense") "Expense Category / Note" else "Remarks / Ref No.") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (amt > 0 && (type == "Expense" || selectedParty != null)) {
                        val p = selectedParty
                        val updatedParty = if (p != null && type != "Expense") {
                            val delta = if (type == "Payment-In") -amt else amt
                            p.copy(bal = p.bal + delta, lastDate = today)
                        } else null
                        onSave(
                            TxnEntity(
                                id = System.currentTimeMillis(),
                                firmId = firmId,
                                type = type,
                                date = today,
                                partyId = p?.id ?: 0L,
                                partyName = if (type == "Expense") note.ifBlank { "Expense" } else (p?.name ?: ""),
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = mode,
                                note = note.trim()
                            ),
                            updatedParty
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
fun InvoiceEntrySheet(
    firmId: Long,
    type: String,
    nextNo: String,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    onBack: () -> Unit,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?, itemUpdates: List<ItemEntity>) -> Unit
) {
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    var selectedParty by remember { mutableStateOf(parties.firstOrNull()) }
    var partyExpanded by remember { mutableStateOf(false) }
    var invNo by remember { mutableStateOf(nextNo) }
    var paidText by remember { mutableStateOf("") }
    var payMode by remember { mutableStateOf("Cash") }
    var isGstIncl by remember { mutableStateOf(true) }
    val lines = remember { mutableStateListOf<BillLine>() }
    var showAddLine by remember { mutableStateOf(false) }

    val subTotal = lines.sumOf { it.total }
    val taxTotal = lines.sumOf { it.tax }
    val paidAmt = paidText.toDoubleOrNull() ?: 0.0
    val balDue = (subTotal - paidAmt).coerceAtLeast(0.0)

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("$type Invoice", fontWeight = FontWeight.Bold) }
            )
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 8.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Total: ₹ %.2f".format(subTotal), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextDark)
                        Text("GST: ₹ %.2f | Due: ₹ %.2f".format(taxTotal, balDue), fontSize = 11.sp, color = TextMuted)
                    }
                    Button(
                        onClick = {
                            if (lines.isNotEmpty() && selectedParty != null) {
                                val p = selectedParty!!
                                val balDir = if (type == "Sale") 1.0 else -1.0
                                val updatedParty = p.copy(bal = p.bal + (balDir * balDue), lastDate = today)

                                val stockDir = if (type == "Sale") -1.0 else 1.0
                                val itemUpdates = lines.mapNotNull { l ->
                                    val orig = items.find { it.id == l.itemId } ?: return@mapNotNull null
                                    orig.copy(stock = orig.stock + (stockDir * l.qty))
                                }

                                onSave(
                                    TxnEntity(
                                        id = System.currentTimeMillis(),
                                        firmId = firmId,
                                        type = type,
                                        no = invNo.trim(),
                                        date = today,
                                        partyId = p.id,
                                        partyName = p.name,
                                        total = subTotal,
                                        paidAmt = paidAmt,
                                        balDue = balDue,
                                        payMode = payMode,
                                        itemsJson = Gson().toJson(lines)
                                    ),
                                    updatedParty,
                                    itemUpdates
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = if (type == "Sale") SaleRed else BrandBlue),
                        shape = RoundedCornerShape(24.dp)
                    ) { Text("Save Bill", fontWeight = FontWeight.Bold) }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = invNo, onValueChange = { invNo = it }, label = { Text("Bill No") }, singleLine = true, modifier = Modifier.weight(1f))
                FilterChip(
                    selected = isGstIncl,
                    onClick = { isGstIncl = !isGstIncl },
                    label = { Text(if (isGstIncl) "GST Incl" else "GST Excl") },
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
            Spacer(Modifier.height(8.dp))
            ExposedDropdownMenuBox(expanded = partyExpanded, onExpandedChange = { partyExpanded = !partyExpanded }) {
                OutlinedTextField(
                    value = selectedParty?.name ?: "Select Party",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Party / Customer *") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExpanded) },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = partyExpanded, onDismissRequest = { partyExpanded = false }) {
                    parties.forEach { p ->
                        DropdownMenuItem(text = { Text(p.name) }, onClick = { selectedParty = p; partyExpanded = false })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("BILLED ITEMS (${lines.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                Button(onClick = { showAddLine = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Item", fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(lines) { idx, l ->
                    Surface(color = CardWhite, shape = RoundedCornerShape(10.dp), shadowElevation = 1.dp) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(l.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("${l.qty} ${l.unit} x ₹${l.rate} (GST ${l.gst}%)", fontSize = 11.sp, color = TextMuted)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("₹ %.2f".format(l.total), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                IconButton(onClick = { lines.removeAt(idx) }) {
                                    Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = paidText, onValueChange = { paidText = it }, label = { Text("Received / Paid (₹)") }, singleLine = true, modifier = Modifier.weight(1f))
                FilterChip(selected = payMode == "Cash", onClick = { payMode = "Cash" }, label = { Text("Cash") })
                FilterChip(selected = payMode == "Bank / UPI", onClick = { payMode = "Bank / UPI" }, label = { Text("Bank") })
            }
        }
    }

    if (showAddLine && items.isNotEmpty()) {
        var selItem by remember { mutableStateOf(items.first()) }
        var itemExp by remember { mutableStateOf(false) }
        var qtyText by remember { mutableStateOf("1") }
        var rateText by remember { mutableStateOf(if (type == "Sale") selItem.saleRate.toString() else selItem.purchRate.toString()) }
        var amtText by remember { mutableStateOf(rateText) }

        fun recalcAmt(qStr: String, rStr: String) {
            val q = qStr.toDoubleOrNull() ?: 0.0
            val r = rStr.toDoubleOrNull() ?: 0.0
            val base = q * r
            val total = if (isGstIncl) base else base * (1 + selItem.gst / 100.0)
            amtText = "%.2f".format(total)
        }

        fun recalcRate(qStr: String, aStr: String) {
            val q = qStr.toDoubleOrNull() ?: 1.0
            val a = aStr.toDoubleOrNull() ?: 0.0
            if (q > 0) {
                val base = if (isGstIncl) a else a / (1 + selItem.gst / 100.0)
                rateText = "%.2f".format(base / q)
            }
        }

        AlertDialog(
            onDismissRequest = { showAddLine = false },
            title = { Text("Add Item to Bill", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                DropdownMenuItem(
                                    text = { Text("${it.name} — ₹${if (type == "Sale") it.saleRate else it.purchRate}") },
                                    onClick = {
                                        selItem = it
                                        rateText = (if (type == "Sale") it.saleRate else it.purchRate).toString()
                                        recalcAmt(qtyText, rateText)
                                        itemExp = false
                                    }
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it; recalcAmt(it, rateText) },
                            label = { Text("Qty (${selItem.unit})") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = rateText,
                            onValueChange = { rateText = it; recalcAmt(qtyText, it) },
                            label = { Text("Rate (₹)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = amtText,
                        onValueChange = { amtText = it; recalcRate(qtyText, it) },
                        label = { Text("Total Amount (Edit to auto-set Rate)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val q = qtyText.toDoubleOrNull() ?: 0.0
                    val r = rateText.toDoubleOrNull() ?: 0.0
                    if (q > 0) {
                        val base = q * r
                        val taxable = if (isGstIncl) base / (1 + selItem.gst / 100.0) else base
                        val tax = if (isGstIncl) base - taxable else base * (selItem.gst / 100.0)
                        val total = taxable + tax
                        lines.add(BillLine(selItem.id, selItem.name, selItem.unit, q, r, selItem.gst, taxable, tax, total))
                        showAddLine = false
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddLine = false }) { Text("Cancel") } }
        )
    }
}
