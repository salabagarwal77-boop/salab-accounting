package com.salab.accounting.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.NativeExportUtils
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

data class SizeVariant(val name: String, val stock: Double = 0.0, val rate: Double = 0.0)

fun parseVariants(json: String): List<SizeVariant> {
    return try {
        val type = object : TypeToken<List<SizeVariant>>() {}.type
        Gson().fromJson<List<SizeVariant>>(json, type) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

fun variantsToJson(list: List<SizeVariant>): String = Gson().toJson(list)

@Composable
fun AddEditPartyDialog(
    firmId: Long,
    existing: PartyEntity?,
    onDismiss: () -> Unit,
    onSave: (PartyEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var gstin by remember { mutableStateOf(existing?.gstin ?: "") }
    var addr by remember { mutableStateOf(existing?.addr ?: "") }
    var shipAddr by remember { mutableStateOf(existing?.shipAddr ?: "") }
    var groupName by remember { mutableStateOf(existing?.groupName ?: "General") }
    var balText by remember { mutableStateOf(existing?.bal?.toString() ?: "0") }
    var creditLimitText by remember { mutableStateOf(existing?.creditLimit?.toString() ?: "0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Party" else "Edit Party", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Party Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = gstin, onValueChange = { gstin = it }, label = { Text("GSTIN (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Billing Address") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = shipAddr, onValueChange = { shipAddr = it }, label = { Text("Shipping Address (Optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = groupName, onValueChange = { groupName = it }, label = { Text("Group (General / Wholesale / Retail)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = balText, onValueChange = { balText = it }, label = { Text("Opening Balance (+ Get / - Give)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = creditLimitText, onValueChange = { creditLimitText = it }, label = { Text("Credit Limit (₹)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                        onSave(
                            PartyEntity(
                                id = existing?.id ?: System.currentTimeMillis(),
                                firmId = firmId,
                                name = name.trim(),
                                phone = phone.trim(),
                                gstin = gstin.trim().uppercase(),
                                addr = addr.trim(),
                                shipAddr = shipAddr.trim(),
                                state = existing?.state ?: "09-Uttar Pradesh",
                                groupName = groupName.trim().ifBlank { "General" },
                                bal = balText.toDoubleOrNull() ?: 0.0,
                                creditLimit = creditLimitText.toDoubleOrNull() ?: 0.0,
                                lastDate = existing?.lastDate?.ifBlank { today } ?: today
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
fun PartyDetailsSheet(
    firm: FirmEntity?,
    party: PartyEntity,
    partyTxns: List<TxnEntity>,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    Text(
                        party.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (firm != null) {
                        IconButton(
                            modifier = Modifier.size(38.dp),
                            onClick = {
                                val msg = "Namaste ${party.name}, ${firm.name} ki taraf se payment reminder: Aapka pending balance Rs. %.2f hai. Kripya jaldi clear karein. Dhanyavaad!".format(kotlin.math.abs(party.bal))
                                val digits = party.phone.filter { it.isDigit() }
                                try {
                                    if (digits.length >= 10) {
                                        val phoneWithCode = if (digits.length == 10) "91$digits" else digits
                                        val uri = Uri.parse("https://wa.me/$phoneWithCode?text=${Uri.encode(msg)}")
                                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                    } else {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, msg)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Send Payment Reminder"))
                                    }
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Default.Send, contentDescription = "WhatsApp Reminder", tint = SuccessGreen, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            modifier = Modifier.size(38.dp),
                            onClick = { NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns) }
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Ledger PDF", tint = BrandBlue, modifier = Modifier.size(20.dp))
                        }
                    }
                    IconButton(modifier = Modifier.size(38.dp), onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = BrandBlue, modifier = Modifier.size(20.dp))
                    }
                    IconButton(modifier = Modifier.size(38.dp), onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed, modifier = Modifier.size(20.dp))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(party.groupName, fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                if (party.phone.isNotBlank()) Text("Ph: ${party.phone}", fontSize = 13.sp, color = TextDark)
                                if (party.gstin.isNotBlank()) Text("GSTIN: ${party.gstin}", fontSize = 12.sp, color = TextMuted)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    if (party.bal >= 0) "You'll Get" else "You'll Give",
                                    fontSize = 11.sp,
                                    color = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    "₹ %.2f".format(kotlin.math.abs(party.bal)),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (party.addr.isNotBlank()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(party.addr, fontSize = 12.sp, color = TextMuted, lineHeight = 16.sp)
                        }
                        if (party.shipAddr.isNotBlank()) {
                            Text("Ship: ${party.shipAddr}", fontSize = 11.sp, color = TextMuted, lineHeight = 15.sp)
                        }
                    }
                }
            }
            item {
                Text(
                    "LEDGER TRANSACTIONS (${partyTxns.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (partyTxns.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text("Is party ka abhi koi transaction nahi hai", color = TextMuted, fontSize = 13.sp)
                    }
                }
            } else {
                items(partyTxns) { t ->
                    ListCard(
                        title = "${t.type} ${if (t.no.isNotBlank()) "#${t.no}" else ""}",
                        sub = "${t.date} • ${t.payMode}",
                        amount = "₹ %.2f".format(t.total),
                        tag = if (t.balDue > 0) "Due: ₹%.0f".format(t.balDue) else "Paid",
                        amtColor = if (t.balDue > 0) WarningOrange else SuccessGreen
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Party?") },
            text = { Text("\"${party.name}\" ko delete karna chahte hain?") },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AddEditItemDialog(
    firmId: Long,
    existing: ItemEntity?,
    onDismiss: () -> Unit,
    onSave: (ItemEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var hsn by remember { mutableStateOf(existing?.hsn ?: "") }
    var unit by remember { mutableStateOf(existing?.unit ?: "Box") }
    var secUnit by remember { mutableStateOf(existing?.secUnit ?: "") }
    var convText by remember { mutableStateOf(if ((existing?.conv ?: 0.0) > 0) existing!!.conv.toString() else "") }
    var gstText by remember { mutableStateOf(existing?.gst?.toString() ?: "5") }
    var saleRateText by remember { mutableStateOf(existing?.saleRate?.toString() ?: "0") }
    var wholeRateText by remember { mutableStateOf(existing?.wholeRate?.toString() ?: "0") }
    var purchRateText by remember { mutableStateOf(existing?.purchRate?.toString() ?: "0") }
    var stockText by remember { mutableStateOf(existing?.stock?.toString() ?: "0") }
    var minStockText by remember { mutableStateOf(existing?.minStock?.toString() ?: "0") }
    var variantsText by remember {
        mutableStateOf(
            existing?.let { parseVariants(it.variantsJson).joinToString(", ") { v -> v.name } } ?: ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Item" else "Edit Item", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = hsn, onValueChange = { hsn = it }, label = { Text("HSN") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = gstText, onValueChange = { gstText = it }, label = { Text("GST %") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Primary Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = stockText, onValueChange = { stockText = it }, label = { Text("Stock") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = secUnit, onValueChange = { secUnit = it }, label = { Text("Sec Unit (e.g. Pcs)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = convText, onValueChange = { convText = it }, label = { Text("1 Primary = ? Sec") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = saleRateText, onValueChange = { saleRateText = it }, label = { Text("Sale Rate") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = wholeRateText, onValueChange = { wholeRateText = it }, label = { Text("Wholesale") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = purchRateText, onValueChange = { purchRateText = it }, label = { Text("Purch Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minStockText, onValueChange = { minStockText = it }, label = { Text("Min Alert") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = variantsText,
                    onValueChange = { variantsText = it },
                    label = { Text("Sizes (e.g. 45, 50, 55, 60)") },
                    placeholder = { Text("Comma separated") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val oldVars = existing?.let { parseVariants(it.variantsJson) } ?: emptyList()
                        val newVars = variantsText.split(",")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .map { sz ->
                                val prev = oldVars.find { it.name.equals(sz, ignoreCase = true) }
                                SizeVariant(name = sz, stock = prev?.stock ?: 0.0, rate = prev?.rate ?: (saleRateText.toDoubleOrNull() ?: 0.0))
                            }
                        val totalStock = if (newVars.isNotEmpty()) newVars.sumOf { it.stock } else (stockText.toDoubleOrNull() ?: 0.0)
                        onSave(
                            ItemEntity(
                                id = existing?.id ?: System.currentTimeMillis(),
                                firmId = firmId,
                                name = name.trim(),
                                type = existing?.type ?: "Goods",
                                code = existing?.code ?: "",
                                hsn = hsn.trim(),
                                gst = gstText.toDoubleOrNull() ?: 0.0,
                                unit = unit.trim().ifBlank { "Pcs" },
                                secUnit = secUnit.trim(),
                                conv = convText.toDoubleOrNull() ?: 0.0,
                                saleRate = saleRateText.toDoubleOrNull() ?: 0.0,
                                wholeRate = wholeRateText.toDoubleOrNull() ?: 0.0,
                                purchRate = purchRateText.toDoubleOrNull() ?: 0.0,
                                stock = totalStock,
                                minStock = minStockText.toDoubleOrNull() ?: 0.0,
                                variantsJson = variantsToJson(newVars)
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

@Composable
fun StockAdjustDialog(
    item: ItemEntity,
    onDismiss: () -> Unit,
    onAdjust: (ItemEntity) -> Unit
) {
    var deltaText by remember { mutableStateOf("") }
    var isAdd by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Stock: ${item.name}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current Stock: ${item.stock} ${item.unit}", fontWeight = FontWeight.SemiBold, color = BrandBlue)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Add Stock") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Reduce") })
                }
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it },
                    label = { Text("Quantity (${item.unit})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val d = deltaText.toDoubleOrNull() ?: 0.0
                    if (d > 0) {
                        val newStock = if (isAdd) item.stock + d else (item.stock - d).coerceAtLeast(0.0)
                        onAdjust(item.copy(stock = newStock))
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}


@Composable
fun ItemStockHistoryDialog(
    item: ItemEntity,
    txns: List<TxnEntity>,
    productions: List<ProductionEntity>,
    onDismiss: () -> Unit
) {
    val historyRows = remember(item.id, txns, productions) {
        val list = mutableListOf<Triple<String, String, String>>()
        val lineType = object : TypeToken<List<BillLine>>() {}.type
        txns.forEach { t ->
            val lines: List<BillLine> = try { Gson().fromJson(t.itemsJson, lineType) ?: emptyList() } catch (_: Exception) { emptyList() }
            lines.filter { it.itemId == item.id }.forEach { l ->
                val sign = when (t.type) {
                    "Sale", "Delivery Challan", "Purchase Return" -> "-"
                    "Purchase", "Sale Return" -> "+"
                    else -> ""
                }
                list.add(Triple(t.date, "${t.type} #${t.no} • ${t.partyName}", "$sign${l.qty} ${l.unit}"))
            }
            if (t.type == "Godown Transfer" && t.note.startsWith(item.name)) {
                list.add(Triple(t.date, "Godown: ${t.partyName}", "${t.total} ${item.unit}"))
            }
        }
        productions.filter { it.fgId == item.id }.forEach { p ->
            list.add(Triple(p.date, "Produced (BOM)", "+${p.qtyProduced} ${item.unit}"))
        }
        list.sortedByDescending { it.first }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stock Ledger: ${item.name}", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Current Stock: ${item.stock} ${item.unit}", fontWeight = FontWeight.SemiBold, color = BrandBlue)
                if (historyRows.isEmpty()) {
                    Text("Abhi is item ka koi movement history nahi hai.", color = TextMuted, fontSize = 12.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(historyRows) { (dt, desc, qtyStr) ->
                            Surface(color = BgLight, shape = RoundedCornerShape(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(desc, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                        Text(dt, fontSize = 10.sp, color = TextMuted)
                                    }
                                    Text(
                                        qtyStr,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (qtyStr.startsWith("-")) SaleRed else SuccessGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
