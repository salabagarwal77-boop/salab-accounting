package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirmSettingsDialog(
    firm: FirmEntity,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (FirmEntity) -> Unit
) {
    val context = LocalContext.current
    var name by remember(firm.id) { mutableStateOf(firm.name) }
    var gstin by remember(firm.id) { mutableStateOf(firm.gstin) }
    var phone by remember(firm.id) { mutableStateOf(firm.phone) }
    var email by remember(firm.id) { mutableStateOf(firm.email) }
    var state by remember(firm.id) { mutableStateOf(firm.state.ifBlank { "09-Uttar Pradesh" }) }
    var stateExp by remember { mutableStateOf(false) }
    var addr by remember(firm.id) { mutableStateOf(firm.addr) }
    var bank by remember(firm.id) { mutableStateOf(firm.bank) }
    var ac by remember(firm.id) { mutableStateOf(firm.ac) }
    var ifsc by remember(firm.id) { mutableStateOf(firm.ifsc) }
    var upi by remember(firm.id) { mutableStateOf(firm.upi) }
    var prefix by remember(firm.id) { mutableStateOf(firm.invPrefix) }
    var confirmDelete by remember { mutableStateOf(false) }

    var logoBmp by remember(firm.id) { mutableStateOf(FirmMediaStore.loadBitmap(context, firm.id, "logo")) }
    var signBmp by remember(firm.id) { mutableStateOf(FirmMediaStore.loadBitmap(context, firm.id, "sign")) }

    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val saved = FirmMediaStore.saveImageFromUri(context, uri, firm.id, "logo")
            if (saved.isNotBlank()) {
                logoBmp = FirmMediaStore.loadBitmap(context, firm.id, "logo")
                Toast.makeText(context, "Firm Logo Uploaded!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Logo load error", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val signPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val saved = FirmMediaStore.saveImageFromUri(context, uri, firm.id, "sign")
            if (saved.isNotBlank()) {
                signBmp = FirmMediaStore.loadBitmap(context, firm.id, "sign")
                Toast.makeText(context, "Signature Uploaded!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Signature load error", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Firm Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Firm Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = gstin, onValueChange = { gstin = it }, label = { Text("GSTIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ExposedDropdownMenuBox(expanded = stateExp, onExpandedChange = { stateExp = !stateExp }) {
                    OutlinedTextField(
                        value = state,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("State") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = stateExp) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = stateExp, onDismissRequest = { stateExp = false }) {
                        INDIAN_GST_STATES.forEach { st ->
                            DropdownMenuItem(text = { Text(st) }, onClick = { state = st; stateExp = false })
                        }
                    }
                }
                OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Invoice Prefix") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("Invoice Bank & UPI (Fallback)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                OutlinedTextField(value = bank, onValueChange = { bank = it }, label = { Text("Bank Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ac, onValueChange = { ac = it }, label = { Text("Account Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = ifsc, onValueChange = { ifsc = it.uppercase() }, label = { Text("IFSC") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = upi, onValueChange = { upi = it }, label = { Text("UPI ID") }, singleLine = true, modifier = Modifier.weight(1f))
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("Logo & Signature (Prints on Invoices & PDF)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)

                // Firm Logo Upload Card
                Surface(
                    color = BgLight,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(52.dp).background(Color.White, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = logoBmp
                            if (bmp != null) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = "Firm Logo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
                            } else {
                                Icon(Icons.Default.Image, contentDescription = null, tint = TextMuted)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Firm Logo", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = TextDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { logoPicker.launch("image/*") },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text(if (logoBmp == null) "Upload" else "Change", fontSize = 11.sp) }
                                if (logoBmp != null) {
                                    TextButton(
                                        onClick = { FirmMediaStore.deleteImage(context, firm.id, "logo"); logoBmp = null },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) { Text("Remove", fontSize = 11.sp, color = SaleRed) }
                                }
                            }
                        }
                    }
                }

                // Authorized Signature Upload Card
                Surface(
                    color = BgLight,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(width = 72.dp, height = 42.dp).background(Color.White, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = signBmp
                            if (bmp != null) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = "Signature", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
                            } else {
                                Icon(Icons.Default.Draw, contentDescription = null, tint = TextMuted)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Signature", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = TextDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { signPicker.launch("image/*") },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) { Text(if (signBmp == null) "Upload" else "Change", fontSize = 11.sp) }
                                if (signBmp != null) {
                                    TextButton(
                                        onClick = { FirmMediaStore.deleteImage(context, firm.id, "sign"); signBmp = null },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) { Text("Remove", fontSize = 11.sp, color = SaleRed) }
                                }
                            }
                        }
                    }
                }

                if (onDelete != null) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        border = BorderStroke(1.dp, SaleRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Firm", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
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
                                email = email.trim(),
                                state = state,
                                addr = addr.trim(),
                                bank = bank.trim(),
                                ac = ac.trim(),
                                ifsc = ifsc.trim().uppercase(),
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

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Firm Permanently?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("\"${firm.name}\" aur iske saare parties, items, bills, banks, logo & signature delete ho jayenge. Delete karne se pehle Backup JSON save kar lein.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = { confirmDelete = false; onDelete() }
                ) { Text("Yes, Delete Firm") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailEditSheet(
    firm: FirmEntity,
    txn: TxnEntity,
    dao: AppDao,
    banks: List<BankEntity> = emptyList(),
    partyShipAddr: String = "",
    onEditFullItems: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    val isSinglePaymentType = txn.type in AccountingEngine.SINGLE_PAYMENT_TYPES
    val isNonAmountAdjustType = txn.type in setOf("Godown Transfer", "Stock Adjust")
    var no by remember { mutableStateOf(txn.no) }
    var date by remember { mutableStateOf(txn.date) }
    var totalText by remember { mutableStateOf(txn.total.toString()) }
    var paidText by remember { mutableStateOf(txn.paidAmt.toString()) }
    var payMode by remember { mutableStateOf(txn.payMode) }
    var selectedBank by remember { mutableStateOf(banks.find { it.name.equals(txn.bankName, ignoreCase = true) } ?: banks.firstOrNull()) }
    var bankExpanded by remember { mutableStateOf(false) }
    val origMeta = remember(txn.id) { parseTxnMeta(txn.note, "") }
    val origUserNoteClean = remember(txn.id) { AccountingEngine.stripInternalTags(origMeta.userNote) }
    var note by remember { mutableStateOf(origUserNoteClean) }
    var confirmDelete by remember { mutableStateOf(false) }
    var includeBankSign by remember { mutableStateOf(true) }
    var pdfTemplate by remember { mutableStateOf("Classic") }
    var fitSinglePage by remember { mutableStateOf(true) }
    val printingBank = remember(banks, firm.id) {
        val pid = AppPrefs.getPrintingBankId(context, firm.id)
        banks.find { it.id == pid }
    }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    // Preserve hidden internal tags (CHQ_ID / LOAN_ID / LOAN_PRIN / LOAN_INT / ASSET_ID / XFER / GDN_XFER / STK_ADJ)
    fun rebuildNoteWithPreservedTags(newUserNote: String): String {
        val encoded = encodeTxnNote(origMeta.copy(userNote = newUserNote.trim()))
        val hiddenTags = Regex("\\[(CHQ_ID|LOAN_ID|LOAN_PRIN|LOAN_INT|ASSET_ID|ASSET_OP|ASSET_BV|GDN_XFER|STK_ADJ|XFER):[^\\]]*]").findAll(txn.note).map { it.value }.toList()
        return (listOf(encoded).filter { it.isNotBlank() } + hiddenTags).joinToString(" ").trim()
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                title = { Text("${txn.type} #${txn.no}", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (txn.type in AccountingEngine.INVOICE_TYPES) {
                        IconButton(onClick = { NativeExportUtils.generateThermalReceiptPdf(context, firm, txn, printingBank) }) {
                            Icon(Icons.Default.Receipt, contentDescription = "Thermal 80mm", tint = SuccessGreen)
                        }
                        IconButton(onClick = { NativeExportUtils.generateInvoicePdf(context, firm, txn, includeBankSign, partyShipAddr, pdfTemplate, printingBank, fitSinglePage) }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF", tint = BrandBlue)
                        }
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
                    Text("Party / Title: ${txn.partyName.ifBlank { txn.type }}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    OutlinedTextField(value = no, onValueChange = { no = it }, label = { Text("Voucher / Bill No") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = date,
                        onValueChange = { date = it },
                        label = { Text("Date (YYYY-MM-DD)") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!isNonAmountAdjustType) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = totalText,
                                onValueChange = {
                                    totalText = it
                                    if (isSinglePaymentType) paidText = it
                                },
                                label = { Text("Total (₹)") },
                                readOnly = txn.type == "Loan EMI",
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            if (!isSinglePaymentType) {
                                OutlinedTextField(
                                    value = paidText,
                                    onValueChange = { paidText = it },
                                    label = { Text(if (txn.type.contains("Return")) "Refund (₹)" else "Paid (₹)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (txn.type == "Loan EMI") {
                            val sp = AccountingEngine.parseLoanEmiSplit(txn)
                            Text(
                                "Principal: ₹%.2f  •  Interest Expense: ₹%.2f (Delete & re-enter to change split)".format(sp.principal, sp.interest),
                                fontSize = 11.sp, color = BrandBlue
                            )
                        }
                        if (txn.type != "Transfer") {
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Cash", "Bank / UPI", "Cheque").forEach { m ->
                                    FilterChip(selected = payMode == m, onClick = { payMode = m }, label = { Text(m, fontSize = 11.sp) })
                                }
                            }
                        }
                        if (payMode == "Bank / UPI" && banks.isNotEmpty()) {
                            ExposedDropdownMenuBox(
                                expanded = bankExpanded,
                                onExpandedChange = { bankExpanded = !bankExpanded }
                            ) {
                                OutlinedTextField(
                                    value = selectedBank?.name ?: "Select Bank",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Bank Account") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(
                                    expanded = bankExpanded,
                                    onDismissRequest = { bankExpanded = false }
                                ) {
                                    banks.forEach { b ->
                                        DropdownMenuItem(text = { Text(b.name) }, onClick = { selectedBank = b; bankExpanded = false })
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            "Stock / Godown audit entry — delete karne par item stock ya godown balance reverse ho jayega.",
                            fontSize = 11.5.sp, color = BrandBlue
                        )
                    }
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note / Reference") }, modifier = Modifier.fillMaxWidth())
                    if (txn.type in AccountingEngine.INVOICE_TYPES) {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = includeBankSign, onClick = { includeBankSign = !includeBankSign }, label = { Text(if (includeBankSign) "Bank/Sign ON" else "Clean PDF", fontSize = 11.sp) })
                            FilterChip(selected = fitSinglePage, onClick = { fitSinglePage = !fitSinglePage }, label = { Text(if (fitSinglePage) "1-Page A4" else "Multi-Page", fontSize = 10.sp) })
                            listOf("Classic", "Tally", "Compact").forEach { tpl ->
                                FilterChip(selected = pdfTemplate == tpl, onClick = { pdfTemplate = tpl }, label = { Text(tpl, fontSize = 10.sp) })
                            }
                        }
                    }
                }
            }

            if (onEditFullItems != null && txn.type in AccountingEngine.INVOICE_TYPES) {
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

            if (txn.type in listOf("Delivery Challan", "Quotation", "Sale Order")) {
                OutlinedButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.convertTransaction(db, firm, txn, "Sale", today)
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
            if (txn.type == "Purchase Order") {
                OutlinedButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.convertTransaction(db, firm, txn, "Purchase", today)
                        }
                        Toast.makeText(context, "Converted to Purchase Bill!", Toast.LENGTH_SHORT).show()
                        onBack()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.SwapHoriz, null, tint = BrandBlue)
                    Spacer(Modifier.width(6.dp))
                    Text("Convert to Purchase Bill", fontWeight = FontWeight.Bold, color = BrandBlue)
                }
            }

            if (!isNonAmountAdjustType) {
                Button(
                    onClick = {
                        val newTotal = (totalText.toDoubleOrNull() ?: txn.total).coerceAtLeast(0.0)
                        val newPaid = if (isSinglePaymentType) newTotal else (paidText.toDoubleOrNull() ?: txn.paidAmt).coerceAtLeast(0.0)
                        val updated = txn.copy(
                            no = no.trim(),
                            date = date.trim().ifBlank { today },
                            total = newTotal,
                            paidAmt = newPaid,
                            balDue = if (isSinglePaymentType) 0.0 else (newTotal - newPaid).coerceAtLeast(0.0),
                            payMode = payMode,
                            note = rebuildNoteWithPreservedTags(note),
                            bankName = if (payMode == "Bank / UPI") (selectedBank?.name ?: txn.bankName) else ""
                        )
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.replaceTransaction(db, txn, updated)
                        }
                        Toast.makeText(context, "Saved & All Ledgers Adjusted!", Toast.LENGTH_SHORT).show()
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Changes & Re-Apply Ledger", fontWeight = FontWeight.Bold) }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete & Rollback?") },
            text = { Text("Is voucher ko delete karne par party balance, bank/cash, stock aur linked records automatically reverse ho jayenge.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.deleteTransaction(db, txn)
                        }
                        Toast.makeText(context, "Deleted & Rolled Back Everywhere", Toast.LENGTH_SHORT).show()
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
    val context = LocalContext.current
    val db = remember { AppDatabase.get(context) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("banks") }
    var showAddBank by remember { mutableStateOf(false) }
    var showCashAdjust by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var showBankTransfer by remember { mutableStateOf(false) }

    val cashBalance = calcTotalCashBalance(txns)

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
                        val liveBal = calcBankLiveBalance(b, txns)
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
                            AccountingEngine.saveNewTransaction(
                                db,
                                TxnEntity(
                                    id = System.currentTimeMillis(),
                                    firmId = firmId,
                                    type = "Cash Adjust",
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
                            AccountingEngine.saveNewTransaction(
                                db,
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
        var fromExp by remember { mutableStateOf(false) }
        var toExp by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showTransfer = false },
            title = { Text("Party-to-Party Balance Transfer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(expanded = fromExp, onExpandedChange = { fromExp = !fromExp }) {
                        OutlinedTextField(value = fromP.name, onValueChange = {}, readOnly = true, label = { Text("From Party (Credit)") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fromExp) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = fromExp, onDismissRequest = { fromExp = false }) {
                            parties.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { fromP = p; fromExp = false }) }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = toExp, onExpandedChange = { toExp = !toExp }) {
                        OutlinedTextField(value = toP.name, onValueChange = {}, readOnly = true, label = { Text("To Party (Debit)") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = toExp) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = toExp, onDismissRequest = { toExp = false }) {
                            parties.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { toP = p; toExp = false }) }
                        }
                    }
                    OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Transfer Amount (₹)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0 && fromP.id != toP.id) {
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.saveNewTransaction(
                                db,
                                TxnEntity(
                                    id = System.currentTimeMillis(),
                                    firmId = firmId,
                                    type = "Transfer",
                                    date = today,
                                    partyId = fromP.id,
                                    partyName = "${fromP.name} → ${toP.name}",
                                    total = amt,
                                    paidAmt = amt,
                                    balDue = 0.0,
                                    payMode = "Transfer",
                                    note = AccountingEngine.encodePartyXferTag(fromP.id, toP.id)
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
