package com.salab.accounting.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BankEntity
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
                OutlinedTextField(value = balText, onValueChange = { balText = it }, label = { Text(if (existing == null) "Opening Balance (+ Get / - Give)" else "Live Balance (Adjust Carefully)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
    banks: List<BankEntity> = emptyList(),
    partyTxns: List<TxnEntity>,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTakePayment: (() -> Unit)? = null,
    onAddSale: (() -> Unit)? = null,
    onOpenTxn: ((TxnEntity) -> Unit)? = null,
    onDeleteTxn: ((TxnEntity) -> Unit)? = null,
    onQuickVoucher: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val printingBank = remember(banks, firm?.id) {
        firm?.let { f -> banks.find { it.id == AppPrefs.getPrintingBankId(context, f.id) } }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var showTopMenu by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showPartyQuickSheet by remember { mutableStateOf(false) }
    var txnSearch by remember { mutableStateOf("") }
    var txnFilter by remember { mutableStateOf("All") }

    val filteredTxns = remember(partyTxns, txnSearch, txnFilter) {
        partyTxns
            .filter { t ->
                txnSearch.isBlank() ||
                    t.type.contains(txnSearch, ignoreCase = true) ||
                    t.no.contains(txnSearch, ignoreCase = true) ||
                    t.date.contains(txnSearch, ignoreCase = true) ||
                    t.itemsJson.contains(txnSearch, ignoreCase = true)
            }
            .filter { t ->
                when (txnFilter) {
                    "All" -> true
                    "Due Only" -> t.balDue > 0.0
                    else -> t.type == txnFilter
                }
            }
    }

    fun sendReminder() {
        val firmName = firm?.name ?: "our firm"
        val label = if (party.bal >= 0) "pending balance" else "payable balance"
        val msg = "Namaste ${party.name}, $firmName ki taraf se reminder: Aapka $label Rs. %.2f hai. Kripya jaldi clear karein. Dhanyavaad!".format(kotlin.math.abs(party.bal))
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

    Scaffold(
        containerColor = Color(0xFFF1F5F9),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    Text(
                        "Party Details",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Party", tint = TextDark)
                    }
                    Box {
                        IconButton(onClick = { showTopMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                        }
                        DropdownMenu(expanded = showTopMenu, onDismissRequest = { showTopMenu = false }) {
                            if (firm != null) {
                                DropdownMenuItem(
                                    text = { Text("Share Ledger Statement PDF") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                    onClick = {
                                        showTopMenu = false
                                        NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Edit Party Details") },
                                leadingIcon = { Icon(Icons.Default.Edit, null, tint = TextDark) },
                                onClick = { showTopMenu = false; onEdit() }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Party", color = SaleRed) },
                                leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                onClick = { showTopMenu = false; confirmDelete = true }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (onTakePayment != null || onAddSale != null) {
                Surface(color = Color.White, shadowElevation = 10.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onTakePayment?.invoke() },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                            shape = RoundedCornerShape(26.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 11.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Take Payment", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            modifier = Modifier
                                .size(44.dp)
                                .clickable { showPartyQuickSheet = true },
                            shape = CircleShape,
                            color = Color.White,
                            border = BorderStroke(1.5.dp, BrandBlue)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Add, contentDescription = "Party Quick Actions", tint = BrandBlue, modifier = Modifier.size(24.dp))
                            }
                        }
                        Button(
                            onClick = { onAddSale?.invoke() },
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                            shape = RoundedCornerShape(26.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 11.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Add Sale", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Soft Blue Summary Card (matches reference screenshot!)
            item {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    party.name.uppercase(),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextDark,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (party.phone.isNotBlank()) {
                                    Text("Ph: ${party.phone}", fontSize = 12.5.sp, color = TextMuted)
                                } else {
                                    Text(
                                        "Add Phone",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandBlue,
                                        modifier = Modifier.clickable { onEdit() }
                                    )
                                }
                                if (party.gstin.isNotBlank()) {
                                    Text("GSTIN: ${party.gstin}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (party.bal >= 0) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                                        contentDescription = null,
                                        tint = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        "${if (party.bal >= 0) "Receivable" else "Payable"}: ₹ %.0f".format(kotlin.math.abs(party.bal)),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Text(
                                    if (party.creditLimit > 0) "Credit Limit: ₹ %.0f".format(party.creditLimit) else "No Credit Limit Set",
                                    fontSize = 11.sp,
                                    color = TextDark.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (party.addr.isNotBlank()) {
                            Text(
                                party.addr,
                                fontSize = 11.sp,
                                color = TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                            )
                        }

                        HorizontalDivider(color = Color(0xFFE2E8F0), modifier = Modifier.padding(top = 6.dp))

                        // Send Reminder | Send Statement Action Strip
                        Row(
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { sendReminder() },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Reminder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(modifier = Modifier.width(1.dp).height(24.dp).background(Color(0xFFE2E8F0)))
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable {
                                        if (firm != null) {
                                            NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns)
                                        }
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Statement", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 2. Search Transactions + Filter Funnel Bar
            item {
                Surface(color = Color.White, shape = RoundedCornerShape(10.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = txnSearch,
                            onValueChange = { txnSearch = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 14.sp),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                    if (txnSearch.isEmpty()) Text("Search Transactions", color = TextMuted, fontSize = 14.sp)
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            IconButton(onClick = { showFilterMenu = true }) {
                                Icon(
                                    Icons.Default.FilterList,
                                    contentDescription = "Filter",
                                    tint = if (txnFilter == "All") BrandBlue else SaleRed
                                )
                            }
                            DropdownMenu(expanded = showFilterMenu, onDismissRequest = { showFilterMenu = false }) {
                                listOf("All", "Sale", "Purchase", "Payment-In", "Payment-Out", "Quotation", "Delivery Challan", "Sale Return", "Due Only").forEach { f ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (f == txnFilter) "✓ $f" else f,
                                                fontWeight = if (f == txnFilter) FontWeight.Bold else FontWeight.Normal,
                                                color = if (f == txnFilter) BrandBlue else TextDark
                                            )
                                        },
                                        onClick = { txnFilter = f; showFilterMenu = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (txnFilter != "All") {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = true,
                            onClick = { txnFilter = "All" },
                            label = { Text("Filter: $txnFilter  ✕", fontSize = 11.sp) }
                        )
                    }
                }
            }

            // 3. Transaction Cards (Clean reference style with Print / Share / More!)
            if (filteredTxns.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (partyTxns.isEmpty()) "Is party ka abhi koi transaction nahi hai" else "Search/Filter me koi transaction nahi mila",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(filteredTxns, key = { it.id }) { t ->
                    var rowMenuExpanded by remember { mutableStateOf(false) }
                    val isPayment = t.type == "Payment-In" || t.type == "Payment-Out"
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTxn?.invoke(t) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    t.type,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextDark
                                )
                                Column(horizontalAlignment = Alignment.End) {
                                    if (t.no.isNotBlank()) {
                                        Text("#${t.no}", fontSize = 12.sp, color = TextMuted)
                                    }
                                    Text(formatDisplayDateShort(t.date), fontSize = 11.5.sp, color = TextMuted)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.weight(1f)) {
                                    Column {
                                        Text("Total", fontSize = 11.sp, color = TextMuted)
                                        Text(
                                            "₹ %.0f".format(t.total),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = TextDark,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Column {
                                        Text(if (isPayment) "Mode" else "Balance", fontSize = 11.sp, color = TextMuted)
                                        Text(
                                            if (isPayment) t.payMode else if (t.balDue > 0) "₹ %.0f".format(t.balDue) else "Paid",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isPayment) BrandBlue else if (t.balDue > 0) TextDark else SuccessGreen,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (firm != null) {
                                        IconButton(
                                            modifier = Modifier.size(34.dp),
                                            onClick = { NativeExportUtils.generateThermalReceiptPdf(context, firm, t, printingBank) }
                                        ) {
                                            Icon(Icons.Default.Print, contentDescription = "Thermal Print", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                        IconButton(
                                            modifier = Modifier.size(34.dp),
                                            onClick = { NativeExportUtils.generateInvoicePdf(context, firm, t, true, party.shipAddr, "Classic", printingBank) }
                                        ) {
                                            Icon(Icons.Default.Share, contentDescription = "Share PDF", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Box {
                                        IconButton(
                                            modifier = Modifier.size(32.dp),
                                            onClick = { rowMenuExpanded = true }
                                        ) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                        DropdownMenu(expanded = rowMenuExpanded, onDismissRequest = { rowMenuExpanded = false }) {
                                            DropdownMenuItem(
                                                text = { Text("View / Edit") },
                                                leadingIcon = { Icon(Icons.Default.Edit, null, tint = BrandBlue) },
                                                onClick = { rowMenuExpanded = false; onOpenTxn?.invoke(t) }
                                            )
                                            if (firm != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Share A4 PDF") },
                                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                                    onClick = { rowMenuExpanded = false; NativeExportUtils.generateInvoicePdf(context, firm, t, true, party.shipAddr, "Classic", printingBank) }
                                                )
                                            }
                                            if (onDeleteTxn != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Delete", color = SaleRed) },
                                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                                    onClick = { rowMenuExpanded = false; deletingTxn = t }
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
    }

    if (showPartyQuickSheet) {
        ModalBottomSheet(onDismissRequest = { showPartyQuickSheet = false }, containerColor = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("New Entry for ${party.name}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextDark)
                listOf(
                    "Sale" to "Add Sale Invoice",
                    "Payment-In" to "Take Payment (Payment-In)",
                    "Sale Return" to "Sale Return (Credit Note)",
                    "Quotation" to "Estimate / Quotation",
                    "Delivery Challan" to "Delivery Challan",
                    "Purchase" to "Add Purchase Bill",
                    "Payment-Out" to "Payment-Out"
                ).forEach { (vKey, label) ->
                    Surface(
                        color = BgLight,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            showPartyQuickSheet = false
                            when (vKey) {
                                "Sale" -> onAddSale?.invoke()
                                "Payment-In" -> onTakePayment?.invoke()
                                else -> onQuickVoucher?.invoke(vKey)
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextDark)
                            Icon(Icons.Default.ChevronRight, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Party?") },
            text = { Text("\"${party.name}\" ko delete karna chahte hain?${if (kotlin.math.abs(party.bal) > 0.01 || partyTxns.isNotEmpty()) "\n\nWarning: Balance ₹%.2f aur ${partyTxns.size} linked entries maujood hain!".format(party.bal) else ""}") },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    deletingTxn?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete ${target.type} #${target.no}?") },
            text = { Text("Delete karne par party balance aur stock reverse ho jayega.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        val toDel = target
                        deletingTxn = null
                        onDeleteTxn?.invoke(toDel)
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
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
                    val hasVars = existing?.let { parseVariants(it.variantsJson).isNotEmpty() } == true || variantsText.isNotBlank()
                    OutlinedTextField(value = if (hasVars && existing != null) "%.2f".format(parseVariants(existing.variantsJson).sumOf { it.stock }) else stockText, onValueChange = { if (!hasVars) stockText = it }, readOnly = hasVars && existing != null, label = { Text(if (hasVars && existing != null) "Stock (Matrix)" else "Stock") }, singleLine = true, modifier = Modifier.weight(1f))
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
            if (t.type == "Stock Adjust") {
                AccountingEngine.parseStockAdjLink(t.note)?.takeIf { it.itemId == item.id }?.let { adj ->
                    val sgn = if (adj.signedDelta >= 0) "+" else ""
                    val vTag = if (adj.variantName.isNotBlank()) " (${adj.variantName})" else ""
                    list.add(Triple(t.date, "Stock Adjust$vTag", "$sgn${adj.signedDelta} ${item.unit}"))
                }
            }
        }
        productions.forEach { p ->
            if (p.fgId == item.id) {
                list.add(Triple(p.date, "Produced (BOM)", "+${p.qtyProduced} ${item.unit}"))
            }
            AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == item.id }.forEach { rm ->
                list.add(Triple(p.date, "BOM RM Used (${p.fgName})", "-${"%.2f".format(rm.qty)} ${item.unit}"))
            }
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
