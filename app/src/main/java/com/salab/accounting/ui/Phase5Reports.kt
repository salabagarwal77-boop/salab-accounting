package com.salab.accounting.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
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
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsAndExportsSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity> = emptyList(),
    loans: List<LoanEntity> = emptyList(),
    assets: List<AssetEntity> = emptyList(),
    godowns: List<GodownEntity> = emptyList(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var fromDate by remember { mutableStateOf("") }
    var toDate by remember { mutableStateOf("") }

    val rangedTxns = txns.filter { t ->
        (fromDate.isBlank() || t.date >= fromDate) && (toDate.isBlank() || t.date <= toDate)
    }

    val totalSales = rangedTxns.filter { it.type == "Sale" }.sumOf { it.total }
    val totalPurchases = rangedTxns.filter { it.type == "Purchase" }.sumOf { it.total }
    val totalExpenses = rangedTxns.filter { it.type == "Expense" }.sumOf { it.total }
    val netProfit = totalSales - totalPurchases - totalExpenses

    val receivables = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val payables = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
    val stockValue = items.sumOf { it.stock * (if (it.purchRate > 0) it.purchRate else it.saleRate) }
    val bankOpening = banks.sumOf { it.opening }
    val totalAssets = receivables + stockValue + bankOpening
    val netWorth = totalAssets - payables

    fun sumTax(list: List<TxnEntity>): Double = list.sumOf { t ->
        try {
            val type = object : TypeToken<List<BillLine>>() {}.type
            val ls: List<BillLine> = Gson().fromJson(t.itemsJson, type) ?: emptyList()
            ls.sumOf { it.tax }
        } catch (_: Exception) { 0.0 }
    }
    val outputGst = sumTax(rangedTxns.filter { it.type == "Sale" })
    val inputGst = sumTax(rangedTxns.filter { it.type == "Purchase" })
    val netGst = outputGst - inputGst
    val lowStockItems = items.filter { it.minStock > 0 && it.stock <= it.minStock }

    val overdueParties = remember(parties) {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val now = System.currentTimeMillis()
        parties.filter { it.bal > 0 && it.lastDate.isNotBlank() }.map { p ->
            val days = try {
                val d = sdf.parse(p.lastDate)?.time ?: now
                ((now - d) / (1000L * 60 * 60 * 24)).toInt().coerceAtLeast(0)
            } catch (_: Exception) { 0 }
            Triple(p.name, p.bal, days)
        }.sortedByDescending { it.third }
    }

    val itemProfits = remember(rangedTxns, items) {
        val map = mutableMapOf<String, Double>()
        val lt = object : TypeToken<List<BillLine>>() {}.type
        rangedTxns.filter { it.type == "Sale" }.forEach { t ->
            val ls: List<BillLine> = try { Gson().fromJson(t.itemsJson, lt) ?: emptyList() } catch (_: Exception) { emptyList() }
            ls.forEach { l ->
                val itm = items.find { it.id == l.itemId }
                val cost = (itm?.purchRate ?: 0.0) * (if (l.baseQty > 0) l.baseQty else l.qty)
                val profit = l.taxable - cost
                map[l.name] = (map[l.name] ?: 0.0) + profit
            }
        }
        map.entries.sortedByDescending { it.value }.take(6)
    }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("Reports, PDF & Backup", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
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
            // Custom Date Range Filter (Phase 11)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = fromDate, onValueChange = { fromDate = it }, label = { Text("From (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = toDate, onValueChange = { toDate = it }, label = { Text("To (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.weight(1f))
            }

            // Profit & Loss Card
            ReportCard("Profit & Loss Summary") {
                ReportRow("Total Sales", "₹ %.2f".format(totalSales), SuccessGreen)
                ReportRow("Total Purchases", "₹ %.2f".format(totalPurchases), TextDark)
                ReportRow("Total Expenses", "₹ %.2f".format(totalExpenses), WarningOrange)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ReportRow("Estimated Net Profit", "₹ %.2f".format(netProfit), if (netProfit >= 0) SuccessGreen else SaleRed)
            }

            // Balance Sheet Card
            ReportCard("Balance Sheet (Auto-Tallied)") {
                ReportRow("Receivables (Debtors)", "₹ %.2f".format(receivables), SuccessGreen)
                ReportRow("Closing Stock Value", "₹ %.2f".format(stockValue), BrandBlue)
                ReportRow("Bank Opening Balances", "₹ %.2f".format(bankOpening), TextDark)
                ReportRow("Payables (Creditors)", "₹ %.2f".format(payables), WarningOrange)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ReportRow("Net Worth (Assets - Liab)", "₹ %.2f".format(netWorth), BrandBlue)
            }

            // GSTR-3B Summary Card
            ReportCard("GSTR-3B GST Summary") {
                ReportRow("Output GST (Sales)", "₹ %.2f".format(outputGst), SaleRed)
                ReportRow("Input GST Credit (Purchases)", "₹ %.2f".format(inputGst), SuccessGreen)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ReportRow(if (netGst >= 0) "Net GST Payable" else "Net ITC Credit", "₹ %.2f".format(kotlin.math.abs(netGst)), BrandBlue)
            }

            // Low Stock Alerts Card
            if (lowStockItems.isNotEmpty()) {
                ReportCard("Low Stock Alerts (${lowStockItems.size})") {
                    lowStockItems.take(8).forEach { it ->
                        ReportRow(it.name, "${it.stock} / ${it.minStock} ${it.unit}", SaleRed)
                    }
                }
            }

            // Party Ageing / Overdue Card (Phase 11)
            if (overdueParties.isNotEmpty()) {
                ReportCard("Party Ageing / Overdue (${overdueParties.size})") {
                    overdueParties.take(6).forEach { (pName, bal, days) ->
                        val bucket = when {
                            days > 60 -> "${days}d (60+)"
                            days > 30 -> "${days}d (30+)"
                            else -> "${days}d"
                        }
                        ReportRow("$pName ($bucket)", "₹ %.0f".format(bal), if (days > 30) SaleRed else WarningOrange)
                    }
                }
            }

            // Item-Wise Profit Card (Phase 11)
            if (itemProfits.isNotEmpty()) {
                ReportCard("Top Item-Wise Profit (Est.)") {
                    itemProfits.forEach { (iName, prof) ->
                        ReportRow(iName.take(24), "₹ %.2f".format(prof), if (prof >= 0) SuccessGreen else SaleRed)
                    }
                }
            }

            // Exports Section
            Text("EXPORTS & PDF TOOLS", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)

            Button(
                onClick = { NativeExportUtils.generateRateCardPdf(context, firm, items, isWholesale = true) },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PictureAsPdf, null)
                Spacer(Modifier.width(8.dp))
                Text("Generate Wholesale Rate Card PDF")
            }

            OutlinedButton(
                onClick = {
                    val header = listOf("Bill No", "Date", "Type", "Party", "Mode", "Total", "Paid", "Due")
                    val rows = rangedTxns.map {
                        listOf(it.no, it.date, it.type, it.partyName, it.payMode, "%.2f".format(it.total), "%.2f".format(it.paidAmt), "%.2f".format(it.balDue))
                    }
                    NativeExportUtils.exportCsvReport(context, "Salab_DayBook_GSTR1.csv", header, rows)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Export Transactions CSV (Excel)")
            }

            OutlinedButton(
                onClick = {
                    val header = listOf("GSTIN", "Party", "Bill No", "Date", "Taxable/Total", "GST%")
                    val rows = rangedTxns.filter { it.type == "Sale" }.map { t ->
                        val p = parties.find { it.id == t.partyId }
                        listOf(p?.gstin ?: "", t.partyName, t.no, t.date, "%.2f".format(t.total), "GST")
                    }
                    NativeExportUtils.exportCsvReport(context, "Salab_GSTR1_B2B_B2C.csv", header, rows)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Export GSTR-1 CSV")
            }

            OutlinedButton(
                onClick = {
                    val header = listOf("GSTIN", "Supplier", "Bill No", "Date", "Total", "Mode")
                    val rows = rangedTxns.filter { it.type == "Purchase" }.map { t ->
                        val p = parties.find { it.id == t.partyId }
                        listOf(p?.gstin ?: "", t.partyName, t.no, t.date, "%.2f".format(t.total), t.payMode)
                    }
                    NativeExportUtils.exportCsvReport(context, "Salab_GSTR2_Purchases.csv", header, rows)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Export GSTR-2 CSV (Purchases)")
            }

            OutlinedButton(
                onClick = {
                    val header = listOf("HSN", "Item", "Unit", "Stock", "GST%", "Sale Rate")
                    val rows = items.groupBy { it.hsn.ifBlank { "NA" } }.flatMap { (hsn, list) ->
                        list.map { listOf(hsn, it.name, it.unit, it.stock.toString(), it.gst.toString(), it.saleRate.toString()) }
                    }
                    NativeExportUtils.exportCsvReport(context, "Salab_HSN_Summary.csv", header, rows)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Export HSN Summary CSV")
            }

            OutlinedButton(
                onClick = {
                    val header = listOf("Name", "HSN", "Unit", "GST%", "Sale Rate", "Wholesale", "Cost", "Stock")
                    val rows = items.map {
                        listOf(it.name, it.hsn, it.unit, it.gst.toString(), it.saleRate.toString(), it.wholeRate.toString(), it.purchRate.toString(), it.stock.toString())
                    }
                    NativeExportUtils.exportCsvReport(context, "Salab_Items_Stock.csv", header, rows)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Export Items & Stock CSV")
            }

            Button(
                onClick = {
                    NativeExportUtils.exportJsonBackup(
                        context = context,
                        firms = listOf(firm),
                        parties = parties,
                        items = items,
                        txns = txns,
                        boms = boms,
                        banks = banks,
                        productions = productions,
                        cheques = cheques,
                        loans = loans,
                        assets = assets,
                        godowns = godowns
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Export Full JSON Backup (Native)")
            }
        }
    }
}

@Composable
fun ReportCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = BrandBlue)
            content()
        }
    }
}

@Composable
fun ReportRow(label: String, value: String, valueColor: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1, softWrap = false)
    }
}
