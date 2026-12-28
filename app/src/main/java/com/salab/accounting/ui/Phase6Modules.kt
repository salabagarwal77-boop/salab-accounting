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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
    party: PartyEntity? = null,
    onEditFullItems: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    val isSinglePaymentType = txn.type in AccountingEngine.SINGLE_PAYMENT_TYPES
    val isPartyPayment = txn.type == "Payment-In" || txn.type == "Payment-Out"
    val isNonAmountAdjustType = txn.type in setOf("Godown Transfer", "Stock Adjust")
    val supportsSplitEdit = isPartyPayment || txn.type in setOf("Expense", "Other Income", "Loan Receipt", "Asset Purchase", "Asset Sale") || txn.payMode == "Split"
    val origBillAllocs = remember(txn.id, txn.note) {
        if (isPartyPayment) AccountingEngine.parseBillAllocTag(txn.note) else emptyList()
    }
    var refTxns by remember(firm.id, txn.id) { mutableStateOf<List<TxnEntity>>(emptyList()) }
    LaunchedEffect(firm.id, txn.id, origBillAllocs.size) {
        if (isPartyPayment && origBillAllocs.isNotEmpty()) {
            refTxns = withContext(Dispatchers.IO) { dao.getTxnsForFirm(firm.id) }
        }
    }
    val origMeta = remember(txn.id) { parseTxnMeta(txn.note, "") }
    val origUserNoteClean = remember(txn.id) { AccountingEngine.stripInternalTags(origMeta.userNote) }
    var no by remember { mutableStateOf(txn.no) }
    var date by remember { mutableStateOf(txn.date) }
    var totalText by remember { mutableStateOf(if (txn.total > 0.0) fmtRcPrice(txn.total) else "") }
    var paidText by remember { mutableStateOf(if (txn.paidAmt > 0.0) fmtRcPrice(txn.paidAmt) else "") }
    var payDiscText by remember(txn.id) { mutableStateOf(if (origMeta.paymentDiscount > 0.0) fmtRcPrice(origMeta.paymentDiscount) else "") }
    var payMode by remember { mutableStateOf(txn.payMode) }
    var selectedBank by remember {
        val targetBankNm = origMeta.splitBankName.ifBlank { txn.bankName }
        mutableStateOf(banks.find { it.name.equals(targetBankNm, ignoreCase = true) } ?: banks.firstOrNull())
    }
    var bankExpanded by remember { mutableStateOf(false) }
    var splitCashText by remember(txn.id) {
        mutableStateOf(if (origMeta.splitCashAmt > 0.005) fmtRcPrice(origMeta.splitCashAmt) else "")
    }
    var splitBankText by remember(txn.id) {
        mutableStateOf(if (origMeta.splitBankAmt > 0.005) fmtRcPrice(origMeta.splitBankAmt) else "")
    }
    var splitTargetTotal by remember(txn.id) {
        mutableStateOf(if (isSinglePaymentType) txn.total else txn.paidAmt)
    }
    val splitCashVal = if (payMode == "Split") AccountingEngine.round2((splitCashText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val splitBankVal = if (payMode == "Split") AccountingEngine.round2((splitBankText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)) else 0.0
    var note by remember { mutableStateOf(origUserNoteClean) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showPinGuard by remember { mutableStateOf<String?>(null) }
    var includeBankSign by remember { mutableStateOf(AppPrefs.getDefaultIncludeBankSign(context)) }
    var pdfTemplate by remember { mutableStateOf(AppPrefs.getDefaultInvoiceTemplate(context)) }
    var fitSinglePage by remember { mutableStateOf(AppPrefs.getDefaultFitSinglePage(context)) }
    val printingBank = remember(banks, firm.id) {
        val pid = AppPrefs.getPrintingBankId(context, firm.id)
        banks.find { it.id == pid }
    }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    // Preserve hidden internal tags (including BILL_ALLOC and manufacturing tags) when editing a voucher
    fun rebuildNoteWithPreservedTags(
        newUserNote: String,
        newAbsTotal: Double,
        newPayDisc: Double,
        effPayMode: String,
        effSplitCash: Double,
        effSplitBank: Double,
        effSplitBankName: String
    ): String {
        val effPayDisc = if (isPartyPayment) newPayDisc.coerceAtLeast(0.0) else origMeta.paymentDiscount
        val encoded = encodeTxnNote(
            origMeta.copy(
                userNote = newUserNote.trim(),
                paymentDiscount = effPayDisc,
                splitCashAmt = if (effPayMode == "Split") effSplitCash else 0.0,
                splitBankAmt = if (effPayMode == "Split") effSplitBank else 0.0,
                splitBankName = if (effPayMode == "Split" && effSplitBank > 0.005) effSplitBankName else ""
            )
        )
        // SPLIT_PAY is managed cleanly by encodeTxnNote above so stale split tags never survive mode changes
        val hiddenTags = Regex("\\[(CHQ_ID|LOAN_ID|LOAN_PRIN|LOAN_INT|ASSET_ID|ASSET_OP|ASSET_BV|ASSET_SNAP|GDN_XFER|STK_ADJ|OP_ADJ|XFER|DIR|BXFER|CONV_FROM|CONV_TO|PGSTIN|PROD_ID|USED|MFG_OH|VAR|PAY|BANK|MATS|EX):[^\\]]*]").findAll(txn.note).map { it.value }.toList()
        val allocTag = if (txn.type == "Payment-In" || txn.type == "Payment-Out") {
            val origAllocs = AccountingEngine.parseBillAllocTag(txn.note)
            if (origAllocs.isNotEmpty()) {
                var budget = AccountingEngine.round2((newAbsTotal + effPayDisc).coerceAtLeast(0.0))
                val clamped = linkedMapOf<Long, Double>()
                origAllocs.forEach { a ->
                    if (budget > 0.005 && a.amount > 0.005) {
                        val take = minOf(a.amount, budget)
                        clamped[a.txnId] = AccountingEngine.round2(take)
                        budget = AccountingEngine.round2(budget - take)
                    }
                }
                AccountingEngine.encodeBillAllocTag(clamped)
            } else ""
        } else {
            Regex("\\[BILL_ALLOC:[^\\]]*]").find(txn.note)?.value.orEmpty()
        }
        val combined = (listOf(encoded).filter { it.isNotBlank() } + hiddenTags + listOf(allocTag).filter { it.isNotBlank() }).joinToString(" ").trim()
        return if (txn.type == "Opening Adj") AccountingEngine.syncOpeningAdjTag(combined, newAbsTotal) else combined
    }

    fun performSaveEdit() {
        val cleanDate = date.trim().ifBlank { today }
        val splitSumNow = AccountingEngine.round2(splitCashVal + splitBankVal)
        val newTotal = if (isSinglePaymentType && payMode == "Split") {
            splitSumNow
        } else {
            (totalText.toDoubleOrNull() ?: txn.total).coerceAtLeast(0.0)
        }
        val newPaid = when {
            isSinglePaymentType -> newTotal
            payMode == "Split" -> splitSumNow
            else -> (paidText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        }
        val newPayDisc = if (isPartyPayment) (payDiscText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else origMeta.paymentDiscount
        val effPayMode = when {
            payMode == "Split" && isSinglePaymentType && newTotal <= 0.005 && isPartyPayment && newPayDisc > 0.0 -> "Cash"
            payMode == "Split" && !isSinglePaymentType && splitSumNow <= 0.005 -> "Cash"
            else -> payMode
        }
        val effSplitCash = if (effPayMode == "Split" && splitSumNow > 0.005) splitCashVal else 0.0
        val effSplitBank = if (effPayMode == "Split" && splitSumNow > 0.005) splitBankVal else 0.0
        val fallbackOldBank = if (banks.isEmpty()) origMeta.splitBankName.ifBlank { txn.bankName } else ""
        val effSplitBankName = if (effPayMode == "Split" && effSplitBank > 0.005) (selectedBank?.name ?: fallbackOldBank) else ""
        val updated = txn.copy(
            no = no.trim(),
            date = cleanDate,
            total = newTotal,
            paidAmt = newPaid,
            balDue = if (isSinglePaymentType) 0.0 else (newTotal - newPaid).coerceAtLeast(0.0),
            payMode = effPayMode,
            note = rebuildNoteWithPreservedTags(note, newTotal, newPayDisc, effPayMode, effSplitCash, effSplitBank, effSplitBankName),
            bankName = when {
                effPayMode == "Bank / UPI" -> selectedBank?.name ?: if (banks.isEmpty()) txn.bankName else ""
                effPayMode == "Split" && effSplitBank > 0.005 -> effSplitBankName
                else -> ""
            }
        )
        val diffSummary = buildString {
            if (txn.date != updated.date) append("Date ${txn.date}→${updated.date} ")
            if (txn.no != updated.no) append("No ${txn.no.ifBlank { "-" }}→${updated.no.ifBlank { "-" }} ")
            if (txn.payMode != updated.payMode) append("Mode ${txn.payMode}→${updated.payMode} ")
            if (txn.bankName != updated.bankName && (txn.bankName.isNotBlank() || updated.bankName.isNotBlank())) {
                append("Bank ${txn.bankName.ifBlank { "-" }}→${updated.bankName.ifBlank { "-" }} ")
            }
            if (isEmpty()) append("Date: ${updated.date}")
        }.trim()
        scope.launch(Dispatchers.IO) {
            val affIds = buildSet {
                AccountingEngine.safeParseBillLines(txn.itemsJson).forEach { if (it.itemId > 0L) add(it.itemId) }
                AccountingEngine.safeParseBillLines(updated.itemsJson).forEach { if (it.itemId > 0L) add(it.itemId) }
            }
            val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(firm.id), affIds)
            AccountingEngine.replaceTransaction(db, txn, updated, opRates)
            AppPrefs.recordAuditLog(context, firm.id, "EDIT", updated.type, updated.no, updated.partyName, txn.total, updated.total, diffSummary)
        }
        if (txn.type == "Opening Adj") {
            val oldSigned = AccountingEngine.parseOpeningAdjDelta(txn.note) ?: 0.0
            val newSigned = AccountingEngine.parseOpeningAdjDelta(updated.note) ?: 0.0
            AppPrefs.addOpeningAuditEntry(
                context,
                OpeningAuditEntry(
                    id = AccountingEngine.nextId(),
                    firmId = firm.id,
                    kind = "PARTY",
                    targetId = txn.partyId,
                    targetName = txn.partyName,
                    date = updated.date,
                    prevValue = oldSigned,
                    newValue = newSigned,
                    delta = AccountingEngine.round2(newSigned - oldSigned),
                    unitOrLabel = "₹",
                    reason = "Edited: ${note.trim().ifBlank { "Opening Adj updated" }}",
                    createdAt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                )
            )
        }
        Toast.makeText(context, "Saved & All Ledgers Adjusted!", Toast.LENGTH_SHORT).show()
        onBack()
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = { Text("${txn.type} #${txn.no}", fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (txn.type in AccountingEngine.INVOICE_TYPES) {
                        IconButton(onClick = { NativeExportUtils.generateThermalReceiptPdf(context, firm, txn, printingBank, party) }) {
                            Icon(Icons.Default.Receipt, contentDescription = "Thermal 80mm", tint = SuccessGreen)
                        }
                        IconButton(onClick = { NativeExportUtils.generateInvoicePdf(context, firm, txn, includeBankSign, partyShipAddr, pdfTemplate, printingBank, fitSinglePage, party) }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF", tint = BrandBlue)
                        }
                    } else if (isPartyPayment) {
                        IconButton(onClick = {
                            scope.launch {
                                val allFirmTxns = if (refTxns.isNotEmpty()) refTxns else withContext(Dispatchers.IO) { dao.getTxnsForFirm(firm.id) }
                                NativeExportUtils.sharePaymentReceiptText(context, firm, txn, party, allFirmTxns)
                            }
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share Text Receipt", tint = SuccessGreen)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                val allFirmTxns = if (refTxns.isNotEmpty()) refTxns else withContext(Dispatchers.IO) { dao.getTxnsForFirm(firm.id) }
                                NativeExportUtils.generatePaymentReceiptPdf(context, firm, txn, party, allFirmTxns, includeBankSign, printingBank, false)
                            }
                        }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Payment Receipt PDF", tint = BrandBlue)
                        }
                    }
                    IconButton(onClick = {
                        if (AppPrefs.isDateLocked(context, firm.id, txn.date)) {
                            Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                        } else if (AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank()) {
                            showPinGuard = "delete"
                        } else {
                            confirmDelete = true
                        }
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed)
                    }
                }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle)) {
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
                                onValueChange = { raw ->
                                    val clean = cleanNumericTyping(totalText, raw)
                                    totalText = clean
                                    if (isSinglePaymentType) paidText = clean
                                },
                                label = { Text(if (isSinglePaymentType && payMode == "Split") "Amount (₹ Auto)" else if (isPartyPayment) "Amount (₹)" else "Total (₹)") },
                                placeholder = { Text("0") },
                                readOnly = txn.type == "Loan EMI" || (isSinglePaymentType && payMode == "Split"),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            if (!isSinglePaymentType) {
                                OutlinedTextField(
                                    value = paidText,
                                    onValueChange = { raw -> if (payMode != "Split") paidText = cleanNumericTyping(paidText, raw) },
                                    readOnly = payMode == "Split",
                                    label = { Text(if (payMode == "Split") "Paid (₹ Auto)" else if (txn.type.contains("Return")) "Refund (₹)" else "Paid (₹)") },
                                    placeholder = { Text("0") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (isPartyPayment) {
                            OutlinedTextField(
                                value = payDiscText,
                                onValueChange = { payDiscText = cleanNumericTyping(payDiscText, it) },
                                label = { Text("Discount (₹ Optional)") },
                                placeholder = { Text("0") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                            val eAmt = (totalText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                            val eDisc = (payDiscText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                            if (eDisc > 0.0) {
                                Text(
                                    "Total Settled: ₹${fmtRcPrice(eAmt + eDisc)} (Amount ₹${fmtRcPrice(eAmt)} + Disc ₹${fmtRcPrice(eDisc)})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SuccessGreen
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
                                val modeOpts = if (supportsSplitEdit) listOf("Cash", "Bank / UPI", "Split", "Cheque") else listOf("Cash", "Bank / UPI", "Cheque")
                                modeOpts.forEach { m ->
                                    FilterChip(
                                        selected = payMode == m,
                                        onClick = {
                                            if (m == "Split" && payMode != "Split") {
                                                val baseVal = AccountingEngine.round2(
                                                    ((if (isSinglePaymentType) totalText else paidText).toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                                )
                                                splitTargetTotal = if (isSinglePaymentType) baseVal else (totalText.toDoubleOrNull() ?: txn.total).coerceAtLeast(0.0)
                                                if (splitCashText.isBlank() && splitBankText.isBlank() && baseVal > 0.0) {
                                                    if (payMode == "Bank / UPI") splitBankText = fmtRcPrice(baseVal)
                                                    else splitCashText = fmtRcPrice(baseVal)
                                                }
                                                val nextSum = AccountingEngine.round2(
                                                    (splitCashText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) +
                                                        (splitBankText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                                )
                                                if (isSinglePaymentType) {
                                                    totalText = if (nextSum > 0.0) fmtRcPrice(nextSum) else ""
                                                    paidText = totalText
                                                } else {
                                                    paidText = if (nextSum > 0.0) fmtRcPrice(nextSum) else ""
                                                }
                                            }
                                            payMode = m
                                        },
                                        label = { Text(m, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                        if (payMode == "Split") {
                            val splitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                            val targetAmt = if (isSinglePaymentType) splitTargetTotal else (totalText.toDoubleOrNull() ?: txn.total).coerceAtLeast(0.0)
                            Surface(
                                color = SurfaceTonal,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Split Payment Breakdown", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                        if (targetAmt > 0.005) {
                                            Text(
                                                "Fill Rest in Bank",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = SuccessGreen,
                                                modifier = Modifier.clickable {
                                                    val rem = AccountingEngine.round2((targetAmt - splitCashVal).coerceAtLeast(0.0))
                                                    splitBankText = if (rem > 0.0) fmtRcPrice(rem) else ""
                                                    val tot = AccountingEngine.round2(splitCashVal + rem)
                                                    if (isSinglePaymentType) {
                                                        totalText = if (tot > 0.0) fmtRcPrice(tot) else ""
                                                        paidText = totalText
                                                    } else {
                                                        paidText = if (tot > 0.0) fmtRcPrice(tot) else ""
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedTextField(
                                            value = splitCashText,
                                            onValueChange = { raw ->
                                                val clean = cleanNumericTyping(splitCashText, raw)
                                                splitCashText = clean
                                                val tot = AccountingEngine.round2((clean.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) + splitBankVal)
                                                if (isSinglePaymentType) {
                                                    totalText = if (tot > 0.0) fmtRcPrice(tot) else ""
                                                    paidText = totalText
                                                } else {
                                                    paidText = if (tot > 0.0) fmtRcPrice(tot) else ""
                                                }
                                            },
                                            singleLine = true,
                                            label = { Text("Cash (₹)") },
                                            placeholder = { Text("0") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = splitBankText,
                                            onValueChange = { raw ->
                                                val clean = cleanNumericTyping(splitBankText, raw)
                                                splitBankText = clean
                                                val tot = AccountingEngine.round2(splitCashVal + (clean.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0))
                                                if (isSinglePaymentType) {
                                                    totalText = if (tot > 0.0) fmtRcPrice(tot) else ""
                                                    paidText = totalText
                                                } else {
                                                    paidText = if (tot > 0.0) fmtRcPrice(tot) else ""
                                                }
                                            },
                                            singleLine = true,
                                            label = { Text("Bank / UPI (₹)") },
                                            placeholder = { Text("0") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        "Total Paid: ₹%.2f (Cash ₹%.2f + Bank ₹%.2f)".format(Locale.US, splitSum, splitCashVal, splitBankVal),
                                        fontSize = 10.8.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextMuted
                                    )
                                }
                            }
                        }
                        if ((payMode == "Bank / UPI" || payMode == "Split") && banks.isNotEmpty()) {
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
                            listOf("Boxed", "Traditional", "Tally", "Classic", "Compact").forEach { tpl ->
                                FilterChip(selected = pdfTemplate == tpl, onClick = { pdfTemplate = tpl }, label = { Text(tpl, fontSize = 10.sp) })
                            }
                        }
                    } else if (isPartyPayment) {
                        if (origBillAllocs.isNotEmpty()) {
                            Surface(
                                color = BgLight,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("Linked Bills (${origBillAllocs.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                    val billMap = refTxns.associateBy { it.id }
                                    origBillAllocs.forEach { a ->
                                        val b = billMap[a.txnId]
                                        val lbl = if (b != null) "${b.no.ifBlank { "Bill" }} • ${b.date}" else "Ref #${a.txnId.toString().takeLast(6)}"
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(lbl, fontSize = 11.sp, color = TextDark)
                                            Text("₹ %.2f".format(Locale.US, a.amount), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = SuccessGreen)
                                        }
                                    }
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = includeBankSign,
                                onClick = { includeBankSign = !includeBankSign },
                                label = { Text(if (includeBankSign) "Bank/Sign ON" else "Clean PDF", fontSize = 11.sp) }
                            )
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val allFirmTxns = if (refTxns.isNotEmpty()) refTxns else withContext(Dispatchers.IO) { dao.getTxnsForFirm(firm.id) }
                                        NativeExportUtils.sharePaymentReceiptText(context, firm, txn, party, allFirmTxns)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Share, null, tint = SuccessGreen, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("WhatsApp", fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        val allFirmTxns = if (refTxns.isNotEmpty()) refTxns else withContext(Dispatchers.IO) { dao.getTxnsForFirm(firm.id) }
                                        NativeExportUtils.generatePaymentReceiptPdf(context, firm, txn, party, allFirmTxns, includeBankSign, printingBank, false)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Receipt PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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

            if (txn.type in listOf("Delivery Challan", "Quotation", "Proforma Invoice", "Sale Order")) {
                OutlinedButton(
                    onClick = {
                        if (AppPrefs.isDateLocked(context, firm.id, txn.date) || AppPrefs.isDateLocked(context, firm.id, today)) {
                            Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                            return@OutlinedButton
                        }
                        scope.launch(Dispatchers.IO) {
                            try {
                                val convFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, firm.id))
                                val converted = AccountingEngine.convertTransaction(db, firm, txn, "Sale", today, AppPrefs.getFirmPrefixes(context, firm.id).prefixFor("Sale"), fyStartDate = convFyStart)
                                AppPrefs.recordAuditLog(context, firm.id, "EDIT", "Sale", converted.no, converted.partyName, txn.total, converted.total, "Converted from ${txn.type} #${txn.no}")
                                withContext(Dispatchers.Main) {
                                    val keptMsg = if (txn.type in AccountingEngine.NON_POSTING_TYPES) " (original kept)" else ""
                                    Toast.makeText(context, "Converted to Sale #${converted.no}$keptMsg!", Toast.LENGTH_SHORT).show()
                                    onBack()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Convert failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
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
                        if (AppPrefs.isDateLocked(context, firm.id, txn.date) || AppPrefs.isDateLocked(context, firm.id, today)) {
                            Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                            return@OutlinedButton
                        }
                        scope.launch(Dispatchers.IO) {
                            try {
                                val convFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, firm.id))
                                val converted = AccountingEngine.convertTransaction(db, firm, txn, "Purchase", today, AppPrefs.getFirmPrefixes(context, firm.id).prefixFor("Purchase"), fyStartDate = convFyStart)
                                AppPrefs.recordAuditLog(context, firm.id, "EDIT", "Purchase", converted.no, converted.partyName, txn.total, converted.total, "Converted from ${txn.type} #${txn.no}")
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Converted to Purchase #${converted.no} (original kept)!", Toast.LENGTH_SHORT).show()
                                    onBack()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Convert failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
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
                        if (AppPrefs.isDateLocked(context, firm.id, txn.date) || AppPrefs.isDateLocked(context, firm.id, date.trim().ifBlank { today })) {
                            Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val chkTotal = if (isSinglePaymentType && payMode == "Split") AccountingEngine.round2(splitCashVal + splitBankVal) else (totalText.toDoubleOrNull() ?: txn.total)
                        val chkDisc = if (isPartyPayment) (payDiscText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0
                        if (isPartyPayment && chkTotal <= 0.0 && chkDisc <= 0.0) {
                            Toast.makeText(context, "Amount ya Discount 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (!isPartyPayment && isSinglePaymentType && !isNonAmountAdjustType && chkTotal <= 0.0) {
                            Toast.makeText(context, "Amount 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (payMode == "Split" && splitBankVal > 0.005 && banks.isNotEmpty() && selectedBank == null) {
                            Toast.makeText(context, "Split Bank/UPI amount ke liye Bank Account select karein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank()) { showPinGuard = "edit"; return@Button }
                        performSaveEdit()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("Save Changes & Re-Apply Ledger", fontWeight = FontWeight.Bold, fontSize = 14.5.sp) }
            }
        }
    }

    showPinGuard?.let { action ->
        PinVerifyDialog(
            expectedPin = AppPrefs.getPin(context),
            actionLabel = if (action == "delete") "Delete Voucher" else "Edit Voucher",
            onVerified = {
                showPinGuard = null
                if (action == "delete") confirmDelete = true
                else performSaveEdit()
            },
            onDismiss = { showPinGuard = null }
        )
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
                        if (AppPrefs.isDateLocked(context, firm.id, txn.date)) {
                            Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        val delSummary = buildString {
                            append("Date: ${txn.date}")
                            if (txn.bankName.isNotBlank()) append(" • Bank: ${txn.bankName}")
                            val cn = AccountingEngine.stripInternalTags(txn.note).trim()
                            if (cn.isNotBlank()) append(" • ${cn.take(40)}")
                        }
                        scope.launch(Dispatchers.IO) {
                            try {
                                val affIds = AccountingEngine.safeParseBillLines(txn.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                                val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(firm.id), affIds)
                                AccountingEngine.deleteTransaction(db, txn, opRates)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = txn.id,
                                        firmId = firm.id,
                                        kind = "TXN",
                                        title = "${txn.type} #${txn.no.ifBlank { "-" }}",
                                        subtitle = txn.partyName.ifBlank { txn.date },
                                        amount = txn.total,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(txn)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firm.id, txn.id)
                                AppPrefs.recordAuditLog(context, firm.id, "DELETE", txn.type, txn.no, txn.partyName, txn.total, 0.0, delSummary)
                                if (txn.type == "Opening Adj") {
                                    val oldSigned = AccountingEngine.parseOpeningAdjDelta(txn.note) ?: 0.0
                                    AppPrefs.addOpeningAuditEntry(
                                        context,
                                        OpeningAuditEntry(
                                            id = AccountingEngine.nextId(),
                                            firmId = firm.id,
                                            kind = "PARTY",
                                            targetId = txn.partyId,
                                            targetName = txn.partyName,
                                            date = txn.date,
                                            prevValue = oldSigned,
                                            newValue = 0.0,
                                            delta = AccountingEngine.round2(-oldSigned),
                                            unitOrLabel = "₹",
                                            reason = "Voucher Deleted & Rolled Back",
                                            createdAt = delTime
                                        )
                                    )
                                }
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Moved to Recycle Bin & Rolled Back", Toast.LENGTH_SHORT).show()
                                    onBack()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

private val RateCardNavy = Color(0xFF0F2942)
private val RateCardCrimson = Color(0xFF9F1239)

private fun fmtRcPrice(v: Double): String =
    if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v)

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
    var metaRefreshTick by remember { mutableStateOf(0) }
    var showHidden by remember { mutableStateOf(false) }

    val hiddenIds = remember(firm.id, metaRefreshTick) {
        AppPrefs.getRateCardHiddenItemIds(context, firm.id)
    }

    val visibleItems = remember(items, hiddenIds, showHidden) {
        if (showHidden) items else items.filterNot { it.id in hiddenIds }
    }

    val filtered = remember(visibleItems, search, metaRefreshTick) {
        if (search.isBlank()) visibleItems
        else {
            val q = search.trim()
            visibleItems.filter { itm ->
                val meta = AppPrefs.getItemMeta(context, itm.id)
                itm.name.contains(q, ignoreCase = true) ||
                    itm.hsn.contains(q, ignoreCase = true) ||
                    (meta.rateRangeGroup?.contains(q, ignoreCase = true) == true) ||
                    (meta.packingLabel?.contains(q, ignoreCase = true) == true) ||
                    parseVariants(itm.variantsJson).any { it.name.contains(q, ignoreCase = true) }
            }
        }
    }

    val sections = remember(filtered, wholesaleMode, metaRefreshTick) {
        NativeExportUtils.buildRateCardSections(context, filtered, wholesaleMode)
    }

    val existingRangeTitles = remember(items, metaRefreshTick) {
        items.mapNotNull { itm ->
            AppPrefs.getItemMeta(context, itm.id).rateRangeGroup?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
        }.distinct().sorted()
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = { Text("Rate Card", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        IconButton(onClick = { NativeExportUtils.generateRateCardPdf(context, firm, filtered, wholesaleMode) }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Export Rate Card PDF", tint = RateCardCrimson)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).imePadding().fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(selected = wholesaleMode, onClick = { wholesaleMode = true }, label = { Text("Wholesale (GST Incl.)", fontSize = 11.5.sp) })
                FilterChip(selected = !wholesaleMode, onClick = { wholesaleMode = false }, label = { Text("Retail", fontSize = 11.5.sp) })
                if (hiddenIds.isNotEmpty()) {
                    FilterChip(
                        selected = showHidden,
                        onClick = { showHidden = !showHidden },
                        label = { Text(if (showHidden) "Showing Hidden (${hiddenIds.size})" else "Hidden (${hiddenIds.size})", fontSize = 11.5.sp) }
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text("${filtered.size} Items • ${sections.size} Ranges", fontSize = 11.5.sp, color = TextMuted)
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search item, range, size or HSN...", color = TextMuted) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = primaryTone, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = SurfaceTonal,
                    focusedBorderColor = primaryTone,
                    unfocusedBorderColor = BorderSubtle
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (sections.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Koi item nahi mila.", color = TextMuted, fontSize = 13.5.sp)
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(sections, key = { "${it.index}_${it.title}" }) { sec ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Numbered Range Heading (e.g. 1. BLOOMER RANGE)
                            Text(
                                "${sec.index}. ${sec.title}",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = RateCardNavy,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )

                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(10.dp),
                                shadowElevation = 1.dp,
                                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    // Dark Navy Column Header Bar
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(RateCardNavy)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Size", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(1.25f))
                                        Text("Rate (₹)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.78f).padding(end = 6.dp))
                                        Text("Packing", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(0.95f))
                                        Text("Remarks", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(1.05f))
                                    }

                                    sec.items.forEachIndexed { blkIdx, blk ->
                                        // Main Item Sub-Heading Row (e.g. BLOOMER PRINCE (BOX) — 10 Pcs Box Packing)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(Color(0xFFF1F5F9))
                                                .clickable { editingItem = blk.item }
                                                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(modifier = Modifier.weight(1f).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    blk.heading,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = RateCardNavy,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (blk.packingHeader.isNotBlank()) {
                                                    Text(
                                                        " — ${blk.packingHeader}",
                                                        fontSize = 10.5.sp,
                                                        color = RateCardCrimson,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                val isItemHidden = blk.item.id in hiddenIds
                                                IconButton(
                                                    onClick = {
                                                        AppPrefs.setRateCardItemHidden(context, firm.id, blk.item.id, !isItemHidden)
                                                        metaRefreshTick++
                                                        Toast.makeText(
                                                            context,
                                                            if (!isItemHidden) "${blk.item.name} rate card se hataya gaya" else "${blk.item.name} rate card me wapas add kiya gaya",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        if (isItemHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                                        contentDescription = if (isItemHidden) "Add back to Rate Card" else "Hide from Rate Card",
                                                        tint = if (isItemHidden) SuccessGreen else TextMuted,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Icon(
                                                    Icons.Default.Edit,
                                                    contentDescription = "Edit Variant Rates",
                                                    tint = BrandBlue,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = Color(0xFFE2E8F0))

                                        // Grouped Same-Rate Variant Rows
                                        blk.rows.forEachIndexed { rIdx, r ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(if (rIdx % 2 == 1) Color(0xFFFAFCFF) else Color.White)
                                                    .clickable { editingItem = blk.item }
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    r.sizesLabel,
                                                    fontSize = 12.sp,
                                                    color = TextDark,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.weight(1.25f).padding(end = 4.dp)
                                                )
                                                Text(
                                                    "₹${fmtRcPrice(r.rate)}",
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = RateCardNavy,
                                                    textAlign = TextAlign.End,
                                                    modifier = Modifier.weight(0.78f).padding(end = 6.dp)
                                                )
                                                Text(
                                                    r.packing,
                                                    fontSize = 10.8.sp,
                                                    color = Color(0xFF334155),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(0.95f).padding(end = 4.dp)
                                                )
                                                Text(
                                                    r.remark,
                                                    fontSize = 10.5.sp,
                                                    color = TextMuted,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1.05f)
                                                )
                                            }
                                            if (rIdx < blk.rows.lastIndex || blkIdx < sec.items.lastIndex) {
                                                HorizontalDivider(color = Color(0xFFE2E8F0))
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

    editingItem?.let { target ->
        VariantRateCardEditDialog(
            item = target,
            isWholesaleMode = wholesaleMode,
            existingRanges = existingRangeTitles,
            onDismiss = { editingItem = null },
            onSave = { updatedItem, updatedMeta ->
                AppPrefs.setItemMeta(context, updatedItem.id, updatedMeta)
                onSaveItem(updatedItem)
                metaRefreshTick += 1
                editingItem = null
                Toast.makeText(context, "Rate Card Updated!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

private data class RcVariantDraft(
    val orig: SizeVariant,
    val rateText: String,
    val remarkText: String
)

@Composable
private fun VariantRateCardEditDialog(
    item: ItemEntity,
    isWholesaleMode: Boolean,
    existingRanges: List<String>,
    onDismiss: () -> Unit,
    onSave: (ItemEntity, ItemExtraMeta) -> Unit
) {
    val context = LocalContext.current
    val curMeta = remember(item.id) { AppPrefs.getItemMeta(context, item.id) }
    val rawVariants = remember(item.id) {
        parseVariants(item.variantsJson).sortedWith { a, b -> NativeExportUtils.compareSizeNames(a.name, b.name) }
    }

    var rangeText by remember(item.id) { mutableStateOf(curMeta.rateRangeGroup.orEmpty()) }
    var packingText by remember(item.id) { mutableStateOf(curMeta.packingLabel.orEmpty()) }
    var defaultRemarkText by remember(item.id) { mutableStateOf(curMeta.rateRemark.orEmpty()) }
    var wholeText by remember(item.id) { mutableStateOf(fmtRcPrice(item.wholeRate)) }
    var saleText by remember(item.id) { mutableStateOf(fmtRcPrice(item.saleRate)) }
    var gstText by remember(item.id) { mutableStateOf(fmtRcPrice(item.gst)) }
    var unitText by remember(item.id) { mutableStateOf(item.unit) }

    val drafts = remember(item.id, isWholesaleMode) {
        mutableStateListOf<RcVariantDraft>().apply {
            rawVariants.forEach { v ->
                val eff = if (isWholesaleMode) {
                    if (v.wholeRate > 0.0) v.wholeRate else if (v.rate > 0.0) v.rate else item.wholeRate
                } else {
                    if (v.rate > 0.0) v.rate else item.saleRate
                }
                add(
                    RcVariantDraft(
                        orig = v,
                        rateText = if (eff > 0.0) fmtRcPrice(eff) else "",
                        remarkText = v.remark.orEmpty()
                    )
                )
            }
        }
    }

    val bulkSelected = remember(item.id) { mutableStateListOf<Int>() }
    var bulkRateText by remember { mutableStateOf("") }
    var bulkRemarkText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(item.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(
                    if (isWholesaleMode) "Editing Wholesale Variant Rates" else "Editing Retail Variant Rates",
                    fontSize = 11.sp,
                    color = BrandBlue,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = rangeText,
                    onValueChange = { rangeText = it },
                    label = { Text("Range / Category Heading") },
                    placeholder = { Text("e.g. BLOOMER RANGE") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (existingRanges.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        existingRanges.forEach { rg ->
                            FilterChip(
                                selected = rangeText.equals(rg, ignoreCase = true),
                                onClick = { rangeText = rg },
                                label = { Text(rg, fontSize = 10.sp) }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = packingText,
                        onValueChange = { packingText = it },
                        label = { Text("Packing Label") },
                        placeholder = { Text("10 Pcs / Box") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = unitText,
                        onValueChange = { unitText = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(0.75f)
                    )
                }
                OutlinedTextField(
                    value = defaultRemarkText,
                    onValueChange = { defaultRemarkText = it },
                    label = { Text("Default Remark") },
                    placeholder = { Text("GST Included") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = wholeText,
                        onValueChange = { wholeText = it },
                        label = { Text("Whole (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = saleText,
                        onValueChange = { saleText = it },
                        label = { Text("Retail (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = gstText,
                    onValueChange = { gstText = it },
                    label = { Text("GST %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                if (drafts.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Text("Bulk Apply Same Rate to Sizes", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = RateCardNavy)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        drafts.forEachIndexed { idx, d ->
                            val sel = idx in bulkSelected
                            FilterChip(
                                selected = sel,
                                onClick = { if (sel) bulkSelected.remove(idx) else bulkSelected.add(idx) },
                                label = { Text(d.orig.name, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = bulkRateText,
                            onValueChange = { bulkRateText = it },
                            label = { Text("Rate ₹") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(0.85f)
                        )
                        OutlinedTextField(
                            value = bulkRemarkText,
                            onValueChange = { bulkRemarkText = it },
                            label = { Text("Remark (Opt)") },
                            singleLine = true,
                            modifier = Modifier.weight(1.15f)
                        )
                    }
                    Button(
                        onClick = {
                            if (bulkSelected.isNotEmpty() && bulkRateText.isNotBlank()) {
                                bulkSelected.forEach { idx ->
                                    val cur = drafts[idx]
                                    drafts[idx] = cur.copy(
                                        rateText = bulkRateText.trim(),
                                        remarkText = if (bulkRemarkText.isNotBlank()) bulkRemarkText.trim() else cur.remarkText
                                    )
                                }
                                bulkSelected.clear()
                                bulkRateText = ""
                                bulkRemarkText = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        modifier = Modifier.fillMaxWidth().height(36.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Apply to Selected (${bulkSelected.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Text("Variant-wise Rates (${drafts.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = RateCardNavy)
                    drafts.forEachIndexed { idx, d ->
                        Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(d.orig.name, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = RateCardNavy, modifier = Modifier.width(44.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                OutlinedTextField(
                                    value = d.rateText,
                                    onValueChange = { drafts[idx] = d.copy(rateText = it) },
                                    label = { Text("₹") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(0.85f)
                                )
                                OutlinedTextField(
                                    value = d.remarkText,
                                    onValueChange = { drafts[idx] = d.copy(remarkText = it) },
                                    label = { Text("Remark") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.25f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val updatedVariants = drafts.map { d ->
                        val parsedRate = d.rateText.toDoubleOrNull() ?: 0.0
                        val rem = d.remarkText.trim().takeIf { it.isNotEmpty() }
                        if (isWholesaleMode) {
                            d.orig.copy(wholeRate = parsedRate, remark = rem)
                        } else {
                            d.orig.copy(rate = parsedRate, remark = rem)
                        }
                    }
                    val updItem = item.copy(
                        wholeRate = wholeText.toDoubleOrNull() ?: item.wholeRate,
                        saleRate = saleText.toDoubleOrNull() ?: item.saleRate,
                        gst = gstText.toDoubleOrNull() ?: item.gst,
                        unit = unitText.trim().ifBlank { item.unit },
                        variantsJson = if (rawVariants.isNotEmpty()) variantsToJson(updatedVariants) else item.variantsJson
                    )
                    val updMeta = curMeta.copy(
                        rateRangeGroup = rangeText.trim().uppercase(Locale.US).takeIf { it.isNotEmpty() },
                        packingLabel = packingText.trim().takeIf { it.isNotEmpty() },
                        rateRemark = defaultRemarkText.trim().takeIf { it.isNotEmpty() }
                    )
                    onSave(updItem, updMeta)
                }
            ) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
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
                    title = { Text("Bank, Cash & Desk", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.24f)),
                            modifier = Modifier.padding(end = 10.dp).clip(RoundedCornerShape(10.dp)).clickable { showAddBank = true }
                        ) {
                            Text("+ Bank", color = primaryTone, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).imePadding().fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = SuccessLight, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.25f))) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Cash in Hand (Est.)", fontSize = 11.5.sp, color = Color(0xFF334155), fontWeight = FontWeight.Medium, maxLines = 1)
                        Text("₹ %.2f".format(cashBalance), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = if (cashBalance >= 0) SuccessGreen else SaleRed, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { showCashAdjust = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = primaryTone),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.28f))
                        ) { Text("Adjust", fontWeight = FontWeight.Bold) }
                        Button(
                            onClick = { if (banks.isNotEmpty()) showBankTransfer = true else showTransfer = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White)
                        ) { Text("Transfer", fontWeight = FontWeight.Bold) }
                    }
                }
            }

            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("banks" to "Banks", "cheques" to "Cheques", "loans" to "Loans", "godowns" to "Godowns").forEach { (k, lbl) ->
                        TabPill(lbl, tab == k, Modifier.weight(1f)) { tab = k }
                    }
                }
            }

            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            dao.insertBank(BankEntity(id = AccountingEngine.nextId(), firmId = firmId, name = bName.trim(), ac = ac.trim(), opening = opening.toDoubleOrNull() ?: 0.0))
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
                    if (AppPrefs.isDateLocked(context, firmId, today)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.saveNewTransaction(
                                db,
                                TxnEntity(
                                    id = AccountingEngine.nextId(),
                                    firmId = firmId,
                                    type = "Cash Adjust",
                                    date = today,
                                    partyName = if (isAdd) "Cash Adjust (+)" else "Cash Adjust (-)",
                                    total = amt,
                                    paidAmt = amt,
                                    payMode = "Cash",
                                    note = AccountingEngine.encodeAdjustDirTag("", isAdd)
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
                    if (AppPrefs.isDateLocked(context, firmId, today)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.saveNewTransaction(
                                db,
                                TxnEntity(
                                    id = AccountingEngine.nextId(),
                                    firmId = firmId,
                                    type = "Bank Transfer",
                                    date = today,
                                    partyName = if (isDeposit) "Cash → ${targetBank.name}" else "${targetBank.name} → Cash",
                                    total = amt,
                                    paidAmt = amt,
                                    payMode = "Cash",
                                    bankName = targetBank.name,
                                    note = AccountingEngine.encodeBankTransferTag(
                                        if (isDeposit) "Cash" else targetBank.name,
                                        if (isDeposit) targetBank.name else "Cash"
                                    )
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
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    if (AppPrefs.isDateLocked(context, firmId, today)) {
                        Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    if (amt > 0 && fromP.id != toP.id) {
                        scope.launch(Dispatchers.IO) {
                            AccountingEngine.saveNewTransaction(
                                db,
                                TxnEntity(
                                    id = AccountingEngine.nextId(),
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
