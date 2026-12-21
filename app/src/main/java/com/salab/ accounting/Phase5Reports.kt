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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*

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
    onBack: () -> Unit
) {
    val context = LocalContext.current

    val totalSales = txns.filter { it.type == "Sale" }.sumOf { it.total }
    val totalPurchases = txns.filter { it.type == "Purchase" }.sumOf { it.total }
    val totalExpenses = txns.filter { it.type == "Expense" }.sumOf { it.total }
    val netProfit = totalSales - totalPurchases - totalExpenses

    val receivables = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val payables = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
    val stockValue = items.sumOf { it.stock * (if (it.purchRate > 0) it.purchRate else it.saleRate) }
    val bankOpening = banks.sumOf { it.opening }
    val totalAssets = receivables + stockValue + bankOpening
    val netWorth = totalAssets - payables

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("Reports, PDF & Backup", fontWeight = FontWeight.Bold) }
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
                    val rows = txns.map {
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
                        productions = productions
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
        Text(label, fontSize = 13.sp, color = TextDark)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
