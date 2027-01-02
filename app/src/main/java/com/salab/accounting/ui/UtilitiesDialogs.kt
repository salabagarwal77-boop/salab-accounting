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


// ---------- BUSINESS DASHBOARD SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessDashboardSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    productions: List<ProductionEntity> = emptyList(),
    onBack: () -> Unit,
    onOpenCash: () -> Unit,
    onOpenBanks: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenBom: () -> Unit,
    onOpenPartyPerformance: () -> Unit = {},
    onOpenItemPerformance: () -> Unit = {},
    onOpenReorder: (() -> Unit)? = null
) {
    val dashCtx = LocalContext.current
    val curSym = remember { AppPrefs.currencySymbol(dashCtx) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val curMonth = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(Date()) }

    val todaySale = txns.filter { it.type == "Sale" && it.date == today }.sumOf { it.total }
    val monthSale = txns.filter { it.type == "Sale" && it.date.startsWith(curMonth) }.sumOf { it.total }
    val pnl = remember(items, txns, productions) {
        AccountingEngine.computePnLSummary("", "", items, txns, productions)
    }
    val totalSale = pnl.netSalesTaxable
    val totalPurch = pnl.netPurchTaxable
    val totalExp = pnl.operatingExpenses + pnl.loanInterestExpense
    val netProfit = pnl.netProfit

    val bankNamesLower = remember(banks) { banks.map { it.name.trim().lowercase() }.toSet() }
    val unassignedBankNet = remember(txns, bankNamesLower) { txns.sumOf { AccountingEngine.unassignedBankImpactOf(it, bankNamesLower) } }
    val cashBal = calcTotalCashBalance(txns)
    val banksBal = calcTotalBanksLiveBalance(banks, txns) + unassignedBankNet
    val totGet = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val totGive = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
    val stockVal = items.sumOf { it.stock * (if (it.purchRate > 0) it.purchRate else it.saleRate) }
    val lowStockCount = items.count { it.minStock > 0 && it.stock <= it.minStock }
    val pendingCheques = cheques.count { it.status == "Pending" }
    val loanBal = loans.sumOf { it.balance }
    val assetsVal = assets.sumOf { it.value }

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
                    title = { Text("Business Dashboard", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = primarySoft,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f))
            ) {
                Text(
                    firm.name.uppercase(),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = primaryTone,
                    letterSpacing = 0.3.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Sale (Today)", "$curSym %.0f".format(todaySale), "Month: $curSym %.0f".format(monthSale), SuccessGreen, Modifier.weight(1f))
                SummaryCard("Net Profit (P&L)", "$curSym %.0f".format(netProfit), "Excl. GST • Trading P&L", if (netProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Cash In-Hand", "$curSym %.0f".format(cashBal), "Tap to view / edit", if (cashBal >= 0) SuccessGreen else SaleRed, Modifier.weight(1f).clickable { onOpenCash() })
                SummaryCard("All Banks (${banks.size})", "$curSym %.0f".format(banksBal), "Tap to view / edit", BrandBlue, Modifier.weight(1f).clickable { onOpenBanks() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("You'll Get", "$curSym %.0f".format(totGet), "${parties.count { it.bal > 0 }} parties", SuccessGreen, Modifier.weight(1f))
                SummaryCard("You'll Give", "$curSym %.0f".format(totGive), "${parties.count { it.bal < 0 }} parties", WarningOrange, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Stock Value", "$curSym %.0f".format(stockVal), if (lowStockCount > 0 && onOpenReorder != null) "$lowStockCount low • Tap PO" else "$lowStockCount low stock", if (lowStockCount > 0) SaleRed else BrandBlue, Modifier.weight(1f).clickable(enabled = onOpenReorder != null) { onOpenReorder?.invoke() })
                SummaryCard("Loans / Assets", "$curSym %.0f".format(loanBal), "Assets: $curSym %.0f".format(assetsVal), TextMuted, Modifier.weight(1f))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = Color(0xFFFFFBEB),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFFCD34D)),
                    modifier = Modifier.weight(1f).clickable { onOpenPartyPerformance() }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.EmojiEvents, null, tint = Color(0xFFB45309), modifier = Modifier.size(20.dp))
                        Column {
                            Text("Party Perf.", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1)
                            Text("Best buyers", fontSize = 10.sp, color = Color(0xFF92400E), maxLines = 1)
                        }
                    }
                }
                Surface(
                    color = SuccessLight,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.35f)),
                    modifier = Modifier.weight(1f).clickable { onOpenItemPerformance() }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.TrendingUp, null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                        Column {
                            Text("Item Perf.", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1)
                            Text("Best sellers", fontSize = 10.sp, color = SuccessGreen, maxLines = 1)
                        }
                    }
                }
            }

            ReportCard("Quick Business Overview") {
                ReportRow("Net Sales (Excl. GST)", "$curSym %.2f".format(totalSale), SuccessGreen)
                ReportRow("Net Purchases (Excl. GST)", "$curSym %.2f".format(totalPurch), TextDark)
                ReportRow("Expenses + Loan Int.", "$curSym %.2f".format(totalExp), WarningOrange)
                ReportRow("Pending Cheques", "$pendingCheques", BrandBlue)
                ReportRow("Total Items", "${items.size}", TextDark)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenReports,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White)
                ) {
                    Text("Full Reports", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenBom,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Mfg / BOM", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}




@Composable
fun RecycleBinDialog(
    firmId: Long,
    onRestore: (TrashEntry, onFinished: () -> Unit) -> Unit,
    onPermanentDelete: (TrashEntry) -> Unit,
    onEmptyAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var entries by remember(firmId) { mutableStateOf(AppPrefs.getTrashEntries(context, firmId)) }
    var busyEntryKey by remember { mutableStateOf<String?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recycle Bin (${entries.size})", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (entries.isNotEmpty()) {
                    TextButton(onClick = { confirmEmpty = true }) {
                        Text("Empty", color = SaleRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        text = {
            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text("Recycle Bin khali hai.\nDelete ki gayi entries yahan restore ke liye save hongi.", fontSize = 13.sp, color = TextMuted, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { "${it.kind}_${it.id}" }) { entry ->
                        Surface(
                            color = BgLight,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(entry.title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${entry.kind} • ${entry.subtitle}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Deleted: ${entry.deletedAt}", fontSize = 10.sp, color = TextMuted)
                                    }
                                    if (entry.amount != 0.0) {
                                        Text("₹ %.2f".format(entry.amount), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = BrandBlue)
                                    }
                                }
                                val entryKey = "${entry.kind}_${entry.id}"
                                val isBusy = busyEntryKey == entryKey
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        enabled = busyEntryKey == null,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        onClick = {
                                            busyEntryKey = entryKey
                                            onRestore(entry) {
                                                entries = AppPrefs.getTrashEntries(context, firmId)
                                                busyEntryKey = null
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Restore, null, tint = if (isBusy) TextMuted else SuccessGreen, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isBusy) "Restoring..." else "Restore", color = if (isBusy) TextMuted else SuccessGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(
                                        enabled = busyEntryKey == null,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        onClick = {
                                            onPermanentDelete(entry)
                                            entries = AppPrefs.getTrashEntries(context, firmId)
                                        }
                                    ) {
                                        Icon(Icons.Default.DeleteForever, null, tint = SaleRed, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Delete Forever", color = SaleRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty Recycle Bin?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Saari ${entries.size} deleted entries permanently hat jayengi. Ye undo nahi hoga.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        confirmEmpty = false
                        onEmptyAll()
                        entries = emptyList()
                    }
                ) { Text("Empty All") }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorDialog(onDismiss: () -> Unit) {
    var display by remember { mutableStateOf("0") }
    var storedVal by remember { mutableStateOf<Double?>(null) }
    var pendingOp by remember { mutableStateOf<String?>(null) }
    var clearNext by remember { mutableStateOf(false) }

    fun fmt(v: Double): String {
        if (!v.isFinite()) return "0"
        val s = if (v % 1.0 == 0.0) "%.0f".format(v) else "%.2f".format(v)
        return s.take(14)
    }

    fun compute(a: Double, b: Double, op: String): Double = when (op) {
        "+" -> a + b
        "-" -> a - b
        "×" -> a * b
        "÷" -> if (b != 0.0) a / b else 0.0
        else -> b
    }

    fun pressDigit(d: String) {
        if (clearNext || display == "0") {
            display = if (d == ".") "0." else d
            clearNext = false
        } else if (d != "." || !display.contains(".")) {
            display += d
        }
    }

    fun pressOp(op: String) {
        val cur = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
        val sv = storedVal
        val po = pendingOp
        if (sv != null && po != null && !clearNext) {
            val res = compute(sv, cur, po)
            storedVal = res
            display = fmt(res)
        } else {
            storedVal = cur
        }
        pendingOp = op
        clearNext = true
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GST & Quick Calculator", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = primarySoft.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) {
                        val svDisp = storedVal
                        val poDisp = pendingOp
                        if (poDisp != null && svDisp != null) {
                            Text("${fmt(svDisp)} $poDisp", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                        }
                        Text(display, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 12, 18).forEach { gst ->
                        AssistChip(onClick = {
                            val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                            display = fmt(v * (1.0 + gst / 100.0)); clearNext = true
                        }, label = { Text("+$gst%", fontSize = 11.sp) })
                    }
                    AssistChip(onClick = {
                        val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                        display = fmt(v / 1.05); clearNext = true
                    }, label = { Text("-5%", fontSize = 11.sp) })
                    AssistChip(onClick = {
                        val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                        display = fmt(v / 1.18); clearNext = true
                    }, label = { Text("-18%", fontSize = 11.sp) })
                }
                val keys = listOf(
                    listOf("C", "⌫", "%", "÷"),
                    listOf("7", "8", "9", "×"),
                    listOf("4", "5", "6", "-"),
                    listOf("1", "2", "3", "+"),
                    listOf("0", ".", "00", "=")
                )
                keys.forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { k ->
                            Button(
                                onClick = {
                                    when (k) {
                                        "C" -> { display = "0"; storedVal = null; pendingOp = null; clearNext = false }
                                        "⌫" -> display = if (display.length > 1) display.dropLast(1) else "0"
                                        "%" -> { val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0; display = fmt(v / 100.0); clearNext = true }
                                        "+", "-", "×", "÷" -> pressOp(k)
                                        "=" -> {
                                            val cur = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                                            val svEq = storedVal
                                            val poEq = pendingOp
                                            if (svEq != null && poEq != null) {
                                                display = fmt(compute(svEq, cur, poEq))
                                                storedVal = null; pendingOp = null; clearNext = true
                                            }
                                        }
                                        else -> pressDigit(k)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = when (k) {
                                        "C" -> SaleRedLight
                                        "+", "-", "×", "÷", "=" -> primaryTone
                                        else -> SurfaceTonal
                                    },
                                    contentColor = when (k) {
                                        "C" -> SaleRed
                                        "+", "-", "×", "÷", "=" -> Color.White
                                        else -> TextDark
                                    }
                                ),
                                border = if (k in listOf("+", "-", "×", "÷", "=")) null else BorderStroke(0.8.dp, if (k == "C") SaleRed.copy(alpha = 0.25f) else BorderSubtle),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) { Text(k, fontWeight = FontWeight.Bold, fontSize = 15.5.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun VerifyDataDialog(
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    loans: List<LoanEntity> = emptyList(),
    assets: List<AssetEntity> = emptyList(),
    productions: List<ProductionEntity> = emptyList(),
    activeFyStartDate: String = "",
    onOpenItem: ((ItemEntity) -> Unit)? = null,
    onAutoFix: (defaultBankName: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val audit = remember(parties, items, txns, banks, loans, assets, productions, activeFyStartDate) {
        AccountingEngine.auditFirm(parties, items, txns, banks, loans, assets, productions, activeFyStartDate)
    }
    var assignBankName by remember { mutableStateOf(banks.firstOrNull()?.name ?: "") }
    LaunchedEffect(banks) {
        if (banks.none { it.name.equals(assignBankName, ignoreCase = true) }) {
            assignBankName = banks.firstOrNull()?.name.orEmpty()
        }
    }
    val fixableCount = audit.variantMismatchCount + audit.badPaymentRowCount +
        (if (assignBankName.isNotBlank()) audit.unassignedBankCount + audit.orphanedBankCount else 0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verify & Reconcile Accounts", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ReportRow("Total Assets", "₹ %.2f".format(audit.totalAssets), BrandBlue)
                ReportRow("Total Liabilities", "₹ %.2f".format(audit.totalLiab), WarningOrange)
                ReportRow("Owner Equity", "₹ %.2f".format(audit.equity), if (audit.equity >= 0) SuccessGreen else SaleRed)
                ReportRow("Net Profit (Excl. GST)", "₹ %.2f".format(audit.netProfit), if (audit.netProfit >= 0) SuccessGreen else SaleRed)
                ReportRow("Trial Balance Diff*", "₹ %.2f".format(audit.trialDiffAbs), BrandBlue)
                if (audit.tcsPayable > 0.01 || audit.tcsReceivable > 0.01) {
                    ReportRow("TCS Pay / Recv", "₹%.0f / ₹%.0f".format(audit.tcsPayable, audit.tcsReceivable), BrandBlue)
                }
                if (audit.tdsPayable > 0.01 || audit.tdsReceivable > 0.01) {
                    ReportRow("TDS Pay / Recv", "₹%.0f / ₹%.0f".format(audit.tdsPayable, audit.tdsReceivable), WarningOrange)
                }
                if (kotlin.math.abs(audit.paymentDiscountNet) > 0.01) {
                    ReportRow("Pay Discount Net", "₹ %.2f".format(audit.paymentDiscountNet), if (audit.paymentDiscountNet >= 0) SuccessGreen else WarningOrange)
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ReportRow("Negative Stock Items", "${audit.negativeStockCount}", if (audit.negativeStockCount > 0) SaleRed else SuccessGreen)
                if (audit.negativeStockItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        audit.negativeStockItems.forEach { itm ->
                            Surface(
                                color = SaleRed.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().let { m -> if (onOpenItem != null) m.clickable { onOpenItem(itm) } else m }
                            ) {
                                Text(
                                    "• ${itm.name}: ${"%.2f".format(Locale.US, itm.stock)} ${itm.unit}${if (onOpenItem != null) "  (tap to open)" else ""}",
                                    fontSize = 10.5.sp,
                                    color = SaleRed,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                ReportRow("Size Total Mismatches", "${audit.variantMismatchCount}", if (audit.variantMismatchCount > 0) WarningOrange else SuccessGreen)
                if (audit.variantMismatchItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        audit.variantMismatchItems.forEach { (itm, totalStk, varSum) ->
                            val diff = AccountingEngine.round2(totalStk - varSum)
                            val diffStr = if (diff >= 0) "+$diff" else "$diff"
                            Surface(
                                color = WarningOrange.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().let { m -> if (onOpenItem != null) m.clickable { onOpenItem(itm) } else m }
                            ) {
                                Text(
                                    "• ${itm.name}\n  Total: ${"%.2f".format(Locale.US, totalStk)} | Sizes Sum: ${"%.2f".format(Locale.US, varSum)} (Diff: $diffStr)",
                                    fontSize = 10.5.sp,
                                    color = TextDark,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                if (audit.negativeVariantItems.isNotEmpty() && audit.negativeStockItems.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        Text("Negative Size Variants (info):", fontSize = 10.5.sp, color = WarningOrange, fontWeight = FontWeight.Bold)
                        audit.negativeVariantItems.forEach { (itm, negList) ->
                            Text(
                                "• ${itm.name} (${negList.joinToString(", ")})",
                                fontSize = 10.sp,
                                color = TextMuted,
                                lineHeight = 13.sp,
                                modifier = Modifier.let { m -> if (onOpenItem != null) m.clickable { onOpenItem(itm) } else m }
                            )
                        }
                    }
                }
                ReportRow("Unassigned Bank/UPI", "${audit.unassignedBankCount}", if (audit.unassignedBankCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Deleted-Bank Refs", "${audit.orphanedBankCount}", if (audit.orphanedBankCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Payment Row Drift", "${audit.badPaymentRowCount}", if (audit.badPaymentRowCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Duplicate Invoice Nos", "${audit.duplicateInvNoCount}", if (audit.duplicateInvNoCount > 0) WarningOrange else SuccessGreen)
                ReportRow("GST / Round-Off Drift", "${audit.gstRoundOffMismatchCount}", if (audit.gstRoundOffMismatchCount > 0) WarningOrange else SuccessGreen)

                if ((audit.unassignedBankCount > 0 || audit.orphanedBankCount > 0) && banks.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Assign unassigned / deleted-bank entries to:", fontSize = 11.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        banks.forEach { b ->
                            FilterChip(
                                selected = assignBankName == b.name,
                                onClick = { assignBankName = b.name },
                                label = { Text(b.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                if (fixableCount > 0) {
                    if (audit.variantMismatchCount > 0) {
                        Text(
                            "Note: Auto-Fix dabane se pehle mismatch items tap karke check karein — Auto-Fix 'In Stock' ko 'Sizes Sum' ke barabar kar dega.",
                            fontSize = 10.sp,
                            color = WarningOrange,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 13.5.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { onAutoFix(assignBankName.ifBlank { null }) },
                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Auto-Fix $fixableCount Issues") }
                } else {
                    Text("Sabhi accounts, GST, stock totals aur payments synced hain.", fontSize = 11.5.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                }
                Text("*Trial Balance Diff opening capital / prior-period entries ko dikhata hai.", fontSize = 10.sp, color = TextMuted)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
fun BulkTaxUpdateDialog(
    items: List<ItemEntity>,
    onApply: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    val bCtx = LocalContext.current
    val slabs = remember { AppPrefs.getTaxGstSettings(bCtx).taxSlabs }
    var selectedGst by remember { mutableStateOf(slabs.firstOrNull { it == 5.0 } ?: slabs.firstOrNull() ?: 5.0) }
    var customGstText by remember { mutableStateOf("") }
    var saveCustomToList by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bulk Update Tax Slab", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sabhi ${items.size} items ka GST % ek saath update karein:", fontSize = 12.sp, color = TextMuted)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    slabs.forEach { s ->
                        FilterChip(
                            selected = customGstText.isBlank() && selectedGst == s,
                            onClick = { selectedGst = s; customGstText = "" },
                            label = { Text(AccountingEngine.formatGstPct(s)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customGstText,
                    onValueChange = { customGstText = it },
                    label = { Text("Ya Manual Custom GST %") },
                    placeholder = { Text("e.g. 1.5, 3, 7.5, 40") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (customGstText.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { saveCustomToList = !saveCustomToList }) {
                        Checkbox(checked = saveCustomToList, onCheckedChange = { saveCustomToList = it })
                        Text("Tax List me bhi save karein", fontSize = 11.5.sp, color = TextDark)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val finalGst = if (customGstText.isNotBlank()) {
                        val parsed = AccountingEngine.parseFiniteDoubleOrNull(customGstText)?.let { AccountingEngine.round2(it) }
                        if (parsed == null || parsed !in 0.0..100.0) {
                            Toast.makeText(bCtx, "0 se 100 ke beech valid GST % dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (saveCustomToList) AppPrefs.addTaxSlab(bCtx, parsed)
                        parsed
                    } else selectedGst
                    onApply(finalGst)
                }
            ) { Text("Update All (${items.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun parseFyStartYear(label: String): Int? {
    val m = Regex("(\\d{2,4})\\s*[-/]\\s*(\\d{2,4})").find(label) ?: return null
    val y1 = m.groupValues[1].toIntOrNull() ?: return null
    return if (y1 < 100) 2000 + y1 else y1
}

private fun formatFyLabelFromStartYear(startYr: Int): String {
    val y1 = startYr % 100
    val y2 = (startYr + 1) % 100
    return "FY%02d-%02d".format(Locale.US, y1, y2)
}

private fun suggestClosingFyLabel(txns: List<TxnEntity>): String {
    val cal = Calendar.getInstance()
    val curYr = cal.get(Calendar.YEAR)
    val curFyStart = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) curYr else curYr - 1
    if (txns.isEmpty()) return formatFyLabelFromStartYear(curFyStart)
    // Count how many txns fall in each Indian FY (Apr 1 - Mar 31) and pick dominant year
    val fyCounts = mutableMapOf<Int, Int>()
    txns.forEach { t ->
        val parts = t.date.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull()
        val m = parts.getOrNull(1)?.toIntOrNull()
        if (y != null && m != null) {
            val fyS = if (m >= 4) y else y - 1
            fyCounts[fyS] = (fyCounts[fyS] ?: 0) + 1
        }
    }
    val dominant = fyCounts.maxByOrNull { it.value }?.key ?: curFyStart
    return formatFyLabelFromStartYear(dominant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloseFinancialYearDialog(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity> = emptyList(),
    onConfirmCloseFy: (
        closingFyLabel: String,
        nextFyLabel: String,
        newFyStartDate: String,
        keepArchiveCopy: Boolean,
        clearProductions: Boolean,
        clearSettledCheques: Boolean,
        autoLockClosedFy: Boolean,
        preservePendingDocs: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val cal = remember { Calendar.getInstance() }
    val curFyStart = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) cal.get(Calendar.YEAR) else cal.get(Calendar.YEAR) - 1
    val fyPresets = remember(curFyStart) {
        listOf(
            formatFyLabelFromStartYear(curFyStart - 1),
            formatFyLabelFromStartYear(curFyStart),
            formatFyLabelFromStartYear(curFyStart + 1)
        )
    }

    var closingFy by remember(firm.id, txns.size) { mutableStateOf(suggestClosingFyLabel(txns)) }
    var keepArchiveCopy by remember { mutableStateOf(false) }
    var clearProductions by remember { mutableStateOf(true) }
    var clearSettledCheques by remember { mutableStateOf(true) }
    var autoLockClosedFy by remember { mutableStateOf(true) }
    var preservePendingDocs by remember { mutableStateOf(true) }
    var showConfirmStep by remember { mutableStateOf(false) }
    val pendingPreservableCount = remember(txns) {
        txns.count {
            it.type in AccountingEngine.NON_POSTING_TYPES ||
                (it.type == "Delivery Challan" && it.paidAmt <= 0.005)
        }
    }
    val paidChallanCount = remember(txns) {
        txns.count { it.type == "Delivery Challan" && it.paidAmt > 0.005 }
    }

    val startYrParsed = parseFyStartYear(closingFy)
    val nextFyLabel = if (startYrParsed != null) formatFyLabelFromStartYear(startYrParsed + 1) else "New FY"
    val newFyStartDate = if (startYrParsed != null) "${startYrParsed + 1}-04-01" else {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    val filePreview = NativeExportUtils.sanitizeFyFileName(firm.name, closingFy)

    val pnlFy = remember(items, txns, productions) { AccountingEngine.computePnLSummary("", "", items, txns, productions) }
    val totalSales = pnlFy.netSalesTaxable
    val totalPurch = pnlFy.netPurchTaxable
    val totalExp = pnlFy.operatingExpenses + pnlFy.loanInterestExpense
    val bankNamesLower = remember(banks) { banks.map { it.name.trim().lowercase() }.toSet() }
    val unassignedBankNet = remember(txns, bankNamesLower) { txns.sumOf { AccountingEngine.unassignedBankImpactOf(it, bankNamesLower) } }
    val cashBal = calcTotalCashBalance(txns)
    val bankBal = calcTotalBanksLiveBalance(banks, txns) + unassignedBankNet
    val recvTotal = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val payTotal = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
    val stockVal = items.sumOf { it.stock * (if (it.purchRate > 0) it.purchRate else it.saleRate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close Financial Year", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(firm.name.uppercase(), fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.5.sp)

                Text("Closing Financial Year", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fyPresets.forEach { preset ->
                        FilterChip(
                            selected = closingFy.equals(preset, ignoreCase = true),
                            onClick = { closingFy = preset },
                            label = { Text(preset, fontSize = 11.5.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = closingFy,
                    onValueChange = { closingFy = it },
                    label = { Text("Closing FY Label (e.g. FY25-26)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Auto Backup File:", fontSize = 10.5.sp, color = SuccessGreen, fontWeight = FontWeight.Bold)
                        Text("Downloads/SalabAccounting/$filePreview", fontSize = 11.5.sp, color = TextDark, fontWeight = FontWeight.SemiBold)
                        Text("New FY: $nextFyLabel  (Starts ${formatDisplayDateSlash(newFyStartDate)})", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                ReportRow("Net Sales (Excl. GST)", "₹ %.0f".format(totalSales), SuccessGreen)
                ReportRow("Net Purchases (Excl. GST)", "₹ %.0f".format(totalPurch), TextDark)
                ReportRow("Expenses + Loan Int.", "₹ %.0f".format(totalExp), WarningOrange)
                ReportRow("Cash B/F (Auto)", "₹ %.2f".format(cashBal), if (cashBal >= 0) SuccessGreen else SaleRed)
                ReportRow("Banks B/F (${banks.size})", "₹ %.2f".format(bankBal), BrandBlue)
                ReportRow("Recv / Pay B/F", "₹%.0f / ₹%.0f".format(recvTotal, payTotal), TextDark)
                ReportRow("Stock Value B/F", "₹ %.0f".format(stockVal), BrandBlue)
                ReportRow("Bills to Clear", "${if (preservePendingDocs) (txns.size - pendingPreservableCount).coerceAtLeast(0) else txns.size}", SaleRed)
                if (pendingPreservableCount > 0) {
                    ReportRow("Pending Docs Kept", "$pendingPreservableCount", if (preservePendingDocs) SuccessGreen else TextMuted)
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { keepArchiveCopy = !keepArchiveCopy }) {
                    Checkbox(checked = keepArchiveCopy, onCheckedChange = { keepArchiveCopy = it })
                    Text("App me purane FY ki Archive firm copy bhi rakhein", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { clearProductions = !clearProductions }) {
                    Checkbox(checked = clearProductions, onCheckedChange = { clearProductions = it })
                    Text("Purane BOM production logs clear karein (stock safe)", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { clearSettledCheques = !clearSettledCheques }) {
                    Checkbox(checked = clearSettledCheques, onCheckedChange = { clearSettledCheques = it })
                    Text("Cleared/Bounced cheques hatayein (Pending safe)", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { autoLockClosedFy = !autoLockClosedFy }) {
                    Checkbox(checked = autoLockClosedFy, onCheckedChange = { autoLockClosedFy = it })
                    Text("Closed FY end date ko lock rakhein (backdated guard)", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { preservePendingDocs = !preservePendingDocs }) {
                    Checkbox(checked = preservePendingDocs, onCheckedChange = { preservePendingDocs = it })
                    Text("Pending Quotes, Orders & Unpaid Challans safe rakhein", fontSize = 11.5.sp, color = TextDark)
                }
                if (preservePendingDocs && paidChallanCount > 0) {
                    Text(
                        "Note: $paidChallanCount advance-paid Delivery Challan(s) Cash/Bank double-count rokne ke liye clear honge (backup me safe).",
                        fontSize = 10.5.sp,
                        color = WarningOrange
                    )
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (closingFy.isNotBlank()) showConfirmStep = true
                }
            ) { Text("Backup & Start $nextFyLabel", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showConfirmStep) {
        AlertDialog(
            onDismissRequest = { showConfirmStep = false },
            title = { Text("Confirm Close $closingFy?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("1. Pehle \"$filePreview\" backup automatically save hoga (fail hone par koi data nahi hatega).")
                    Text("2. Party balances, Stock, Sizes, Bank balances, Cash, BOMs, Loans aur Assets naye year $nextFyLabel me carry forward rahenge.")
                    Text("3. Purane ${if (preservePendingDocs) (txns.size - pendingPreservableCount).coerceAtLeast(0) else txns.size} bills clear hokar Invoice No. #1 se naya FY chalu hoga${if (preservePendingDocs && pendingPreservableCount > 0) " ($pendingPreservableCount pending docs safe rahenge)" else ""}.")
                    if (keepArchiveCopy) {
                        Text("4. Purane year ka read-only clone \"${firm.name} (${closingFy.trim()} Archive)\" app me bhi rahega.", color = BrandBlue, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        showConfirmStep = false
                        onConfirmCloseFy(
                            closingFy.trim(),
                            nextFyLabel,
                            newFyStartDate,
                            keepArchiveCopy,
                            clearProductions,
                            clearSettledCheques,
                            autoLockClosedFy,
                            preservePendingDocs
                        )
                    }
                ) { Text("Yes, Close & Start New FY") }
            },
            dismissButton = { TextButton(onClick = { showConfirmStep = false }) { Text("Back") } }
        )
    }
}


@Composable
fun DateLockSettingsDialog(
    firm: FirmEntity,
    currentLockDate: String,
    onSaveLockDate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var lockText by remember(currentLockDate) { mutableStateOf(currentLockDate) }
    var pendingSave by remember { mutableStateOf<String?>(null) }

    val cal = remember { Calendar.getInstance() }
    val curYr = cal.get(Calendar.YEAR)
    val yesterdayIso = remember {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, -1)
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
    }
    val mar31Curr = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) "$curYr-03-31" else "${curYr - 1}-03-31"
    val mar31Prev = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) "${curYr - 1}-03-31" else "${curYr - 2}-03-31"

    fun requestApply(targetDate: String) {
        val clean = targetDate.trim()
        if (clean.isNotBlank() && !Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(clean)) {
            Toast.makeText(context, "Format YYYY-MM-DD rakhein (e.g. 2026-03-31)", Toast.LENGTH_SHORT).show()
            return
        }
        val pin = AppPrefs.getPin(context)
        if (pin.isNotBlank()) pendingSave = clean
        else onSaveLockDate(clean)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Date / FY Lock Guard", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(firm.name.uppercase(), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                Text(
                    if (currentLockDate.isBlank()) "Abhi koi date locked nahi hai."
                    else "Locked Date: $currentLockDate (is din ya pehle ki entries edit/delete/add nahi hongi).",
                    fontSize = 12.sp,
                    color = if (currentLockDate.isBlank()) TextMuted else SaleRed,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = lockText == mar31Curr, onClick = { lockText = mar31Curr }, label = { Text("31 Mar ${mar31Curr.take(4)}", fontSize = 11.sp) })
                    FilterChip(selected = lockText == mar31Prev, onClick = { lockText = mar31Prev }, label = { Text("31 Mar ${mar31Prev.take(4)}", fontSize = 11.sp) })
                    FilterChip(selected = lockText == yesterdayIso, onClick = { lockText = yesterdayIso }, label = { Text("Yesterday", fontSize = 11.sp) })
                }
                OutlinedTextField(
                    value = lockText,
                    onValueChange = { lockText = it },
                    label = { Text("Lock Up To Date (YYYY-MM-DD)") },
                    placeholder = { Text("e.g. 2026-03-31 (empty = unlock)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (currentLockDate.isNotBlank()) {
                    TextButton(onClick = { requestApply("") }, contentPadding = PaddingValues(0.dp)) {
                        Text("Clear / Unlock All Dates", color = SaleRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Text("Tip: GSTR-1 / FY close ke baad date lock lagane se purane records safe rehte hain.", fontSize = 10.5.sp, color = TextMuted)
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = { requestApply(lockText) }
            ) { Text("Save Lock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    pendingSave?.let { cleanDate ->
        PinVerifyDialog(
            expectedPin = AppPrefs.getPin(context),
            actionLabel = if (cleanDate.isBlank()) "Unlock Dates" else "Set Date Lock ($cleanDate)",
            onVerified = {
                pendingSave = null
                onSaveLockDate(cleanDate)
            },
            onDismiss = { pendingSave = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpeningAdjVoucherDialog(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    onApplyPartyOpeningAdj: (party: PartyEntity, signedDelta: Double, date: String, reason: String) -> Unit,
    onApplyItemOpeningAdj: (item: ItemEntity, variantName: String, signedDelta: Double, date: String, reason: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var tab by remember { mutableStateOf("party") } // party, item, log
    var selectedParty by remember(parties) { mutableStateOf(parties.firstOrNull()) }
    var partyExp by remember { mutableStateOf(false) }
    var selectedItem by remember(items) { mutableStateOf(items.firstOrNull()) }
    var itemExp by remember { mutableStateOf(false) }
    var selectedVariant by remember(selectedItem?.id) { mutableStateOf("") }
    var isIncrease by remember { mutableStateOf(true) }
    var valueText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(today) }
    var reasonText by remember { mutableStateOf("") }
    var logRefreshTick by remember { mutableStateOf(0) }

    val itemVariants = remember(selectedItem?.id) {
        selectedItem?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    val auditEntries = remember(firm.id, logRefreshTick) { AppPrefs.getOpeningAuditLog(context, firm.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Opening Adj Audit Voucher", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = tab == "party", onClick = { tab = "party" }, label = { Text("Party Adj", fontSize = 11.sp) })
                    FilterChip(selected = tab == "item", onClick = { tab = "item" }, label = { Text("Item Stock", fontSize = 11.sp) })
                    FilterChip(selected = tab == "log", onClick = { tab = "log"; logRefreshTick++ }, label = { Text("Audit Log (${auditEntries.size})", fontSize = 11.sp) })
                }

                when (tab) {
                    "party" -> {
                        if (parties.isEmpty()) {
                            Text("Pehle kam se kam ek party add karein.", fontSize = 12.sp, color = TextMuted)
                        } else {
                            ExposedDropdownMenuBox(expanded = partyExp, onExpandedChange = { partyExp = !partyExp }) {
                                OutlinedTextField(
                                    value = selectedParty?.let { "${it.name} (₹ %.2f)".format(it.bal) } ?: "Select Party",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Party") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExp) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = partyExp, onDismissRequest = { partyExp = false }) {
                                    parties.forEach { p ->
                                        DropdownMenuItem(
                                            text = { Text("${p.name} (₹ %.2f)".format(p.bal)) },
                                            onClick = { selectedParty = p; partyExp = false }
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("+ Debit (To Get)", fontSize = 11.sp) })
                                FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("- Credit (To Give)", fontSize = 11.sp) })
                            }
                            OutlinedTextField(
                                value = valueText,
                                onValueChange = { valueText = it },
                                label = { Text("Adjustment Amount (₹)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = dateText,
                                onValueChange = { dateText = it },
                                label = { Text("Voucher Date (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = reasonText,
                                onValueChange = { reasonText = it },
                                label = { Text("Reason (Required for Audit Trail)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Yeh Opening Adj voucher Cash/Bank/P&L ko touch nahi karta, sirf Party Balance + Opening Diff update karta hai.", fontSize = 10.5.sp, color = TextMuted)
                        }
                    }
                    "item" -> {
                        if (items.isEmpty()) {
                            Text("Pehle kam se kam ek item add karein.", fontSize = 12.sp, color = TextMuted)
                        } else {
                            ExposedDropdownMenuBox(expanded = itemExp, onExpandedChange = { itemExp = !itemExp }) {
                                OutlinedTextField(
                                    value = selectedItem?.let { "${it.name} (${it.stock} ${it.unit})" } ?: "Select Item",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Item") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = itemExp) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = itemExp, onDismissRequest = { itemExp = false }) {
                                    items.forEach { itm ->
                                        DropdownMenuItem(
                                            text = { Text("${itm.name} (${itm.stock} ${itm.unit})") },
                                            onClick = { selectedItem = itm; selectedVariant = ""; itemExp = false }
                                        )
                                    }
                                }
                            }
                            if (itemVariants.isNotEmpty()) {
                                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemVariants.forEach { v ->
                                        FilterChip(selected = selectedVariant == v.name, onClick = { selectedVariant = v.name }, label = { Text("${v.name} (${v.stock})", fontSize = 10.5.sp) })
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("+ Increase Stock", fontSize = 11.sp) })
                                FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("- Decrease Stock", fontSize = 11.sp) })
                            }
                            OutlinedTextField(
                                value = valueText,
                                onValueChange = { valueText = it },
                                label = { Text("Qty Delta (${selectedItem?.unit ?: "Unit"})") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = dateText,
                                onValueChange = { dateText = it },
                                label = { Text("Voucher Date (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = reasonText,
                                onValueChange = { reasonText = it },
                                label = { Text("Reason (Required for Audit Trail)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    else -> {
                        if (auditEntries.isEmpty()) {
                            Text("Abhi koi Opening Adjustment audit entry nahi hai.", fontSize = 12.sp, color = TextMuted)
                        } else {
                            auditEntries.take(25).forEach { e ->
                                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${e.kind}: ${e.targetName}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                        Text(
                                            "${e.date}  •  ${if (e.delta >= 0) "+" else ""}${"%.2f".format(e.delta)} ${e.unitOrLabel}  (${"%.2f".format(e.prevValue)} → ${"%.2f".format(e.newValue)})",
                                            fontSize = 11.sp,
                                            color = if (e.delta >= 0) SuccessGreen else SaleRed,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text("Reason: ${e.reason}  •  ${e.createdAt}", fontSize = 10.5.sp, color = TextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (tab != "log") {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    onClick = {
                        val mag = AccountingEngine.parseFiniteDoubleOrNull(valueText) ?: 0.0
                        if (mag <= 0.0) {
                            Toast.makeText(context, "Valid amount / qty dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (reasonText.isBlank()) {
                            Toast.makeText(context, "Audit reason likhna zaroori hai", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val dt = dateText.trim().ifBlank { today }
                        if (AppPrefs.isDateLocked(context, firm.id, dt)) {
                            Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val signed = if (isIncrease) mag else -mag
                        if (tab == "party") {
                            val p = selectedParty ?: return@Button
                            onApplyPartyOpeningAdj(p, signed, dt, reasonText.trim())
                        } else {
                            val itm = selectedItem ?: return@Button
                            if (itemVariants.isNotEmpty() && selectedVariant.isBlank()) {
                                Toast.makeText(context, "Variant / Size select karein", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            onApplyItemOpeningAdj(itm, selectedVariant, signed, dt, reasonText.trim())
                        }
                        onDismiss()
                    }
                ) { Text("Post Audit Voucher") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditTrailDialog(
    firm: FirmEntity,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var logs by remember(firm.id) { mutableStateOf(AppPrefs.getAuditLogs(context, firm.id)) }
    var filterAction by remember { mutableStateOf("ALL") }
    var confirmClear by remember { mutableStateOf(false) }

    val shown = remember(logs, filterAction) {
        if (filterAction == "ALL") logs else logs.filter { it.action.equals(filterAction, true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Audit Trail (${shown.size})", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("${firm.name} • Edit / Delete / Restore History", fontSize = 11.5.sp, color = TextMuted)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "EDIT", "DELETE", "RESTORE").forEach { tag ->
                        FilterChip(
                            selected = filterAction == tag,
                            onClick = { filterAction = tag },
                            label = { Text(tag, fontSize = 11.sp) }
                        )
                    }
                }
                if (shown.isEmpty()) {
                    Text(
                        "Abhi koi Edit/Delete/Restore history record nahi hai.\nAage jab bhi koi bill, cash/bank entry, ya BOM/batch edit ya delete hoga, uska record yahan save hoga.",
                        fontSize = 12.5.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                    ) {
                        items(shown) { e ->
                            val badgeColor = when (e.action) {
                                "DELETE" -> SaleRed
                                "RESTORE" -> SuccessGreen
                                else -> WarningOrange
                            }
                            Surface(
                                color = BgLight,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${e.action} • ${e.txnType} ${e.invNo}".trim(),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor
                                        )
                                        Text(e.timestamp, fontSize = 10.sp, color = TextMuted)
                                    }
                                    if (e.partyName.isNotBlank()) {
                                        Text(e.partyName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                    }
                                    Text(
                                        "₹${"%.2f".format(Locale.US, e.oldTotal)} → ₹${"%.2f".format(Locale.US, e.newTotal)}",
                                        fontSize = 11.5.sp,
                                        color = BrandBlue,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (e.summary.isNotBlank()) {
                                        Text(e.summary, fontSize = 10.5.sp, color = TextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (shown.isNotEmpty()) {
                    TextButton(onClick = {
                        val rows = shown.map { e ->
                            listOf(
                                e.timestamp,
                                e.action,
                                e.txnType,
                                e.invNo,
                                e.partyName,
                                "%.2f".format(Locale.US, e.oldTotal),
                                "%.2f".format(Locale.US, e.newTotal),
                                e.summary
                            )
                        }
                        NativeExportUtils.exportCsvReport(
                            context = context,
                            fileName = "Audit_Trail_${firm.name.replace(Regex("[^a-zA-Z0-9]+"), "_")}.csv",
                            header = listOf("Timestamp", "Action", "Voucher Type", "Invoice No", "Party", "Old Total", "New Total", "Details"),
                            rows = rows
                        )
                    }) { Text("Export CSV") }
                }
                Button(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("Clear", color = SaleRed) }
            }
        }
    )

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Audit Trail?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Is firm ki saari Edit/Delete history log clear ho jayegi. Accounting data par koi asar nahi padega.") },
            confirmButton = {
                Button(
                    onClick = {
                        AppPrefs.clearAuditLogs(context, firm.id)
                        logs = emptyList()
                        confirmClear = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Clear Log") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GstrPeriodPickerDialog(
    exportKind: String, // "export_gstr1", "export_gstr1_xlsx", "export_gstr2", "export_gstr2_xlsx"
    onConfirm: (filter: ReportFilterState, saveToDownloads: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val initialRange = remember { computeDatePresetRange("This Month") }
    var preset by remember { mutableStateOf("This Month") }
    var fromDate by remember { mutableStateOf(initialRange.first) }
    var toDate by remember { mutableStateOf(initialRange.second) }
    var saveToDownloads by remember { mutableStateOf(false) }

    val titleText = when (exportKind) {
        "export_gstr1" -> "Export GSTR-1 CSV"
        "export_gstr1_xlsx" -> "Export GSTR-1 Excel (4 Sheets)"
        "export_gstr2" -> "Export GSTR-2 CSV"
        else -> "Export GSTR-2 Excel (3 Sheets)"
    }
    val subtitleText = when (exportKind) {
        "export_gstr1_xlsx" -> "Sheets: B2B, B2C, CDNR & HSN"
        "export_gstr2_xlsx" -> "Sheets: GSTR-2, GSTR-3B & GST-Rates"
        "export_gstr1" -> "Sales & Credit Notes (UTF-8 CSV)"
        else -> "Purchases & Debit Notes (UTF-8 CSV)"
    }
    val periodLabel = if (fromDate.isBlank() && toDate.isBlank()) {
        "All Time"
    } else {
        "${if (fromDate.isNotBlank()) formatDisplayDateSlash(fromDate) else "Start"} TO ${if (toDate.isNotBlank()) formatDisplayDateSlash(toDate) else "Today"}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(titleText, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                Text(subtitleText, fontSize = 11.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Select Period", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DATE_PRESETS.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = {
                                preset = p
                                if (p != "Custom") {
                                    val (f, t) = computeDatePresetRange(p)
                                    fromDate = f
                                    toDate = t
                                }
                            },
                            label = { Text(p, fontSize = 11.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = if (fromDate.isNotBlank()) formatDisplayDateSlash(fromDate) else "Start",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("From") },
                            trailingIcon = { Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable {
                                    showAndroidDatePicker(context, fromDate) { picked ->
                                        preset = "Custom"
                                        fromDate = picked
                                    }
                                }
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = if (toDate.isNotBlank()) formatDisplayDateSlash(toDate) else "Today",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("To") },
                            trailingIcon = { Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable {
                                    showAndroidDatePicker(context, toDate) { picked ->
                                        preset = "Custom"
                                        toDate = picked
                                    }
                                }
                        )
                    }
                }
                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Range: $periodLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDark,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { saveToDownloads = !saveToDownloads },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Save Directly to Downloads", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                        Text("ON = Downloads/SalabAccounting • OFF = Share menu", fontSize = 10.5.sp, color = TextMuted)
                    }
                    Switch(checked = saveToDownloads, onCheckedChange = { saveToDownloads = it })
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (fromDate.isNotBlank() && toDate.isNotBlank() && fromDate > toDate) {
                        Toast.makeText(context, "From date, To date se pehle honi chahiye", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onConfirm(
                        ReportFilterState(preset = preset, fromDate = fromDate, toDate = toDate),
                        saveToDownloads
                    )
                }
            ) { Text("Export", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
