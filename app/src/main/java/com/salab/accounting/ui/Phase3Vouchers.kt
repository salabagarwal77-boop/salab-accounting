package com.salab.accounting.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.round

data class BillLine(
    val itemId: Long,
    val name: String,
    val unit: String,
    val qty: Double,
    val rate: Double,
    val gst: Double,
    val taxable: Double,
    val tax: Double,
    val total: Double,
    val variantName: String = "",
    val discountPct: Double = 0.0,
    val discountAmt: Double = 0.0,
    val hsn: String = "",
    val baseQty: Double = 0.0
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
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    firm: FirmEntity,
    type: String,
    nextNo: String,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity> = emptyList(),
    editingTxn: TxnEntity? = null,
    onBack: () -> Unit,
    onQuickAddParty: (PartyEntity) -> Unit,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?, itemUpdates: List<ItemEntity>) -> Unit
) {
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    var selectedParty by remember(parties.size, editingTxn?.id) {
        mutableStateOf(editingTxn?.let { et -> parties.find { it.id == et.partyId } } ?: parties.firstOrNull())
    }
    var partyExpanded by remember { mutableStateOf(false) }
    var invNo by remember(editingTxn?.id) {
        mutableStateOf(editingTxn?.no ?: if (firm.invPrefix.isNotBlank() && type == "Sale") "${firm.invPrefix}$nextNo" else nextNo)
    }
    var billDate by remember(editingTxn?.id) { mutableStateOf(editingTxn?.date?.ifBlank { today } ?: today) }
    var dueDate by remember(editingTxn?.id) { mutableStateOf(editingTxn?.dueDate ?: "") }
    var transport by remember(editingTxn?.id) { mutableStateOf(editingTxn?.transport ?: "") }
    var note by remember(editingTxn?.id) { mutableStateOf(editingTxn?.note ?: "") }
    var extraChargeText by remember(editingTxn?.id) { mutableStateOf(if ((editingTxn?.extraCharge ?: 0.0) != 0.0) editingTxn!!.extraCharge.toString() else "") }
    var paidText by remember(editingTxn?.id) { mutableStateOf(if ((editingTxn?.paidAmt ?: 0.0) > 0.0) editingTxn!!.paidAmt.toString() else "") }
    var payMode by remember(editingTxn?.id) { mutableStateOf(editingTxn?.payMode ?: "Cash") }
    var isGstIncl by remember { mutableStateOf(true) }
    var isWholesaleRate by remember { mutableStateOf(true) }
    var autoRoundOff by remember { mutableStateOf(true) }
    var showMetaFields by remember { mutableStateOf(false) }
    var showQuickPartyDialog by remember { mutableStateOf(false) }

    val lines = remember(editingTxn?.id) {
        mutableStateListOf<BillLine>().apply {
            if (editingTxn != null) {
                try {
                    val lt = object : TypeToken<List<BillLine>>() {}.type
                    val parsed: List<BillLine> = Gson().fromJson(editingTxn.itemsJson, lt) ?: emptyList()
                    addAll(parsed)
                } catch (_: Exception) {}
            }
        }
    }
    var showAddLine by remember { mutableStateOf(false) }
    var editingLineIndex by remember { mutableStateOf<Int?>(null) }

    val firmStateCode = firm.state.take(2)
    val partyStateCode = selectedParty?.state?.take(2) ?: firmStateCode
    val isInterState = firmStateCode.isNotBlank() && partyStateCode.isNotBlank() && firmStateCode != partyStateCode

    val linesTotal = lines.sumOf { it.total }
    val taxTotal = lines.sumOf { it.tax }
    val extraCharge = extraChargeText.toDoubleOrNull() ?: 0.0
    val rawGrandTotal = linesTotal + extraCharge
    val roundedTotal = if (autoRoundOff) round(rawGrandTotal) else rawGrandTotal
    val roundOffVal = roundedTotal - rawGrandTotal
    val paidAmt = paidText.toDoubleOrNull() ?: 0.0
    val balDue = (roundedTotal - paidAmt).coerceAtLeast(0.0)

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("$type Invoice", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    TextButton(onClick = { showMetaFields = !showMetaFields }) {
                        Text(if (showMetaFields) "Hide Extra" else "Date/LR+", fontSize = 12.sp, color = BrandBlue)
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 8.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Total: ₹ %.2f".format(roundedTotal), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val gstLabel = if (isInterState) "IGST: ₹%.2f".format(taxTotal) else "C+S GST: ₹%.2f".format(taxTotal)
                        Text("$gstLabel | Due: ₹%.2f".format(balDue), fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            if (lines.isNotEmpty() && selectedParty != null) {
                                val p = selectedParty!!
                                val balDelta = when (type) {
                                    "Sale", "Delivery Challan" -> balDue
                                    "Purchase" -> -balDue
                                    "Sale Return" -> -roundedTotal
                                    "Purchase Return" -> roundedTotal
                                    else -> 0.0
                                }
                                val updatedParty = p.copy(bal = p.bal + balDelta, lastDate = billDate.ifBlank { today })

                                val stockDir = when (type) {
                                    "Sale", "Delivery Challan", "Purchase Return" -> -1.0
                                    "Purchase", "Sale Return" -> 1.0
                                    else -> 0.0
                                }
                                val itemMap = items.associateBy { it.id }.toMutableMap()
                                lines.forEach { l ->
                                    val orig = itemMap[l.itemId] ?: return@forEach
                                    val qtyInPrimary = if (l.baseQty > 0.0) l.baseQty else l.qty
                                    if (l.variantName.isNotBlank()) {
                                        val vars = parseVariants(orig.variantsJson).map { v ->
                                            if (v.name.equals(l.variantName, ignoreCase = true)) {
                                                v.copy(stock = v.stock + (stockDir * qtyInPrimary))
                                            } else v
                                        }
                                        val newTotalStock = vars.sumOf { it.stock }
                                        itemMap[l.itemId] = orig.copy(stock = newTotalStock, variantsJson = variantsToJson(vars))
                                    } else {
                                        itemMap[l.itemId] = orig.copy(stock = orig.stock + (stockDir * qtyInPrimary))
                                    }
                                }
                                val itemUpdates = lines.map { it.itemId }.distinct().mapNotNull { itemMap[it] }

                                onSave(
                                    TxnEntity(
                                        id = editingTxn?.id ?: System.currentTimeMillis(),
                                        firmId = firm.id,
                                        type = type,
                                        no = invNo.trim(),
                                        date = billDate.ifBlank { today },
                                        partyId = p.id,
                                        partyName = p.name,
                                        total = roundedTotal,
                                        paidAmt = paidAmt,
                                        balDue = balDue,
                                        payMode = payMode,
                                        note = note.trim(),
                                        itemsJson = Gson().toJson(lines),
                                        dueDate = dueDate.trim(),
                                        transport = transport.trim(),
                                        extraCharge = extraCharge,
                                        roundOff = roundOffVal,
                                        isInterState = isInterState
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
        val creditExceeded = selectedParty != null && selectedParty!!.creditLimit > 0 && type == "Sale" && (selectedParty!!.bal + balDue) > selectedParty!!.creditLimit
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = invNo,
                    onValueChange = { invNo = it },
                    label = { Text("Bill No") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = isGstIncl,
                        onClick = { isGstIncl = !isGstIncl },
                        label = { Text(if (isGstIncl) "GST Incl" else "GST Excl", fontSize = 11.sp) }
                    )
                    if (type.startsWith("Sale") || type == "Delivery Challan") {
                        FilterChip(
                            selected = isWholesaleRate,
                            onClick = { isWholesaleRate = !isWholesaleRate },
                            label = { Text(if (isWholesaleRate) "Wholesale" else "Retail", fontSize = 11.sp) }
                        )
                    }
                    FilterChip(
                        selected = autoRoundOff,
                        onClick = { autoRoundOff = !autoRoundOff },
                        label = { Text(if (autoRoundOff) "Round-Off ON" else "Exact", fontSize = 11.sp) }
                    )
                }
            }

            if (showMetaFields) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = billDate, onValueChange = { billDate = it }, label = { Text("Bill Date") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = dueDate, onValueChange = { dueDate = it }, label = { Text("Due Date") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = transport, onValueChange = { transport = it }, label = { Text("Transport / LR") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExposedDropdownMenuBox(
                        expanded = partyExpanded,
                        onExpandedChange = { partyExpanded = !partyExpanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedParty?.name ?: "Select Party",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Party * (${if (isInterState) "IGST" else "CGST+SGST"})", maxLines = 1) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = partyExpanded, onDismissRequest = { partyExpanded = false }) {
                            parties.forEach { p ->
                                DropdownMenuItem(text = { Text("${p.name} (${p.state.take(2)})", maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = { selectedParty = p; partyExpanded = false })
                            }
                        }
                    }
                    IconButton(onClick = { showQuickPartyDialog = true }) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Quick Add Party", tint = BrandBlue)
                    }
                }
            }

            if (creditExceeded) {
                item {
                    Surface(color = Color(0xFFFEE2E2), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Credit Limit Alert: New balance ₹%.0f exceeds limit ₹%.0f!".format(selectedParty!!.bal + balDue, selectedParty!!.creditLimit),
                            color = SaleRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ITEMS (${lines.size}) • Tap to edit", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { editingLineIndex = null; showAddLine = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Item", fontSize = 12.sp)
                    }
                }
            }

            if (lines.isEmpty()) {
                item {
                    Surface(color = CardWhite, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(20.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi koi item add nahi hai — 'Add Item' tap karein", fontSize = 12.sp, color = TextMuted)
                        }
                    }
                }
            } else {
                itemsIndexed(lines) { idx, l ->
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(10.dp),
                        shadowElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable {
                            editingLineIndex = idx
                            showAddLine = true
                        }
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(l.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val discText = if (l.discountPct > 0) " • Disc ${l.discountPct}%" else ""
                                Text("${l.qty} ${l.unit} x ₹${l.rate} (GST ${l.gst}%$discText)", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("₹ %.2f".format(l.total), fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false)
                                IconButton(modifier = Modifier.size(34.dp), onClick = { lines.removeAt(idx) }) {
                                    Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = extraChargeText,
                    onValueChange = { extraChargeText = it },
                    label = { Text("Packing / Freight Charge (₹)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = paidText,
                        onValueChange = { paidText = it },
                        label = { Text("Received / Paid (₹)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Cash", "Bank / UPI", "Cheque").forEach { m ->
                            FilterChip(selected = payMode == m, onClick = { payMode = m }, label = { Text(m, fontSize = 11.sp) })
                        }
                    }
                }
            }
        }
    }

    if (showQuickPartyDialog) {
        AddEditPartyDialog(
            firmId = firm.id,
            existing = null,
            onDismiss = { showQuickPartyDialog = false },
            onSave = { newParty ->
                onQuickAddParty(newParty)
                selectedParty = newParty
                showQuickPartyDialog = false
            }
        )
    }

    if (showAddLine && items.isNotEmpty()) {
        val existingLine = editingLineIndex?.let { lines.getOrNull(it) }
        val initialItem = existingLine?.let { el -> items.find { it.id == el.itemId } } ?: items.first()

        fun findLastPartyRate(itemId: Long): Double? {
            val pid = selectedParty?.id ?: return null
            val lineType = object : TypeToken<List<BillLine>>() {}.type
            txns.filter { it.partyId == pid && it.type == type }.forEach { t ->
                val ls: List<BillLine> = try { Gson().fromJson(t.itemsJson, lineType) ?: emptyList() } catch (_: Exception) { emptyList() }
                val match = ls.find { it.itemId == itemId }
                if (match != null && match.rate > 0) return match.rate
            }
            return null
        }

        fun defaultRateFor(it: ItemEntity): Double {
            val lastRate = findLastPartyRate(it.id)
            if (lastRate != null) return lastRate
            return if (type.startsWith("Sale") || type == "Delivery Challan") {
                if (isWholesaleRate && it.wholeRate > 0) it.wholeRate else it.saleRate
            } else {
                it.purchRate
            }
        }

        var selItem by remember(editingLineIndex) { mutableStateOf(initialItem) }
        var itemExp by remember { mutableStateOf(false) }
        val itemVars = remember(selItem.id) { parseVariants(selItem.variantsJson) }
        var selVariant by remember(selItem.id, editingLineIndex) {
            mutableStateOf(existingLine?.variantName ?: itemVars.firstOrNull()?.name ?: "")
        }
        var varExp by remember { mutableStateOf(false) }
        var useSecUnit by remember(selItem.id, editingLineIndex) {
            mutableStateOf(existingLine != null && selItem.secUnit.isNotBlank() && existingLine.unit == selItem.secUnit)
        }
        val activeUnit = if (useSecUnit && selItem.secUnit.isNotBlank()) selItem.secUnit else selItem.unit
        val lastPartyRate = remember(selItem.id, selectedParty?.id) { findLastPartyRate(selItem.id) }
        var qtyText by remember(editingLineIndex) { mutableStateOf(existingLine?.qty?.toString() ?: "1") }
        var rateText by remember(editingLineIndex) { mutableStateOf(existingLine?.rate?.toString() ?: defaultRateFor(initialItem).toString()) }
        var discText by remember(editingLineIndex) { mutableStateOf(existingLine?.discountPct?.toString() ?: "0") }
        var amtText by remember(editingLineIndex) { mutableStateOf(existingLine?.total?.let { "%.2f".format(it) } ?: rateText) }

        fun recalcAmt(qStr: String, rStr: String, dStr: String) {
            val q = qStr.toDoubleOrNull() ?: 0.0
            val r = rStr.toDoubleOrNull() ?: 0.0
            val d = (dStr.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
            val gross = q * r
            val netBase = gross * (1.0 - d / 100.0)
            val total = if (isGstIncl) netBase else netBase * (1 + selItem.gst / 100.0)
            amtText = "%.2f".format(total)
        }

        fun recalcRate(qStr: String, aStr: String, dStr: String) {
            val q = qStr.toDoubleOrNull() ?: 1.0
            val a = aStr.toDoubleOrNull() ?: 0.0
            val d = (dStr.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 99.9)
            if (q > 0) {
                val netBase = if (isGstIncl) a else a / (1 + selItem.gst / 100.0)
                val gross = netBase / (1.0 - d / 100.0)
                rateText = "%.2f".format(gross / q)
            }
        }

        AlertDialog(
            onDismissRequest = { showAddLine = false },
            title = { Text(if (existingLine == null) "Add Item to Bill" else "Edit Bill Line", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                                val rShow = defaultRateFor(it)
                                DropdownMenuItem(
                                    text = { Text("${it.name} — ₹$rShow") },
                                    onClick = {
                                        selItem = it
                                        rateText = rShow.toString()
                                        recalcAmt(qtyText, rateText, discText)
                                        itemExp = false
                                    }
                                )
                            }
                        }
                    }
                    if (itemVars.isNotEmpty()) {
                        ExposedDropdownMenuBox(expanded = varExp, onExpandedChange = { varExp = !varExp }) {
                            OutlinedTextField(
                                value = selVariant.ifBlank { "Select Size" },
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Size Variant") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = varExp) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = varExp, onDismissRequest = { varExp = false }) {
                                itemVars.forEach { v ->
                                    DropdownMenuItem(
                                        text = { Text("${v.name} (Stk: ${v.stock}, ₹${v.rate})") },
                                        onClick = {
                                            selVariant = v.name
                                            if (v.rate > 0) {
                                                rateText = v.rate.toString()
                                                recalcAmt(qtyText, rateText, discText)
                                            }
                                            varExp = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (lastPartyRate != null) {
                        Text("Last rate for ${selectedParty?.name}: ₹%.2f".format(lastPartyRate), fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                    }
                    if (selItem.secUnit.isNotBlank() && selItem.conv > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !useSecUnit,
                                onClick = {
                                    if (useSecUnit) {
                                        useSecUnit = false
                                        val r = (rateText.toDoubleOrNull() ?: 0.0) * selItem.conv
                                        rateText = "%.2f".format(r)
                                        recalcAmt(qtyText, rateText, discText)
                                    }
                                },
                                label = { Text(selItem.unit, fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = useSecUnit,
                                onClick = {
                                    if (!useSecUnit) {
                                        useSecUnit = true
                                        val r = (rateText.toDoubleOrNull() ?: 0.0) / selItem.conv
                                        rateText = "%.2f".format(r)
                                        recalcAmt(qtyText, rateText, discText)
                                    }
                                },
                                label = { Text("${selItem.secUnit} (1:${selItem.conv.toInt()})", fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it; recalcAmt(it, rateText, discText) },
                            label = { Text("Qty ($activeUnit)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = rateText,
                            onValueChange = { rateText = it; recalcAmt(qtyText, it, discText) },
                            label = { Text("Rate (₹)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = discText,
                            onValueChange = { discText = it; recalcAmt(qtyText, rateText, it) },
                            label = { Text("Discount %") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = amtText,
                            onValueChange = { amtText = it; recalcRate(qtyText, it, discText) },
                            label = { Text("Line Total (₹)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val q = qtyText.toDoubleOrNull() ?: 0.0
                    val r = rateText.toDoubleOrNull() ?: 0.0
                    val dPct = (discText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
                    if (q > 0) {
                        val gross = q * r
                        val discAmt = gross * (dPct / 100.0)
                        val netBase = gross - discAmt
                        val taxable = if (isGstIncl) netBase / (1 + selItem.gst / 100.0) else netBase
                        val tax = if (isGstIncl) netBase - taxable else netBase * (selItem.gst / 100.0)
                        val total = taxable + tax
                        val displayName = if (selVariant.isNotBlank()) "${selItem.name} (${selVariant})" else selItem.name
                        val baseQtyVal = if (useSecUnit && selItem.conv > 0) q / selItem.conv else q
                        val newLine = BillLine(selItem.id, displayName, activeUnit, q, r, selItem.gst, taxable, tax, total, selVariant, dPct, discAmt, selItem.hsn, baseQtyVal)
                        if (editingLineIndex != null) {
                            lines[editingLineIndex!!] = newLine
                        } else {
                            lines.add(newLine)
                        }
                        showAddLine = false
                    }
                }) { Text(if (existingLine == null) "Add" else "Update") }
            },
            dismissButton = { TextButton(onClick = { showAddLine = false }) { Text("Cancel") } }
        )
    }
}
