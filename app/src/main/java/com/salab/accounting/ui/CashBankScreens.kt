package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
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
import androidx.room.withTransaction


// ---------- SHARED BALANCE HELPERS ----------

fun isCashAdjustTxn(t: TxnEntity): Boolean {
    return t.type == "Cash Adjust" ||
        (t.type == "Payment-In" && t.partyName.startsWith("Cash Adjust")) ||
        (t.type == "Expense" && t.partyName.startsWith("Cash Adjust"))
}

fun isBankAdjustTxn(t: TxnEntity): Boolean = t.type == "Bank Adjust"

fun calcCashImpact(t: TxnEntity): Double = AccountingEngine.cashImpactOf(t)

fun calcBankImpact(t: TxnEntity, bankName: String): Double = AccountingEngine.bankImpactOf(t, bankName)

fun calcUnassignedBankNet(txns: List<TxnEntity>, knownBankNamesLower: Set<String> = emptySet()): Pair<Int, Double> {
    val list = txns.filter { AccountingEngine.isUnassignedBankTxn(it, knownBankNamesLower) }
    val net = list.sumOf { AccountingEngine.unassignedBankImpactOf(it, knownBankNamesLower) }
    return list.size to net
}

fun calcTotalCashBalance(txns: List<TxnEntity>): Double = txns.sumOf { calcCashImpact(it) }

fun calcBankLiveBalance(bank: BankEntity, txns: List<TxnEntity>): Double =
    bank.opening + txns.sumOf { calcBankImpact(it, bank.name) }

fun calcTotalBanksLiveBalance(banks: List<BankEntity>, txns: List<TxnEntity>): Double =
    banks.sumOf { calcBankLiveBalance(it, txns) }

internal fun fmtTxnAmountClean(v: Double): String {
    val a = kotlin.math.abs(v)
    return if (a % 1.0 == 0.0) "₹ %.0f".format(Locale.US, a) else "₹ %.2f".format(Locale.US, a)
}

internal fun formatTxnDateLong(iso: String): String {
    return try {
        val inp = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val out = SimpleDateFormat("dd MMM yyyy", Locale.US)
        val d = inp.parse(iso)
        if (d != null) out.format(d) else iso
    } catch (_: Exception) { iso }
}

internal fun moneyRowTitle(t: TxnEntity): String = when {
    t.type == "Bank Transfer" -> {
        val link = AccountingEngine.parseBankTransferLink(t)
        if (link != null) {
            when {
                link.first.equals("Cash", true) -> "Cash Deposit (${link.second})"
                link.second.equals("Cash", true) -> "Bank Withdrawal (${link.first})"
                else -> "Transfer (${link.first} → ${link.second})"
            }
        } else t.partyName.ifBlank { "Bank Transfer" }
    }
    t.type == "Cash Adjust" || isCashAdjustTxn(t) -> t.partyName.ifBlank { "Cash Adjust" }
    t.type == "Bank Adjust" -> t.partyName.ifBlank { "Bank Adjust" }
    t.partyName.isNotBlank() -> "${t.type} - ${t.partyName}"
    else -> t.type
}

internal fun moneyAuditDiff(oldT: TxnEntity, newT: TxnEntity): String = buildString {
    if (oldT.date != newT.date) append("Date ${oldT.date}→${newT.date} ")
    if (oldT.partyName != newT.partyName) append("${oldT.partyName}→${newT.partyName} ")
    if (oldT.bankName != newT.bankName && (oldT.bankName.isNotBlank() || newT.bankName.isNotBlank())) {
        append("Bank ${oldT.bankName.ifBlank { "-" }}→${newT.bankName.ifBlank { "-" }} ")
    }
    if (isEmpty()) {
        append("Date: ${newT.date}")
        if (newT.bankName.isNotBlank()) append(" • Bank: ${newT.bankName}")
    }
    val cleanNote = AccountingEngine.stripInternalTags(newT.note).trim()
    if (cleanNote.isNotBlank()) append(" • ${cleanNote.take(40)}")
}.trim()


// ---------- REDESIGNED CASH IN-HAND SHEET (Matches Screenshot 1000179707.jpg) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashInHandSheet(
    firm: FirmEntity,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    dao: AppDao,
    openAdjustOnStart: Boolean = false,
    onBack: () -> Unit,
    onEditNormalTxn: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    var showCashAdjust by remember { mutableStateOf(openAdjustOnStart) }
    var editingCashAdjust by remember { mutableStateOf<TxnEntity?>(null) }
    var showTransfer by remember { mutableStateOf(false) }
    var editingTransfer by remember { mutableStateOf<TxnEntity?>(null) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var recFilter by remember { mutableStateOf("all") } // all, cleared, pending
    var recRefreshTick by remember { mutableStateOf(0) }
    val reconciledIds = remember(firm.id, recRefreshTick) { AppPrefs.getReconciledTxnIds(context, firm.id) }

    val cashEntries = remember(txns) {
        txns.mapNotNull { t ->
            val imp = calcCashImpact(t)
            if (imp != 0.0 || isCashAdjustTxn(t)) t to imp else null
        }
    }
    val cashBalance = cashEntries.sumOf { it.second }
    val clearedCashBalance = remember(cashEntries, reconciledIds) { cashEntries.filter { it.first.id in reconciledIds }.sumOf { it.second } }
    val clearedCashCount = remember(cashEntries, reconciledIds) { cashEntries.count { it.first.id in reconciledIds } }
    val pendingCashCount = cashEntries.size - clearedCashCount
    val shown = remember(cashEntries, searchQuery, recFilter, reconciledIds) {
        cashEntries.filter { (t, _) ->
            val matchRec = when (recFilter) {
                "cleared" -> t.id in reconciledIds
                "pending" -> t.id !in reconciledIds
                else -> true
            }
            val matchSearch = searchQuery.isBlank() ||
                moneyRowTitle(t).contains(searchQuery, true) || t.date.contains(searchQuery, true) || t.note.contains(searchQuery, true)
            matchRec && matchSearch
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = {
                        if (searchOpen) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = TextDark, fontSize = 15.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) Text("Search cash entries...", color = TextMuted, fontSize = 14.5.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text("Cash In-Hand", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark)
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = !searchOpen
                        }) {
                            Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search", tint = TextDark)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = CardWhite, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (banks.isNotEmpty()) {
                                    editingTransfer = null
                                    showTransfer = true
                                } else {
                                    Toast.makeText(context, "Pehle ek Bank Account add karein", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Bank Transfer", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { editingCashAdjust = null; showCashAdjust = true },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Adjust Cash", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Soft Mint Current Cash Balance Card (exact screenshot vibe!)
            item {
                Surface(
                    color = SuccessLight,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.26f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Current Cash Balance", fontSize = 13.5.sp, color = Color(0xFF334155))
                            Text(
                                "₹ %.2f".format(Locale.US, cashBalance),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (cashBalance >= 0) SuccessGreen else SaleRed,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Cleared: ₹ %.2f  •  Pending: ₹ %.2f".format(Locale.US, clearedCashBalance, cashBalance - clearedCashBalance),
                                fontSize = 11.sp,
                                color = TextMuted,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.28f)),
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).clickable {
                                NativeExportUtils.generateCashStatementPdf(context, firm, cashEntries, cashBalance)
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Cash Statement PDF", tint = SuccessGreen, modifier = Modifier.size(21.dp))
                            }
                        }
                    }
                }
            }

            // Reconciliation Filter Chips
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = recFilter == "all", onClick = { recFilter = "all" }, label = { Text("All (${cashEntries.size})", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "cleared", onClick = { recFilter = "cleared" }, label = { Text("Cleared ($clearedCashCount)", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "pending", onClick = { recFilter = "pending" }, label = { Text("Pending ($pendingCashCount)", fontSize = 11.sp) })
                }
            }

            // Column Headers
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transaction Details (Tap icon to Clear)", fontSize = 12.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    Text("Amount", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                }
            }

            if (shown.isEmpty()) {
                item {
                    Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(32.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi koi cash entry nahi hai", color = TextMuted, fontSize = 13.5.sp)
                        }
                    }
                }
            } else {
                items(shown, key = { it.first.id }) { (t, impact) ->
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth().clickable {
                            when {
                                isCashAdjustTxn(t) -> { editingCashAdjust = t; showCashAdjust = true }
                                t.type == "Bank Transfer" -> { editingTransfer = t; showTransfer = true }
                                else -> onEditNormalTxn(t)
                            }
                        }
                    ) {
                        val isRec = t.id in reconciledIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val nowClr = AppPrefs.toggleTxnReconciled(context, firm.id, t.id)
                                    recRefreshTick++
                                    Toast.makeText(context, if (nowClr) "Marked Cleared" else "Marked Pending", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (isRec) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = "Toggle Cleared",
                                    tint = if (isRec) SuccessGreen else TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    moneyRowTitle(t),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatTxnDateLong(t.date)}  •  ${if (isRec) "Cleared" else "Pending"}",
                                    fontSize = 11.5.sp,
                                    color = if (isRec) SuccessGreen else TextMuted
                                )
                            }
                            Text(
                                fmtTxnAmountClean(impact),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (impact >= 0) SuccessGreen else SaleRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCashAdjust) {
        CashAdjustDialog(
            firmId = firm.id,
            currentBalance = cashBalance,
            existing = editingCashAdjust,
            onDismiss = { showCashAdjust = false; editingCashAdjust = null },
            onDelete = editingCashAdjust?.let { target -> { showCashAdjust = false; editingCashAdjust = null; deletingTxn = target } },
            onSave = { updatedTxn ->
                val prevCash = editingCashAdjust
                if (AppPrefs.isDateLocked(context, firm.id, updatedTxn.date) || (prevCash != null && AppPrefs.isDateLocked(context, firm.id, prevCash.date))) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@CashAdjustDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        if (prevCash == null) AccountingEngine.saveNewTransaction(db, updatedTxn)
                        else {
                            AccountingEngine.replaceTransaction(db, prevCash, updatedTxn)
                            AppPrefs.recordAuditLog(
                                context, firm.id, "EDIT", updatedTxn.type, updatedTxn.no,
                                updatedTxn.partyName, prevCash.total, updatedTxn.total,
                                moneyAuditDiff(prevCash, updatedTxn)
                            )
                        }
                        withContext(Dispatchers.Main) {
                            showCashAdjust = false
                            editingCashAdjust = null
                            Toast.makeText(context, if (prevCash == null) "Cash Adjusted!" else "Cash Entry Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    if (showTransfer && banks.isNotEmpty()) {
        BankTransferDialog(
            firmId = firm.id,
            banks = banks,
            existing = editingTransfer,
            initialMode = "cash_to_bank",
            onDismiss = { showTransfer = false; editingTransfer = null },
            onDelete = editingTransfer?.let { target -> { showTransfer = false; editingTransfer = null; deletingTxn = target } },
            onSave = { updatedTxn ->
                val prevTransfer = editingTransfer
                if (AppPrefs.isDateLocked(context, firm.id, updatedTxn.date) || (prevTransfer != null && AppPrefs.isDateLocked(context, firm.id, prevTransfer.date))) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@BankTransferDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        if (prevTransfer == null) AccountingEngine.saveNewTransaction(db, updatedTxn)
                        else {
                            AccountingEngine.replaceTransaction(db, prevTransfer, updatedTxn)
                            AppPrefs.recordAuditLog(
                                context, firm.id, "EDIT", updatedTxn.type, updatedTxn.no,
                                updatedTxn.partyName, prevTransfer.total, updatedTxn.total,
                                moneyAuditDiff(prevTransfer, updatedTxn)
                            )
                        }
                        withContext(Dispatchers.Main) {
                            showTransfer = false
                            editingTransfer = null
                            Toast.makeText(context, "Transfer Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Transfer save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    deletingTxn?.let { target ->
        var cashPinOk by remember(target.id) { mutableStateOf(!(AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank())) }
        if (!cashPinOk) {
            PinVerifyDialog(expectedPin = AppPrefs.getPin(context), actionLabel = "Delete Cash Entry", onVerified = { cashPinOk = true }, onDismiss = { deletingTxn = null })
        } else AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete Cash Entry?", fontWeight = FontWeight.Bold) },
            text = {
                Text("\"${moneyRowTitle(target)}\" (₹ %.2f) delete karna chahte hain?".format(target.total))
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        if (AppPrefs.isDateLocked(context, firm.id, target.date)) {
                            Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                            deletingTxn = null
                            return@Button
                        }
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        deletingTxn = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                AccountingEngine.deleteTransaction(db, target)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = target.id,
                                        firmId = firm.id,
                                        kind = "TXN",
                                        title = "${target.type} #${target.no.ifBlank { "-" }}",
                                        subtitle = target.partyName.ifBlank { target.date },
                                        amount = target.total,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(target)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firm.id, target.id)
                                val sum = buildString {
                                    append("Date: ${target.date}")
                                    if (target.bankName.isNotBlank()) append(" • Bank: ${target.bankName}")
                                    val cn = AccountingEngine.stripInternalTags(target.note).trim()
                                    if (cn.isNotBlank()) append(" • ${cn.take(40)}")
                                }
                                AppPrefs.recordAuditLog(context, firm.id, "DELETE", target.type, target.no, target.partyName, target.total, 0.0, sum)
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Moved to Recycle Bin & Adjusted", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
        )
    }
}

// ---------- REDESIGNED BANK ACCOUNTS LIST + BANK DETAILS + 2x2 DEPOSIT/WITHDRAW SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankAccountsSheet(
    firm: FirmEntity,
    banks: List<BankEntity>,
    txns: List<TxnEntity>,
    dao: AppDao,
    openAddOnStart: Boolean = false,
    onBack: () -> Unit,
    onEditNormalTxn: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    var selectedBankId by remember { mutableStateOf<Long?>(null) }
    var printingBankId by remember(firm.id) { mutableStateOf(AppPrefs.getPrintingBankId(context, firm.id)) }
    var showAddEditBank by remember { mutableStateOf(openAddOnStart) }
    var editingBank by remember { mutableStateOf<BankEntity?>(null) }
    var showActionSheet by remember { mutableStateOf(false) }
    var actionTargetBank by remember { mutableStateOf<BankEntity?>(null) }
    var adjustingBank by remember { mutableStateOf<BankEntity?>(null) }
    var transferMode by remember { mutableStateOf<String?>(null) }
    var deletingBank by remember { mutableStateOf<BankEntity?>(null) }
    var deleteLinkedEntries by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    fun togglePrintingBank(bankId: Long) {
        val next = if (printingBankId == bankId) 0L else bankId
        printingBankId = next
        AppPrefs.setPrintingBankId(context, firm.id, next)
        Toast.makeText(
            context,
            if (next != 0L) "Ye bank ab invoice par print hoga!" else "Invoice bank print off kiya",
            Toast.LENGTH_SHORT
        ).show()
    }

    val selectedBank = banks.find { it.id == selectedBankId }
    if (selectedBank != null) {
        BankDetailLedgerSheet(
            firm = firm,
            bank = selectedBank,
            banks = banks,
            txns = txns,
            dao = dao,
            isPrinting = printingBankId == selectedBank.id,
            onTogglePrinting = { togglePrintingBank(selectedBank.id) },
            onBack = { selectedBankId = null },
            onEditBank = { editingBank = selectedBank; showAddEditBank = true },
            onOpenDepositWithdraw = { actionTargetBank = selectedBank; showActionSheet = true },
            onEditNormalTxn = onEditNormalTxn
        )
    } else {
        val filteredBanks = remember(banks, searchQuery) {
            if (searchQuery.isBlank()) banks
            else banks.filter { it.name.contains(searchQuery, true) || it.ac.contains(searchQuery, true) }
        }

        val primaryTone = MaterialTheme.colorScheme.primary
        val primarySoft = MaterialTheme.colorScheme.primaryContainer
        val canvasBg = MaterialTheme.colorScheme.background
        Scaffold(
            containerColor = canvasBg,
            topBar = {
                Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                        title = {
                            if (searchOpen) {
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = TextDark, fontSize = 15.sp),
                                    decorationBox = { inner ->
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            if (searchQuery.isEmpty()) Text("Search banks...", color = TextMuted, fontSize = 14.5.sp)
                                            inner()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Text("Bank Accounts", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark)
                            }
                        },
                        actions = {
                            IconButton(onClick = {
                                if (searchOpen && searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = !searchOpen
                            }) {
                                Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search", tint = TextDark)
                            }
                        }
                    )
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                }
            },
            bottomBar = {
                Surface(color = CardWhite, shadowElevation = 10.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { editingBank = null; showAddEditBank = true },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Add Bank", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    if (banks.isNotEmpty()) {
                                        actionTargetBank = banks.first()
                                        showActionSheet = true
                                    } else {
                                        Toast.makeText(context, "Pehle ek Bank Account add karein", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Deposit / Withdraw", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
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
                if (filteredBanks.isEmpty()) {
                    item {
                        Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.padding(36.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    if (banks.isEmpty()) "Koi bank account add nahi hai.\nNeeche 'Add Bank' button dabayein."
                                    else "Search me koi bank nahi mila.",
                                    color = TextMuted,
                                    fontSize = 13.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(filteredBanks, key = { it.id }) { b ->
                        val liveBal = calcBankLiveBalance(b, txns)
                        val isPrint = printingBankId == b.id
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable { selectedBankId = b.id }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        b.name.uppercase(),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = TextDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Text(
                                        "₹ %.2f".format(Locale.US, liveBal),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = if (liveBal >= 0) SuccessGreen else SaleRed,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (b.ac.isNotBlank()) {
                                    Text(b.ac, fontSize = 14.sp, color = Color(0xFF334155))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PrintingBadgePill(isPrinting = isPrint, onClick = { togglePrintingBank(b.id) })
                                    IconButton(
                                        modifier = Modifier.size(40.dp),
                                        onClick = { NativeExportUtils.shareBankDetailsText(context, firm, b, liveBal) }
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = "Share Bank Details", tint = TextMuted, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 2x2 Deposit / Withdraw Action Bottom Sheet (Matches screenshot 1000179706.jpg!)
    if (showActionSheet && banks.isNotEmpty()) {
        val tBank = actionTargetBank ?: banks.first()
        DepositWithdrawBottomSheet(
            onDismiss = { showActionSheet = false },
            onSelect = { action ->
                showActionSheet = false
                when (action) {
                    "bank_to_cash" -> transferMode = "bank_to_cash"
                    "cash_to_bank" -> transferMode = "cash_to_bank"
                    "bank_to_bank" -> {
                        if (banks.size < 2) Toast.makeText(context, "Bank to Bank ke liye kam se kam 2 bank add karein", Toast.LENGTH_SHORT).show()
                        else transferMode = "bank_to_bank"
                    }
                    "adjust" -> adjustingBank = tBank
                }
            }
        )
    }

    if (showAddEditBank) {
        AddEditBankDialog(
            firmId = firm.id,
            existing = editingBank,
            onDismiss = { showAddEditBank = false; editingBank = null },
            onDelete = editingBank?.let { target ->
                {
                    showAddEditBank = false
                    editingBank = null
                    deleteLinkedEntries = false
                    deletingBank = target
                }
            },
            onSave = { updated ->
                val isNew = editingBank == null
                val oldName = editingBank?.name
                val shouldSetPrint = isNew && printingBankId == 0L
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveBankWithRenameSync(db, updated, oldName)
                        if (shouldSetPrint) {
                            AppPrefs.setPrintingBankId(context, firm.id, updated.id)
                        }
                        withContext(Dispatchers.Main) {
                            if (shouldSetPrint) printingBankId = updated.id
                            showAddEditBank = false
                            editingBank = null
                            Toast.makeText(context, if (isNew) "Bank Added!" else "Bank Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Bank save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    adjustingBank?.let { b ->
        BankAdjustDialog(
            firmId = firm.id,
            banks = banks,
            initialBank = b,
            currentBankBal = calcBankLiveBalance(b, txns),
            existing = null,
            onDismiss = { adjustingBank = null },
            onSave = { txn ->
                if (AppPrefs.isDateLocked(context, firm.id, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}).", Toast.LENGTH_LONG).show()
                    return@BankAdjustDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveNewTransaction(db, txn)
                        withContext(Dispatchers.Main) {
                            adjustingBank = null
                            Toast.makeText(context, "Bank Balance Adjusted!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Bank adjust failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    transferMode?.let { mode ->
        BankTransferDialog(
            firmId = firm.id,
            banks = banks,
            existing = null,
            initialMode = mode,
            initialBank = actionTargetBank ?: banks.firstOrNull(),
            onDismiss = { transferMode = null },
            onSave = { txn ->
                if (AppPrefs.isDateLocked(context, firm.id, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}).", Toast.LENGTH_LONG).show()
                    return@BankTransferDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveNewTransaction(db, txn)
                        withContext(Dispatchers.Main) {
                            transferMode = null
                            Toast.makeText(context, "Transfer Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Transfer save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    deletingBank?.let { target ->
        var refCounts by remember(target.id) { mutableStateOf<AccountingEngine.BankRefCounts?>(null) }
        LaunchedEffect(target.id, txns) {
            refCounts = withContext(Dispatchers.IO) {
                val chqs = dao.getChequesForFirm(firm.id)
                val bomsAll = dao.getBomsForFirm(firm.id)
                val prodsAll = dao.getProductionsForFirm(firm.id)
                AccountingEngine.countBankReferences(target.name, txns, chqs, bomsAll, prodsAll)
            }
        }
        AlertDialog(
            onDismissRequest = { deletingBank = null },
            title = { Text("Delete Bank: ${target.name}?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Yeh bank account list se delete ho jayega.")
                    refCounts?.takeIf { it.totalAllRefs > 0 }?.let { rc ->
                        Surface(
                            color = WarningOrange.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Found ${rc.totalAllRefs} linked reference(s):", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = WarningOrange)
                                if (rc.directAdjustTransferCount > 0) Text("• Bank Adjust / Transfer: ${rc.directAdjustTransferCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.otherTxnCount > 0) Text("• Other Vouchers (Sale/Pay/Exp/Mfg/Split): ${rc.otherTxnCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.chequeCount > 0) Text("• Cheques: ${rc.chequeCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.bomCount > 0) Text("• BOM Formulas: ${rc.bomCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.productionCount > 0) Text("• Production Batches: ${rc.productionCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.totalOtherRefs > 0) {
                                    Text(
                                        "Note: Other vouchers/cheques/BOM refs delete nahi honge — Verify Data me 'Deleted-Bank Refs' dikhenge.",
                                        fontSize = 10.sp,
                                        color = TextMuted
                                    )
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { deleteLinkedEntries = !deleteLinkedEntries }) {
                        Checkbox(checked = deleteLinkedEntries, onCheckedChange = { deleteLinkedEntries = it })
                        Text("Saath me iske Bank Adjust / Transfer entries bhi delete karein", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        val delLinked = deleteLinkedEntries
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        deletingBank = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                val liveTxns = dao.getTxnsForFirm(firm.id)
                                val linkedToDelete = if (delLinked) {
                                    liveTxns.filter {
                                        (it.type == "Bank Adjust" && it.bankName.equals(target.name, ignoreCase = true)) ||
                                            (it.type == "Bank Transfer" && AccountingEngine.parseBankTransferLink(it)?.let { (f, to) -> f.equals(target.name, ignoreCase = true) || to.equals(target.name, ignoreCase = true) } == true)
                                    }
                                } else emptyList()
                                if (delLinked && linkedToDelete.any { AppPrefs.isDateLocked(context, firm.id, it.date) }) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Linked bank entries locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) hain. Delete blocked.", Toast.LENGTH_LONG).show()
                                    }
                                    return@launch
                                }
                                db.withTransaction {
                                    if (delLinked) {
                                        linkedToDelete.forEach {
                                            AccountingEngine.deleteTransaction(db, it)
                                        }
                                    }
                                    dao.deleteBank(target)
                                }
                                if (delLinked) {
                                    val gsonTrash = Gson()
                                    linkedToDelete.forEach {
                                        AppPrefs.addTrashEntry(
                                            context,
                                            TrashEntry(
                                                id = it.id,
                                                firmId = firm.id,
                                                kind = "TXN",
                                                title = "${it.type} #${it.no.ifBlank { "-" }}",
                                                subtitle = it.partyName.ifBlank { it.date },
                                                amount = it.total,
                                                deletedAt = delTime,
                                                payloadJson = gsonTrash.toJson(it)
                                            )
                                        )
                                        AppPrefs.removeReconciledTxnId(context, firm.id, it.id)
                                        AppPrefs.recordAuditLog(
                                            context, firm.id, "DELETE", it.type, it.no, it.partyName,
                                            it.total, 0.0, "Bank deleted (${target.name}) • Date: ${it.date}"
                                        )
                                    }
                                }
                                AppPrefs.recordAuditLog(
                                    context, firm.id, "DELETE", "Bank Account", target.ac, target.name,
                                    target.opening, 0.0, "IFSC: ${target.ifsc.ifBlank { "-" }} • LinkedDel: ${linkedToDelete.size}"
                                )
                                val clearedPrint = printingBankId == target.id
                                if (clearedPrint) AppPrefs.setPrintingBankId(context, firm.id, 0L)
                                withContext(Dispatchers.Main) {
                                    if (clearedPrint) printingBankId = 0L
                                    if (selectedBankId == target.id) selectedBankId = null
                                    Toast.makeText(context, "Bank Deleted", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Bank delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingBank = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PrintingBadgePill(isPrinting: Boolean, onClick: () -> Unit) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isPrinting) primarySoft else SurfaceTonal,
        border = BorderStroke(1.dp, if (isPrinting) primaryTone.copy(alpha = 0.35f) else BorderSubtle),
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                if (isPrinting) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isPrinting) primaryTone else TextMuted,
                modifier = Modifier.size(14.dp)
            )
            Text(
                if (isPrinting) "PRINTING" else "SET PRINT",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
                color = if (isPrinting) primaryTone else TextMuted
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DepositWithdrawBottomSheet(
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardWhite) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CircularSheetAction(Icons.Default.Payments, "Bank to Cash\nTransfer", Modifier.weight(1f)) { onSelect("bank_to_cash") }
                CircularSheetAction(Icons.Default.AccountBalance, "Cash to Bank\nTransfer", Modifier.weight(1f)) { onSelect("cash_to_bank") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CircularSheetAction(Icons.Default.SwapHoriz, "Bank to Bank\nTransfer", Modifier.weight(1f)) { onSelect("bank_to_bank") }
                CircularSheetAction(Icons.Default.Tune, "Adjust Bank\nBalance", Modifier.weight(1f)) { onSelect("adjust") }
            }
        }
    }
}

@Composable
private fun CircularSheetAction(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Column(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.size(58.dp),
            shape = CircleShape,
            color = primarySoft,
            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = primaryTone, modifier = Modifier.size(26.dp))
            }
        }
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, textAlign = TextAlign.Center, lineHeight = 16.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BankDetailLedgerSheet(
    firm: FirmEntity,
    bank: BankEntity,
    banks: List<BankEntity>,
    txns: List<TxnEntity>,
    dao: AppDao,
    isPrinting: Boolean,
    onTogglePrinting: () -> Unit,
    onBack: () -> Unit,
    onEditBank: () -> Unit,
    onOpenDepositWithdraw: () -> Unit,
    onEditNormalTxn: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    var editingAdjust by remember { mutableStateOf<TxnEntity?>(null) }
    var editingTransfer by remember { mutableStateOf<TxnEntity?>(null) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }

    var recFilter by remember { mutableStateOf("all") }
    var recRefreshTick by remember { mutableStateOf(0) }
    val reconciledIds = remember(firm.id, recRefreshTick) { AppPrefs.getReconciledTxnIds(context, firm.id) }

    val entries = remember(txns, bank.name) {
        txns.mapNotNull { t ->
            val imp = calcBankImpact(t, bank.name)
            if (imp != 0.0) t to imp else null
        }
    }
    val liveBal = calcBankLiveBalance(bank, txns)
    val clearedBal = remember(bank.opening, entries, reconciledIds) {
        bank.opening + entries.filter { it.first.id in reconciledIds }.sumOf { it.second }
    }
    val clearedCount = remember(entries, reconciledIds) { entries.count { it.first.id in reconciledIds } }
    val pendingCount = entries.size - clearedCount
    val shownEntries = remember(entries, recFilter, reconciledIds) {
        when (recFilter) {
            "cleared" -> entries.filter { it.first.id in reconciledIds }
            "pending" -> entries.filter { it.first.id !in reconciledIds }
            else -> entries
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = { Text("Bank Details", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark) },
                    actions = {
                        IconButton(onClick = onEditBank) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Bank", tint = primaryTone)
                        }
                        IconButton(onClick = { NativeExportUtils.generateBankStatementPdf(context, firm, bank, entries, liveBal) }) {
                            Icon(Icons.Default.Share, contentDescription = "Share Statement PDF", tint = TextDark)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            Button(
                onClick = onOpenDepositWithdraw,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)
            ) {
                Text("Deposit / Withdraw", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Bank Name Header Strip
            item {
                Surface(color = CardWhite, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        bank.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextDark,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }

            // Soft Tonal Balance Card with PRINTING Badge
            item {
                Surface(
                    color = primarySoft,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Balance", fontSize = 13.5.sp, color = TextMuted)
                            PrintingBadgePill(isPrinting = isPrinting, onClick = onTogglePrinting)
                        }
                        Text(
                            "₹ %.2f".format(Locale.US, liveBal),
                            fontSize = 23.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (liveBal >= 0) SuccessGreen else SaleRed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "Cleared Bal: ₹ %.2f  •  Unreconciled Diff: ₹ %.2f".format(Locale.US, clearedBal, liveBal - clearedBal),
                            fontSize = 11.sp,
                            color = Color(0xFF334155),
                            fontWeight = FontWeight.SemiBold
                        )
                        if (bank.ac.isNotBlank() || bank.ifsc.isNotBlank()) {
                            Text(
                                "A/C: ${bank.ac.ifBlank { "-" }}  |  IFSC: ${bank.ifsc.ifBlank { "-" }}",
                                fontSize = 11.5.sp,
                                color = TextMuted
                            )
                        }
                    }
                }
            }

            // Reconciliation Filter Chips
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = recFilter == "all", onClick = { recFilter = "all" }, label = { Text("All (${entries.size})", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "cleared", onClick = { recFilter = "cleared" }, label = { Text("Cleared ($clearedCount)", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "pending", onClick = { recFilter = "pending" }, label = { Text("Pending ($pendingCount)", fontSize = 11.sp) })
                }
            }

            // White Transactions Header & Rows
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transactions (Tap icon to Clear)", fontSize = 12.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    Text("Amount", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                }
            }

            if (shownEntries.isEmpty()) {
                item {
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    ) {
                        Box(modifier = Modifier.padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi is bank me koi transaction nahi hai", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(shownEntries, key = { it.first.id }) { (t, imp) ->
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .clickable {
                                when (t.type) {
                                    "Bank Adjust" -> editingAdjust = t
                                    "Bank Transfer" -> editingTransfer = t
                                    else -> onEditNormalTxn(t)
                                }
                            }
                    ) {
                        val isRec = t.id in reconciledIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val nowClr = AppPrefs.toggleTxnReconciled(context, firm.id, t.id)
                                    recRefreshTick++
                                    Toast.makeText(context, if (nowClr) "Marked Cleared" else "Marked Pending", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (isRec) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = "Toggle Cleared",
                                    tint = if (isRec) SuccessGreen else TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    moneyRowTitle(t),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatDisplayDateSlash(t.date)}  •  ${if (isRec) "Cleared" else "Pending"}",
                                    fontSize = 11.5.sp,
                                    color = if (isRec) SuccessGreen else TextMuted
                                )
                            }
                            Text(
                                fmtTxnAmountClean(imp),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (imp >= 0) SuccessGreen else SaleRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    editingAdjust?.let { target ->
        BankAdjustDialog(
            firmId = firm.id,
            banks = banks,
            initialBank = bank,
            currentBankBal = liveBal,
            existing = target,
            onDismiss = { editingAdjust = null },
            onDelete = { editingAdjust = null; deletingTxn = target },
            onSave = { upd ->
                if (AppPrefs.isDateLocked(context, firm.id, target.date) || AppPrefs.isDateLocked(context, firm.id, upd.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@BankAdjustDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.replaceTransaction(db, target, upd)
                        AppPrefs.recordAuditLog(
                            context, firm.id, "EDIT", upd.type, upd.no,
                            upd.partyName, target.total, upd.total,
                            moneyAuditDiff(target, upd)
                        )
                        withContext(Dispatchers.Main) {
                            editingAdjust = null
                            Toast.makeText(context, "Bank Entry Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    editingTransfer?.let { target ->
        BankTransferDialog(
            firmId = firm.id,
            banks = banks,
            existing = target,
            onDismiss = { editingTransfer = null },
            onDelete = { editingTransfer = null; deletingTxn = target },
            onSave = { upd ->
                if (AppPrefs.isDateLocked(context, firm.id, target.date) || AppPrefs.isDateLocked(context, firm.id, upd.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@BankTransferDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.replaceTransaction(db, target, upd)
                        AppPrefs.recordAuditLog(
                            context, firm.id, "EDIT", upd.type, upd.no,
                            upd.partyName, target.total, upd.total,
                            moneyAuditDiff(target, upd)
                        )
                        withContext(Dispatchers.Main) {
                            editingTransfer = null
                            Toast.makeText(context, "Transfer Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Transfer update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    deletingTxn?.let { target ->
        var bankPinOk by remember(target.id) { mutableStateOf(!(AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank())) }
        if (!bankPinOk) {
            PinVerifyDialog(expectedPin = AppPrefs.getPin(context), actionLabel = "Delete Bank Entry", onVerified = { bankPinOk = true }, onDismiss = { deletingTxn = null })
        } else AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete Bank Entry?", fontWeight = FontWeight.Bold) },
            text = { Text("\"${moneyRowTitle(target)}\" (₹ %.2f) delete karna chahte hain?".format(target.total)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        if (AppPrefs.isDateLocked(context, firm.id, target.date)) {
                            Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                            deletingTxn = null
                            return@Button
                        }
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        deletingTxn = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                AccountingEngine.deleteTransaction(db, target)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = target.id,
                                        firmId = firm.id,
                                        kind = "TXN",
                                        title = "${target.type} #${target.no.ifBlank { "-" }}",
                                        subtitle = target.partyName.ifBlank { target.date },
                                        amount = target.total,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(target)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firm.id, target.id)
                                val sum = buildString {
                                    append("Date: ${target.date}")
                                    if (target.bankName.isNotBlank()) append(" • Bank: ${target.bankName}")
                                    val cn = AccountingEngine.stripInternalTags(target.note).trim()
                                    if (cn.isNotBlank()) append(" • ${cn.take(40)}")
                                }
                                AppPrefs.recordAuditLog(context, firm.id, "DELETE", target.type, target.no, target.partyName, target.total, 0.0, sum)
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Bank Entry Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
        )
    }
}

// ---------- ADD / EDIT BANK, CASH ADJUST, BANK ADJUST, TRANSFER DIALOGS (WITH DIRECT DELETE!) ----------

@Composable
fun AddEditBankDialog(
    firmId: Long,
    existing: BankEntity?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (BankEntity) -> Unit
) {
    val context = LocalContext.current
    var bName by remember { mutableStateOf(existing?.name ?: "") }
    var ac by remember { mutableStateOf(existing?.ac ?: "") }
    var ifsc by remember { mutableStateOf(existing?.ifsc ?: "") }
    val initOpening = existing?.opening ?: 0.0
    var opening by remember { mutableStateOf(if (initOpening != 0.0) initOpening.toString() else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Bank Account" else "Edit Bank Account", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Bank Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ac, onValueChange = { ac = it }, label = { Text("Account Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ifsc, onValueChange = { ifsc = it.uppercase() }, label = { Text("IFSC Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = opening, onValueChange = { opening = cleanNumericTyping(opening, it) }, label = { Text("Opening Balance (₹)") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (existing != null && onDelete != null) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Bank Account", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (bName.isBlank()) {
                        Toast.makeText(context, "Bank Name required hai", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val opBal = if (opening.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(opening)
                    if (opBal == null) {
                        Toast.makeText(context, "Valid Opening Balance dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(
                        BankEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            name = bName.trim(),
                            ac = ac.trim(),
                            ifsc = ifsc.trim().uppercase(),
                            opening = opBal
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CashAdjustDialog(
    firmId: Long,
    currentBalance: Double,
    existing: TxnEntity?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    var isAdd by remember(existing?.id) {
        mutableStateOf(
            if (existing == null) true
            else !AccountingEngine.isNegativeAdjust(existing) && existing.type != "Expense"
        )
    }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.let { v -> if (v <= 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v) } ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.let { AccountingEngine.stripInternalTags(it.note).removePrefix("[-]").trim() } ?: "") }

    val amt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0
    val baseForPreview = if (existing == null) currentBalance else currentBalance - calcCashImpact(existing)
    val newPreview = baseForPreview + (if (isAdd) amt else -amt)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Adjust Cash In-Hand" else "Edit Cash Entry", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Add Cash") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Reduce Cash") })
                }
                OutlinedTextField(value = amtText, onValueChange = { amtText = cleanNumericTyping(amtText, it) }, label = { Text("Amount (₹) *") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reason / Description") }, modifier = Modifier.fillMaxWidth())
                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Current Cash: ₹ %.2f".format(baseForPreview), fontSize = 11.sp, color = TextMuted)
                        Text("New Cash: ₹ %.2f".format(newPreview), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (newPreview >= 0) SuccessGreen else SaleRed)
                    }
                }
                if (existing != null && onDelete != null) {
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Entry", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (amt <= 0.0) {
                        Toast.makeText(context, "Valid Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(
                        TxnEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            type = "Cash Adjust",
                                date = date.trim().ifBlank { today },
                                partyName = if (isAdd) "Cash Adjust (+)" else "Cash Adjust (-)",
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = "Cash",
                            note = AccountingEngine.encodeAdjustDirTag(note.trim(), isAdd)
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankAdjustDialog(
    firmId: Long,
    banks: List<BankEntity>,
    initialBank: BankEntity,
    currentBankBal: Double,
    existing: TxnEntity?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    var selectedBank by remember(existing?.id) {
        mutableStateOf(
            existing?.let { ex -> banks.find { it.name.equals(ex.bankName, ignoreCase = true) } } ?: initialBank
        )
    }
    var bankExp by remember { mutableStateOf(false) }
    var isAdd by remember(existing?.id) {
        mutableStateOf(if (existing == null) true else !AccountingEngine.isNegativeAdjust(existing))
    }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.let { v -> if (v <= 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v) } ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.let { AccountingEngine.stripInternalTags(it.note).removePrefix("[-]").trim() } ?: "") }

    val amt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0
    val baseForPreview = if (existing == null || !existing.bankName.equals(selectedBank.name, ignoreCase = true)) currentBankBal else currentBankBal - calcBankImpact(existing, selectedBank.name)
    val newPreview = baseForPreview + (if (isAdd) amt else -amt)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Adjust Bank Balance" else "Edit Bank Entry", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (banks.size > 1) {
                    ExposedDropdownMenuBox(expanded = bankExp, onExpandedChange = { bankExp = !bankExp }) {
                        OutlinedTextField(
                            value = selectedBank.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Select Bank") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = bankExp, onDismissRequest = { bankExp = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { selectedBank = b; bankExp = false })
                            }
                        }
                    }
                } else {
                    Text("Bank: ${selectedBank.name}", fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.sp)
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Deposit / Add") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Withdraw / Less") })
                }
                OutlinedTextField(value = amtText, onValueChange = { amtText = cleanNumericTyping(amtText, it) }, label = { Text("Amount (₹) *") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reason / Bank Charges / Ref") }, modifier = Modifier.fillMaxWidth())
                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Selected Bank: ${selectedBank.name}", fontSize = 11.sp, color = TextMuted)
                        Text("New Balance (Est.): ₹ %.2f".format(newPreview), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (newPreview >= 0) SuccessGreen else SaleRed)
                    }
                }
                if (existing != null && onDelete != null) {
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Entry", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (amt <= 0.0) {
                        Toast.makeText(context, "Valid Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(
                        TxnEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            type = "Bank Adjust",
                                date = date.trim().ifBlank { today },
                                partyName = if (isAdd) "Bank Adjust (+)" else "Bank Adjust (-)",
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = "Bank / UPI",
                                note = AccountingEngine.encodeAdjustDirTag(note.trim(), isAdd),
                            bankName = selectedBank.name
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankTransferDialog(
    firmId: Long,
    banks: List<BankEntity>,
    existing: TxnEntity?,
    initialMode: String = "cash_to_bank",
    initialBank: BankEntity? = null,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val initLink = existing?.let { AccountingEngine.parseBankTransferLink(it) }
    val initMode = when {
        initLink != null && initLink.first.equals("Cash", ignoreCase = true) -> "cash_to_bank"
        initLink != null && initLink.second.equals("Cash", ignoreCase = true) -> "bank_to_cash"
        initLink != null -> "bank_to_bank"
        else -> initialMode
    }

    var mode by remember(existing?.id, initialMode) { mutableStateOf(initMode) }
    var fromBank by remember(existing?.id, initialBank?.id) {
        mutableStateOf(
            if (initLink != null) banks.find { it.name.equals(initLink.first, ignoreCase = true) } ?: initialBank ?: banks.first()
            else initialBank ?: banks.first()
        )
    }
    var toBank by remember(existing?.id, initialBank?.id) {
        mutableStateOf(
            if (initLink != null) banks.find { it.name.equals(initLink.second, ignoreCase = true) } ?: banks.last()
            else if (initialMode == "cash_to_bank" && initialBank != null) initialBank
            else banks.firstOrNull { it.id != fromBank.id } ?: banks.last()
        )
    }
    var fromExp by remember { mutableStateOf(false) }
    var toExp by remember { mutableStateOf(false) }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.let { v -> if (v <= 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v) } ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.let { AccountingEngine.stripInternalTags(it.note) } ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    existing != null -> "Edit Transfer"
                    mode == "bank_to_cash" -> "Bank to Cash Transfer"
                    mode == "bank_to_bank" -> "Bank to Bank Transfer"
                    else -> "Cash to Bank Transfer"
                },
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = mode == "cash_to_bank", onClick = { mode = "cash_to_bank" }, label = { Text("Cash → Bank", fontSize = 11.sp) })
                    FilterChip(selected = mode == "bank_to_cash", onClick = { mode = "bank_to_cash" }, label = { Text("Bank → Cash", fontSize = 11.sp) })
                    if (banks.size >= 2) {
                        FilterChip(selected = mode == "bank_to_bank", onClick = { mode = "bank_to_bank" }, label = { Text("Bank → Bank", fontSize = 11.sp) })
                    }
                }
                if (mode != "cash_to_bank") {
                    ExposedDropdownMenuBox(expanded = fromExp, onExpandedChange = { fromExp = !fromExp }) {
                        OutlinedTextField(
                            value = fromBank.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("From Bank") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fromExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = fromExp, onDismissRequest = { fromExp = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { fromBank = b; fromExp = false })
                            }
                        }
                    }
                }
                if (mode != "bank_to_cash") {
                    ExposedDropdownMenuBox(expanded = toExp, onExpandedChange = { toExp = !toExp }) {
                        OutlinedTextField(
                            value = toBank.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("To Bank") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = toExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = toExp, onDismissRequest = { toExp = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { toBank = b; toExp = false })
                            }
                        }
                    }
                }
                OutlinedTextField(value = amtText, onValueChange = { amtText = cleanNumericTyping(amtText, it) }, label = { Text("Amount (₹) *") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note / Ref No.") }, modifier = Modifier.fillMaxWidth())
                if (existing != null && onDelete != null) {
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Transfer", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val amt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0
                    if (amt <= 0.0) {
                        Toast.makeText(context, "Valid Transfer Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (mode == "bank_to_bank" && fromBank.id == toBank.id) {
                        Toast.makeText(context, "From aur To Bank alag select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    run {
                        val (fromLbl, toLbl) = when (mode) {
                            "cash_to_bank" -> "Cash" to toBank.name
                            "bank_to_cash" -> fromBank.name to "Cash"
                            else -> fromBank.name to toBank.name
                        }
                        val label = "$fromLbl → $toLbl"
                        val primaryBank = if (mode == "cash_to_bank") toBank.name else fromBank.name
                        val encodedNote = listOf(note.trim(), AccountingEngine.encodeBankTransferTag(fromLbl, toLbl))
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        onSave(
                            TxnEntity(
                                id = existing?.id ?: AccountingEngine.nextId(),
                                firmId = firmId,
                                type = "Bank Transfer",
                                date = date.trim().ifBlank { today },
                                partyName = label,
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = if (mode == "bank_to_bank") "Bank / UPI" else "Cash",
                                note = encodedNote,
                                bankName = primaryBank
                            )
                        )
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

