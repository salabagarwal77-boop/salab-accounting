package com.salab.accounting.ui

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

data class ReportDef(
    val id: String,
    val title: String,
    val category: String,
    val needsParty: Boolean = false,
    val needsBank: Boolean = false,
    val needsLoan: Boolean = false,
    val supportsTheme: Boolean = false,
    val supportsTxnFilter: Boolean = false,
    val supportsGstFilter: Boolean = false
)

val REPORT_CATEGORIES = listOf(
    "Transaction",
    "Party reports",
    "GST reports",
    "Item/Stock reports",
    "Business status",
    "Taxes",
    "Expense reports",
    "Sale/Purchase Order reports",
    "Loan Reports"
)

val ALL_REPORT_DEFS: List<ReportDef> = listOf(
    // 1. Transaction (9)
    ReportDef("sale_report", "Sale Report", "Transaction", supportsTheme = true),
    ReportDef("purchase_report", "Purchase Report", "Transaction", supportsTheme = true),
    ReportDef("day_book", "Day Book", "Transaction", supportsTxnFilter = true),
    ReportDef("all_transactions", "All Transactions", "Transaction", supportsTxnFilter = true),
    ReportDef("bill_wise_profit", "Bill Wise Profit", "Transaction"),
    ReportDef("profit_loss", "Profit & Loss", "Transaction"),
    ReportDef("cashflow", "Cashflow", "Transaction"),
    ReportDef("balance_sheet", "Balance Sheet", "Transaction"),
    ReportDef("trial_balance", "Trial Balance", "Transaction"),

    // 2. Party reports (5)
    ReportDef("party_statement", "Party Statement", "Party reports", needsParty = true, supportsTheme = true),
    ReportDef("party_performance", "Party Performance & Ranking", "Party reports"),
    ReportDef("party_wise_pl", "Party Wise Profit & Loss", "Party reports"),
    ReportDef("all_parties", "All Parties Report", "Party reports"),
    ReportDef("party_by_items", "Party Report by Items", "Party reports", needsParty = false),
    ReportDef("receivable_ageing", "Receivable Ageing (30/60/90)", "Party reports"),
    ReportDef("payable_ageing", "Payable Ageing (30/60/90)", "Party reports"),
    ReportDef("sale_purch_by_party", "Sale/Purchase by Party", "Party reports"),

    // 3. GST reports (7)
    ReportDef("gstr_1", "GSTR-1", "GST reports", supportsGstFilter = true),
    ReportDef("gstr1_b2b", "GSTR-1 B2B (GSTIN-wise)", "GST reports", supportsGstFilter = true),
    ReportDef("gstr1_b2c", "GSTR-1 B2C Summary", "GST reports", supportsGstFilter = true),
    ReportDef("gstr1_cdnr", "GSTR-1 CDNR (Credit/Debit Notes)", "GST reports", supportsGstFilter = true),
    ReportDef("gstr_2", "GSTR-2", "GST reports", supportsGstFilter = true),
    ReportDef("gstr_3b", "GSTR-3B", "GST reports"),
    ReportDef("gst_txn_report", "GST Transaction report", "GST reports", supportsGstFilter = true, supportsTxnFilter = true),
    ReportDef("gstr_9", "GSTR-9", "GST reports"),
    ReportDef("sale_summary_hsn", "Sale Summary by HSN", "GST reports", supportsGstFilter = true),
    ReportDef("sac_report", "SAC Report", "GST reports", supportsGstFilter = true),

    // 4. Item/Stock reports (13)
    ReportDef("stock_summary", "Stock Summary Report", "Item/Stock reports"),
    ReportDef("item_by_party", "Item Report by Party", "Item/Stock reports"),
    ReportDef("item_performance", "Item Performance & Ranking", "Item/Stock reports"),
    ReportDef("item_wise_pl", "Item Wise Profit & Loss", "Item/Stock reports"),
    ReportDef("low_stock_summary", "Low Stock Summary Report", "Item/Stock reports"),
    ReportDef("item_detail", "Item Detail Report", "Item/Stock reports"),
    ReportDef("stock_detail", "Stock Detail Report", "Item/Stock reports"),
    ReportDef("sale_purch_by_cat", "Sale/Purchase By Item Category", "Item/Stock reports"),
    ReportDef("stock_by_cat", "Stock summary By Item Category", "Item/Stock reports"),
    ReportDef("item_batch", "Item Batch Report", "Item/Stock reports"),
    ReportDef("item_serial", "Item Serial Report", "Item/Stock reports"),
    ReportDef("item_wise_discount", "Item Wise Discount", "Item/Stock reports"),
    ReportDef("manufacturing_report", "Manufacturing Report", "Item/Stock reports"),
    ReportDef("consumption_report", "Consumption Report", "Item/Stock reports"),

    // 5. Business status (2)
    ReportDef("bank_statement", "Bank Statement", "Business status", needsBank = true),
    ReportDef("discount_report", "Discount Report", "Business status"),

    // 6. Taxes (6)
    ReportDef("gst_report", "GST Report", "Taxes"),
    ReportDef("gst_rate_report", "GST Rate Report", "Taxes", supportsGstFilter = true),
    ReportDef("form_27eq", "Form No. 27EQ", "Taxes"),
    ReportDef("tcs_receivable", "TCS Receivable", "Taxes"),
    ReportDef("tds_payable", "TDS Payable", "Taxes"),
    ReportDef("tds_receivable", "TDS Receivable", "Taxes"),

    // 7. Expense reports (3)
    ReportDef("expense_txn", "Expense Transaction Report", "Expense reports"),
    ReportDef("expense_category", "Expense Category Report", "Expense reports"),
    ReportDef("expense_item", "Expense Item Report", "Expense reports"),

    // 8. Sale/Purchase Order reports (2)
    ReportDef("order_txn", "Sale/Purchase Order Transaction Report", "Sale/Purchase Order reports"),
    ReportDef("order_item", "Sale/Purchase Order Item Report", "Sale/Purchase Order reports"),

    // 9. Loan Reports (1)
    ReportDef("loan_statement", "Loan Statement", "Loan Reports", needsLoan = true)
)

data class ReportFilterState(
    val preset: String = "This Month",
    val fromDate: String = "",
    val toDate: String = "",
    val viewTheme: String = "Accounting View", // "Accounting View" or "Detailed View"
    val pdfOrientation: String = "Auto", // "Auto", "Portrait", "Landscape"
    val selectedPartyId: Long? = null,
    val selectedBankName: String = "",
    val selectedLoanId: Long? = null,
    val txnTypeFilter: String = "All",
    val gstSlabFilter: String = "All"
)

val DATE_PRESETS = listOf(
    "This Month",
    "Last Month",
    "Today",
    "This Quarter",
    "This FY",
    "Last FY",
    "All Time",
    "Custom"
)

fun computeDatePresetRange(preset: String): Pair<String, String> {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val cal = Calendar.getInstance()
    fun fmt(c: Calendar) = sdf.format(c.time)

    return when (preset) {
        "Today" -> {
            val d = fmt(cal)
            d to d
        }
        "This Month" -> {
            val s = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
            val e = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }
            fmt(s) to fmt(e)
        }
        "Last Month" -> {
            val s = (cal.clone() as Calendar).apply { add(Calendar.MONTH, -1); set(Calendar.DAY_OF_MONTH, 1) }
            val e = (s.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }
            fmt(s) to fmt(e)
        }
        "This Quarter" -> {
            val curM = cal.get(Calendar.MONTH)
            val qStartM = (curM / 3) * 3
            val s = (cal.clone() as Calendar).apply { set(Calendar.MONTH, qStartM); set(Calendar.DAY_OF_MONTH, 1) }
            val e = (s.clone() as Calendar).apply { add(Calendar.MONTH, 2); set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }
            fmt(s) to fmt(e)
        }
        "This FY" -> {
            val yr = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH)
            val fyStartYr = if (m >= Calendar.APRIL) yr else yr - 1
            "$fyStartYr-04-01" to "${fyStartYr + 1}-03-31"
        }
        "Last FY" -> {
            val yr = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH)
            val fyStartYr = (if (m >= Calendar.APRIL) yr else yr - 1) - 1
            "$fyStartYr-04-01" to "${fyStartYr + 1}-03-31"
        }
        else -> "" to "" // All Time or Custom fallback
    }
}

private val gsonInstance = Gson()
private val billLineListType = object : TypeToken<List<BillLine>>() {}.type

private fun safeParseLines(itemsJson: String): List<BillLine> {
    if (itemsJson.isBlank() || itemsJson == "[]") return emptyList()
    return try {
        gsonInstance.fromJson<List<BillLine>>(itemsJson, billLineListType) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

private fun r2(v: Double): String = "%.2f".format(Locale.US, v)
private fun r0(v: Double): String = "%.0f".format(Locale.US, v)
private fun rs(v: Double): String = "₹ %.0f".format(Locale.US, v)
private fun rs2(v: Double): String = "₹ %.2f".format(Locale.US, v)

private fun formatFreeLineTag(l: BillLine): String {
    if (l.freeQty <= 0.0) return ""
    val qStr = if (l.freeQty % 1.0 == 0.0) "%.0f".format(Locale.US, l.freeQty)
    else "%.2f".format(Locale.US, l.freeQty).trimEnd('0').trimEnd('.')
    val fVar = l.freeVariantName?.trim().orEmpty()
    return if (fVar.isNotBlank()) "$qStr ($fVar)" else qStr
}

private fun txnFreeSummaryLabel(t: TxnEntity): String {
    val tags = safeParseLines(t.itemsJson).mapNotNull { l ->
        formatFreeLineTag(l).takeIf { it.isNotEmpty() }
    }
    return if (tags.isEmpty()) "" else "Free: ${tags.joinToString(", ")}"
}

private fun fmtDateRangeLabel(from: String, to: String): String {
    if (from.isBlank() && to.isBlank()) return "All Time"
    val f = if (from.isNotBlank()) formatDisplayDateSlash(from) else "Start"
    val t = if (to.isNotBlank()) formatDisplayDateSlash(to) else "Today"
    return "$f TO $t"
}

private fun inRange(date: String, from: String, to: String): Boolean {
    if (from.isNotBlank() && date.isNotBlank() && date < from) return false
    if (to.isNotBlank() && date.isNotBlank() && date > to) return false
    return true
}

private fun itemCategoryOf(itm: ItemEntity?): String {
    if (itm == null) return "Uncategorized"
    val hsnGroup = itm.hsn.trim().take(4)
    return when {
        itm.type.equals("Service", ignoreCase = true) -> "Services"
        hsnGroup.isNotBlank() -> "HSN $hsnGroup"
        else -> itm.unit.ifBlank { "General" }
    }
}

private fun itemCostRate(itm: ItemEntity?): Double {
    if (itm == null) return 0.0
    return if (itm.purchRate > 0.0) itm.purchRate else itm.saleRate
}

private fun estimateTxnProfit(t: TxnEntity, itemsById: Map<Long, ItemEntity>): Double {
    if (t.type != "Sale" && t.type != "Sale Return" && t.type != "Delivery Challan") return 0.0
    val ls = safeParseLines(t.itemsJson)
    if (ls.isEmpty()) return 0.0
    val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
    val sign = if (t.type == "Sale Return") -1.0 else 1.0
    return sign * ls.sumOf { l ->
        val itm = itemsById[l.itemId]
        val qtyBase = if (l.baseQty > 0.0) l.baseQty else l.qty
        val uFactor = if (l.qty > 0.0) qtyBase / l.qty else 1.0
        val cost = (itm?.purchRate ?: 0.0) * (qtyBase + l.freeQty.coerceAtLeast(0.0) * uFactor)
        (l.taxable * bd.discFactor) - cost
    }
}

private fun partyDebitCreditOf(t: TxnEntity, partyId: Long = 0L, partyName: String = ""): Pair<Double, Double> =
    AccountingEngine.partyDebitCreditOf(t, partyId, partyName)

private fun gstSlabMatches(gstPct: Double, filter: String): Boolean {
    if (filter == "All") return true
    val target = AccountingEngine.parseFiniteDoubleOrNull(filter.removeSuffix("%")) ?: return true
    return abs(gstPct - target) < 0.05
}

private fun extractExpenseCategory(t: TxnEntity): String {
    val meta = parseTxnMeta(t.note, "")
    val base = t.partyName.ifBlank { AccountingEngine.stripInternalTags(meta.userNote) }.trim()
    return when {
        base.startsWith("Loan EMI:", ignoreCase = true) -> "Loan EMI"
        base.contains(":") -> base.substringBefore(":").trim().ifBlank { "General Expense" }
        base.isNotBlank() -> base.take(26)
        else -> "General Expense"
    }
}


private class ReportBuildContext(
    val def: ReportDef,
    val firm: FirmEntity,
    val parties: List<PartyEntity>,
    val items: List<ItemEntity>,
    val txns: List<TxnEntity>,
    val boms: List<BomEntity>,
    val banks: List<BankEntity>,
    val productions: List<ProductionEntity>,
    val cheques: List<ChequeEntity>,
    val loans: List<LoanEntity>,
    val assets: List<AssetEntity>,
    val godowns: List<GodownEntity>,
    val filter: ReportFilterState
) {
    val partyById: Map<Long, PartyEntity> = parties.associateBy { it.id }
    val partyByNameLower: Map<String, PartyEntity> = parties
        .filter { it.name.isNotBlank() }
        .associateBy { it.name.trim().lowercase(Locale.US) }
    val itemById: Map<Long, ItemEntity> = items.associateBy { it.id }
    fun partyGstinOf(t: TxnEntity): String =
        AccountingEngine.resolvePartyGstinForTxn(t, partyById, partyByNameLower)
    val dateLabel: String = fmtDateRangeLabel(filter.fromDate, filter.toDate)
    val rangedTxns: List<TxnEntity> = txns.filter { inRange(it.date, filter.fromDate, filter.toDate) }
        .sortedWith(compareBy<TxnEntity> { it.date }.thenBy { it.id })
    val rangedProds: List<ProductionEntity> = productions.filter { inRange(it.date, filter.fromDate, filter.toDate) }
        .sortedWith(compareBy<ProductionEntity> { it.date }.thenBy { it.id })

    val filterSummary: String = run {
        val tags = mutableListOf<String>()
        if (def.supportsTheme) tags.add("Theme: ${filter.viewTheme}")
        if (def.supportsTxnFilter && filter.txnTypeFilter != "All") tags.add("Type: ${filter.txnTypeFilter}")
        if (def.supportsGstFilter && filter.gstSlabFilter != "All") tags.add("GST: ${filter.gstSlabFilter}")
        if (filter.pdfOrientation != "Auto") tags.add("PDF: ${filter.pdfOrientation}")
        tags.joinToString(" | ")
    }

    fun base(
        title: String = def.title,
        kpis: List<ReportKpi> = emptyList(),
        headers: List<String>,
        rows: List<List<String>>,
        totals: List<String> = emptyList(),
        weights: List<Float> = emptyList(),
        numCols: Set<Int> = emptySet(),
        footnote: String = "",
        extraFilter: String = ""
    ) = ReportDataset(
        reportId = def.id,
        title = title,
        category = def.category,
        dateRangeLabel = dateLabel,
        filterSummary = listOf(filterSummary, extraFilter).filter { it.isNotBlank() }.joinToString(" | "),
        kpis = kpis,
        headers = headers,
        rows = rows,
        totalsRow = totals,
        colWeights = weights,
        numericCols = numCols,
        footnote = footnote
    )
}

fun buildReportDataset(
    def: ReportDef,
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    filter: ReportFilterState
): ReportDataset {
    val ctx = ReportBuildContext(
        def = def,
        firm = firm,
        parties = parties,
        items = items,
        txns = txns,
        boms = boms,
        banks = banks,
        productions = productions,
        cheques = cheques,
        loans = loans,
        assets = assets,
        godowns = godowns,
        filter = filter
    )
    return ctx.buildTxnReports()
        ?: ctx.buildPartyReports()
        ?: ctx.buildGstReports()
        ?: ctx.buildItemStockReports()
        ?: ctx.buildMiscReports()
        ?: ctx.base(headers = listOf("Info"), rows = listOf(listOf("Report not found")))
}

private fun ReportBuildContext.buildTxnReports(): ReportDataset? {
    return when (def.id) {
        // ---------- 1. TRANSACTION REPORTS ----------
        "sale_report" -> {
            val sales = rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
            val netSale = sales.sumOf { if (it.type == "Sale") it.total else -it.total }
            val totRecv = sales.filter { it.type == "Sale" }.sumOf { it.paidAmt }
            val totDue = sales.filter { it.type == "Sale" }.sumOf { it.balDue }
            val rows = sales.map { t ->
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                if (filter.viewTheme == "Accounting View") {
                    listOf(t.date, t.no.ifBlank { "-" }, t.partyName, t.type, r2(sign * t.total), r2(t.paidAmt), r2(t.balDue))
                } else {
                    val prof = estimateTxnProfit(t, itemById)
                    listOf(t.date, t.no.ifBlank { "-" }, t.partyName, AccountingEngine.formatPayModeDisplay(t, "₹"), r2(sign * t.total), r2(prof))
                }
            }
            val saleGdnBuckets = linkedMapOf<String, Pair<Int, Double>>()
            sales.forEach { t ->
                val gdn = AccountingEngine.parseGodownName(t.note).ifBlank { "Untracked" }
                val sgn = if (t.type == "Sale Return") -1.0 else 1.0
                val cur = saleGdnBuckets[gdn] ?: (0 to 0.0)
                saleGdnBuckets[gdn] = (cur.first + 1) to (cur.second + sgn * t.total)
            }
            val showSaleGdnSum = godowns.isNotEmpty() || saleGdnBuckets.keys.any { it != "Untracked" }
            val dsBase = if (filter.viewTheme == "Accounting View") {
                base(
                    kpis = listOf(ReportKpi("Net Sales", rs(netSale), "#15803D"), ReportKpi("Received", rs(totRecv), "#1565C0"), ReportKpi("Balance Due", rs(totDue), "#EA580C")),
                    headers = listOf("Date", "Inv No", "Party", "Type", "Total", "Received", "Due"),
                    rows = rows,
                    totals = listOf("Total", "${sales.size}", "", "", r2(netSale), r2(totRecv), r2(totDue)),
                    weights = listOf(1.0f, 0.8f, 1.9f, 1.0f, 1.0f, 1.0f, 1.0f),
                    numCols = setOf(4, 5, 6)
                )
            } else {
                val totProf = sales.sumOf { estimateTxnProfit(it, itemById) }
                base(
                    kpis = listOf(ReportKpi("Net Sales", rs(netSale), "#15803D"), ReportKpi("Est. Profit", rs(totProf), "#1565C0"), ReportKpi("Bills", "${sales.size}", "#0F172A")),
                    headers = listOf("Date", "Inv No", "Party", "Mode", "Amount", "Profit/Loss"),
                    rows = rows,
                    totals = listOf("Total", "${sales.size}", "", "", r2(netSale), r2(totProf)),
                    weights = listOf(1.0f, 0.8f, 2.0f, 1.0f, 1.1f, 1.1f),
                    numCols = setOf(4, 5)
                )
            }
            if (showSaleGdnSum && saleGdnBuckets.isNotEmpty()) {
                dsBase.copy(
                    summaryTitle = "Godown-Wise Net Sales Summary",
                    summaryHeaders = listOf("Godown / Store", "Bills", "Net Sales (₹)"),
                    summaryRows = saleGdnBuckets.entries.map { (g, v) -> listOf(g, "${v.first}", r2(v.second)) },
                    summaryTotalsRow = listOf("TOTAL", "${sales.size}", r2(netSale)),
                    summaryNumericCols = setOf(1, 2)
                )
            } else dsBase
        }

        "purchase_report" -> {
            val purch = rangedTxns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
            val netPurch = purch.sumOf { if (it.type == "Purchase") it.total else -it.total }
            val totPaid = purch.filter { it.type == "Purchase" }.sumOf { it.paidAmt }
            val totDue = purch.filter { it.type == "Purchase" }.sumOf { it.balDue }
            val purchGdnBuckets = linkedMapOf<String, Pair<Int, Double>>()
            purch.forEach { t ->
                val gdn = AccountingEngine.parseGodownName(t.note).ifBlank { "Untracked" }
                val sgn = if (t.type == "Purchase Return") -1.0 else 1.0
                val cur = purchGdnBuckets[gdn] ?: (0 to 0.0)
                purchGdnBuckets[gdn] = (cur.first + 1) to (cur.second + sgn * t.total)
            }
            val showPurchGdnSum = godowns.isNotEmpty() || purchGdnBuckets.keys.any { it != "Untracked" }
            val dsPurch = base(
                kpis = listOf(ReportKpi("Net Purchase", rs(netPurch), "#1565C0"), ReportKpi("Paid", rs(totPaid), "#15803D"), ReportKpi("Payable Due", rs(totDue), "#EA580C")),
                headers = listOf("Date", "Bill No", "Supplier", "Type", "Total", "Paid", "Due"),
                rows = purch.map { t ->
                    val s = if (t.type == "Purchase Return") -1.0 else 1.0
                    listOf(t.date, t.no.ifBlank { "-" }, t.partyName, t.type, r2(s * t.total), r2(t.paidAmt), r2(t.balDue))
                },
                totals = listOf("Total", "${purch.size}", "", "", r2(netPurch), r2(totPaid), r2(totDue)),
                weights = listOf(1.0f, 0.8f, 1.9f, 1.0f, 1.0f, 1.0f, 1.0f),
                numCols = setOf(4, 5, 6)
            )
            if (showPurchGdnSum && purchGdnBuckets.isNotEmpty()) {
                dsPurch.copy(
                    summaryTitle = "Godown-Wise Net Purchase Summary",
                    summaryHeaders = listOf("Godown / Store", "Bills", "Net Purchase (₹)"),
                    summaryRows = purchGdnBuckets.entries.map { (g, v) -> listOf(g, "${v.first}", r2(v.second)) },
                    summaryTotalsRow = listOf("TOTAL", "${purch.size}", r2(netPurch)),
                    summaryNumericCols = setOf(1, 2)
                )
            } else dsPurch
        }

        "day_book", "all_transactions" -> {
            val list = rangedTxns.filter { filter.txnTypeFilter == "All" || it.type == filter.txnTypeFilter }
            val totIn = list.sumOf { t ->
                when (t.type) {
                    "Sale", "Delivery Challan", "Purchase Return" -> t.paidAmt
                    "Payment-In", "Other Income", "Loan Receipt", "Asset Sale" -> t.total
                    "Cash Adjust", "Bank Adjust" -> if (!AccountingEngine.isNegativeAdjust(t)) t.total else 0.0
                    else -> 0.0
                }
            }
            val totOut = list.sumOf { t ->
                when (t.type) {
                    "Purchase", "Sale Return" -> t.paidAmt
                    "Payment-Out", "Expense", "Loan EMI", "Asset Purchase" -> t.total
                    "Cash Adjust", "Bank Adjust" -> if (AccountingEngine.isNegativeAdjust(t)) t.total else 0.0
                    else -> 0.0
                }
            }
            val totAmt = list.sumOf { it.total }
            val opAdjCount = list.count { it.type == "Opening Adj" }
            val dbNote = if (opAdjCount > 0) "$opAdjCount Opening Adj entry(ies) shown with Op. Dr/Cr; excluded from Cash/Bank Money In/Out." else ""
            base(
                kpis = listOf(ReportKpi("Entries", "${list.size}", "#1565C0"), ReportKpi("Money In", rs(totIn), "#15803D"), ReportKpi("Money Out", rs(totOut), "#E53935")),
                headers = listOf("Date", "Type", "No", "Party", "Mode", "Total", "Due"),
                rows = list.map { t ->
                    val gdn = AccountingEngine.parseGodownName(t.note)
                    val partyLabel = when (t.type) {
                        "Opening Adj" -> {
                            val rsn = AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote).removePrefix("Opening Adj:").trim()
                            if (rsn.isNotBlank()) "${t.partyName.ifBlank { "Party" }} (${rsn.take(26)})" else t.partyName.ifBlank { t.type }
                        }
                        else -> {
                            val fTag = txnFreeSummaryLabel(t)
                            val baseNm = t.partyName.ifBlank { t.type }
                            if (fTag.isNotBlank()) "$baseNm [$fTag]" else baseNm
                        }
                    }
                    val modeLabel = when {
                        t.type == "Opening Adj" -> {
                            val delta = AccountingEngine.parseOpeningAdjDelta(t.note) ?: 0.0
                            if (delta >= 0.0) "Op. Dr" else "Op. Cr"
                        }
                        gdn.isNotBlank() && godowns.size > 1 -> "${AccountingEngine.formatPayModeDisplay(t, "₹")} • $gdn"
                        else -> AccountingEngine.formatPayModeDisplay(t, "₹")
                    }
                    listOf(t.date, t.type, t.no.ifBlank { "-" }, partyLabel, modeLabel, r2(t.total), r2(t.balDue))
                },
                totals = listOf("Total", "${list.size}", "", "", "", r2(totAmt), r2(list.sumOf { it.balDue })),
                weights = listOf(1.0f, 1.1f, 0.7f, 1.8f, 0.9f, 1.0f, 0.9f),
                numCols = setOf(5, 6),
                footnote = dbNote
            )
        }

        "bill_wise_profit" -> {
            val sales = rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
            var totSale = 0.0; var totCost = 0.0; var totProf = 0.0
            val rows = sales.map { t ->
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val ls = safeParseLines(t.itemsJson)
                val taxable = sign * bd.netTaxable
                val cost = sign * ls.sumOf { l ->
                    val qB = if (l.baseQty > 0) l.baseQty else l.qty
                    val uF = if (l.qty > 0.0) qB / l.qty else 1.0
                    (itemById[l.itemId]?.purchRate ?: 0.0) * (qB + l.freeQty.coerceAtLeast(0.0) * uF)
                }
                val prof = taxable - cost
                val margin = if (abs(taxable) > 0.01) (prof / abs(taxable) * 100.0) else 0.0
                totSale += taxable; totCost += cost; totProf += prof
                val lbl = if (t.type == "Sale Return") "${t.no} (CN)" else t.no.ifBlank { "-" }
                listOf(t.date, lbl, t.partyName, r2(taxable), r2(cost), r2(prof), "%.1f%%".format(margin))
            }
            val avgMargin = if (totSale > 0) totProf / totSale * 100.0 else 0.0
            base(
                kpis = listOf(ReportKpi("Taxable Sale", rs(totSale), "#1565C0"), ReportKpi("Est. Profit", rs(totProf), if (totProf >= 0) "#15803D" else "#E53935"), ReportKpi("Margin", "%.1f%%".format(avgMargin), "#0F172A")),
                headers = listOf("Date", "Inv No", "Party", "Taxable Sale", "Est. Cost", "Profit", "Margin"),
                rows = rows,
                totals = listOf("Total", "${sales.size}", "", r2(totSale), r2(totCost), r2(totProf), "%.1f%%".format(avgMargin)),
                weights = listOf(1.0f, 0.8f, 1.8f, 1.1f, 1.0f, 1.0f, 0.8f),
                numCols = setOf(3, 4, 5),
                footnote = "Cost is estimated from each item's current purchase cost rate."
            )
        }

        "profit_loss" -> {
            val pnl = AccountingEngine.computePnLSummary(filter.fromDate, filter.toDate, items, txns, productions)
            val rows = mutableListOf(
                listOf("Trading Income", "Gross Sales (Excl. GST)", r2(pnl.grossSalesTaxable)),
                listOf("Trading Income", "Less: Sale Returns / CN (Excl. GST)", r2(-pnl.saleReturnsTaxable)),
                listOf("Trading Income", "Net Sales (Taxable)", r2(pnl.netSalesTaxable))
            )
            if (abs(pnl.netSaleFreight) > 0.01) rows.add(listOf("Trading Income", "Packing / Freight Charged", r2(pnl.netSaleFreight)))
            rows.add(listOf("COGS", "Opening Stock", r2(pnl.openingStockVal)))
            rows.add(listOf("COGS", "Add: Gross Purchases (Excl. GST)", r2(pnl.grossPurchTaxable)))
            rows.add(listOf("COGS", "Less: Purchase Returns / DN", r2(-pnl.purchReturnsTaxable)))
            if (abs(pnl.netPurchFreight) > 0.01) rows.add(listOf("COGS", "Add: Freight / Packing Paid", r2(pnl.netPurchFreight)))
            if (pnl.mfgOverhead > 0.01) rows.add(listOf("COGS", "Add: BOM Mfg Overhead", r2(pnl.mfgOverhead)))
            rows.add(listOf("COGS", "Less: Closing Stock", r2(-pnl.closingStockVal)))
            rows.add(listOf("COGS", "Cost of Goods Sold (COGS)", r2(pnl.cogs)))
            rows.add(listOf("Gross Result", "Gross Profit / (Loss)", r2(pnl.grossProfit)))
            if (abs(pnl.roundOffNet) > 0.01) rows.add(listOf("Indirect", "Round Off (Net)", r2(pnl.roundOffNet)))
            if (pnl.otherIncome > 0.01) rows.add(listOf("Indirect Inc", "Other Income", r2(pnl.otherIncome)))
            if (pnl.paymentDiscountReceived > 0.01) rows.add(listOf("Indirect Inc", "Discount Received (Payments)", r2(pnl.paymentDiscountReceived)))
            if (abs(pnl.assetGainLoss) > 0.01) rows.add(listOf("Indirect", "Asset Sale Gain / (Loss)", r2(pnl.assetGainLoss)))
            rows.add(listOf("Indirect Exp", "Operating Expenses", r2(-pnl.operatingExpenses)))
            if (pnl.paymentDiscountAllowed > 0.01) rows.add(listOf("Indirect Exp", "Discount Allowed (Payments)", r2(-pnl.paymentDiscountAllowed)))
            if (pnl.loanInterestExpense > 0.01) rows.add(listOf("Indirect Exp", "Loan Interest Expense", r2(-pnl.loanInterestExpense)))
            rows.add(listOf("Net Result", "Net Profit / (Loss)", r2(pnl.netProfit)))
            val fn = buildString {
                append("Taxable (Excl. GST) Trading P&L: Gross Profit = Net Sales - (Opening Stock + Net Purchases + Direct Costs - Closing Stock). Loan Principal & Asset Purchases are excluded from expenses.")
                if (pnl.legacyEmiPrincipalExcluded > 0.01) append(" Legacy EMI ₹%.0f excluded (no interest split).".format(pnl.legacyEmiPrincipalExcluded))
            }
            base(
                kpis = listOf(
                    ReportKpi("Net Sales", rs(pnl.netSalesTaxable), "#1565C0"),
                    ReportKpi("Gross Profit", rs(pnl.grossProfit), if (pnl.grossProfit >= 0) "#15803D" else "#E53935"),
                    ReportKpi("Net Profit", rs(pnl.netProfit), if (pnl.netProfit >= 0) "#15803D" else "#E53935")
                ),
                headers = listOf("Group", "Particulars", "Amount (₹)"),
                rows = rows,
                totals = listOf("Final", "Net Profit / (Loss)", r2(pnl.netProfit)),
                weights = listOf(1.1f, 2.5f, 1.3f),
                numCols = setOf(2),
                footnote = fn
            )
        }

        "cashflow" -> {
            var runBal = 0.0
            var totIn = 0.0
            var totOut = 0.0
            val rows = mutableListOf<List<String>>()
            rangedTxns.forEach { t ->
                val impact = calcCashImpact(t)
                if (impact != 0.0 || isCashAdjustTxn(t)) {
                    if (impact >= 0) totIn += impact else totOut += -impact
                    runBal += impact
                    rows.add(listOf(
                        t.date, t.type, t.partyName.ifBlank { t.type },
                        if (impact > 0) r2(impact) else "-",
                        if (impact < 0) r2(-impact) else "-",
                        r2(runBal)
                    ))
                }
            }
            base(
                kpis = listOf(ReportKpi("Cash In", rs(totIn), "#15803D"), ReportKpi("Cash Out", rs(totOut), "#E53935"), ReportKpi("Net Flow", rs(totIn - totOut), if (totIn >= totOut) "#15803D" else "#E53935")),
                headers = listOf("Date", "Type", "Party / Note", "Cash In", "Cash Out", "Running Cash"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", r2(totIn), r2(totOut), r2(runBal)),
                weights = listOf(1.0f, 1.1f, 1.8f, 1.0f, 1.0f, 1.1f),
                numCols = setOf(3, 4, 5)
            )
        }

        "balance_sheet" -> {
            val asOn = filter.toDate
            val asOnTxns = txns.filter { asOn.isBlank() || it.date <= asOn }
            val recv = parties.sumOf { p -> AccountingEngine.partyBalanceAsOn(p, asOn, txns).let { if (it > 0) it else 0.0 } }
            val pay = parties.sumOf { p -> AccountingEngine.partyBalanceAsOn(p, asOn, txns).let { if (it < 0) abs(it) else 0.0 } }
            val stockVal = AccountingEngine.computeStockValuationAsOn(
                asOnDate = asOn,
                inclusive = true,
                items = items,
                allTxns = txns,
                allProds = productions,
                excludeDeliveryChallans = true
            )
            val cashBal = asOnTxns.sumOf { AccountingEngine.cashImpactOf(it) }
            val bankNamesLower = banks.map { it.name.trim().lowercase() }.toSet()
            val bankBal = banks.sumOf { b -> b.opening + asOnTxns.sumOf { AccountingEngine.bankImpactOf(it, b.name) } }
            val unassignedBank = asOnTxns.sumOf { AccountingEngine.unassignedBankImpactOf(it, bankNamesLower) }
            val fixedAssets = AccountingEngine.assetsValueAsOn(assets, txns, asOn)
            val loanLiab = AccountingEngine.loansBalanceAsOn(loans, txns, asOn)
            val outGst = asOnTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
                .sumOf { (if (it.type == "Sale Return") -1.0 else 1.0) * AccountingEngine.effectiveBillTaxBreakdown(it).netTax }
            val inGst = asOnTxns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
                .sumOf { (if (it.type == "Purchase Return") -1.0 else 1.0) * AccountingEngine.effectiveBillTaxBreakdown(it).netTax }
            var tcsPay = 0.0; var tcsRecv = 0.0; var tdsPay = 0.0; var tdsRecv = 0.0
            asOnTxns.forEach { t ->
                when (t.type) {
                    "Sale" -> { val b = AccountingEngine.effectiveBillTaxBreakdown(t); tcsPay += b.tcsAmt; tdsRecv += b.tdsAmt }
                    "Sale Return" -> { val b = AccountingEngine.effectiveBillTaxBreakdown(t); tcsPay -= b.tcsAmt; tdsRecv -= b.tdsAmt }
                    "Purchase" -> { val b = AccountingEngine.effectiveBillTaxBreakdown(t); tdsPay += b.tdsAmt; tcsRecv += b.tcsAmt }
                    "Purchase Return" -> { val b = AccountingEngine.effectiveBillTaxBreakdown(t); tdsPay -= b.tdsAmt; tcsRecv -= b.tcsAmt }
                }
            }
            val tcsRecvPos = tcsRecv.coerceAtLeast(0.0)
            val tdsRecvPos = tdsRecv.coerceAtLeast(0.0)
            val tcsPayPos = tcsPay.coerceAtLeast(0.0)
            val tdsPayPos = tdsPay.coerceAtLeast(0.0)
            val netGstLiab = (outGst - inGst).coerceAtLeast(0.0)
            val itcAsset = (inGst - outGst).coerceAtLeast(0.0)
            val pnl = AccountingEngine.computePnLSummary(filter.fromDate, asOn, items, txns, productions)
            val totalAssets = recv + stockVal + cashBal + bankBal + unassignedBank + fixedAssets + itcAsset + tcsRecvPos + tdsRecvPos
            val totalLiab = pay + loanLiab + netGstLiab + tcsPayPos + tdsPayPos
            val totalEquity = totalAssets - totalLiab
            val openingCapital = totalEquity - pnl.netProfit
            val rows = mutableListOf(
                listOf("Assets", "Sundry Debtors (Receivable)", r2(recv)),
                listOf("Assets", "Closing Stock Inventory", r2(stockVal)),
                listOf("Assets", "Cash In-Hand", r2(cashBal)),
                listOf("Assets", "Bank Accounts (${banks.size})", r2(bankBal))
            )
            if (abs(unassignedBank) > 0.01) rows.add(listOf("Assets", "Unassigned / Orphaned Bank UPI", r2(unassignedBank)))
            rows.add(listOf("Assets", "Fixed Assets (${assets.size})", r2(fixedAssets)))
            rows.add(listOf("Assets", "Input GST Credit (ITC)", r2(itcAsset)))
            if (tcsRecvPos > 0.01) rows.add(listOf("Assets", "TCS Receivable", r2(tcsRecvPos)))
            if (tdsRecvPos > 0.01) rows.add(listOf("Assets", "TDS Receivable", r2(tdsRecvPos)))
            rows.add(listOf("Liabilities", "Sundry Creditors (Payable)", r2(pay)))
            rows.add(listOf("Liabilities", "Loans Outstanding (${loans.size})", r2(loanLiab)))
            rows.add(listOf("Liabilities", "Net GST Payable (Net of CN/DN)", r2(netGstLiab)))
            if (tcsPayPos > 0.01) rows.add(listOf("Liabilities", "TCS Payable", r2(tcsPayPos)))
            if (tdsPayPos > 0.01) rows.add(listOf("Liabilities", "TDS Payable", r2(tdsPayPos)))
            rows.add(listOf("Capital", "Opening Capital / Retained Equity", r2(openingCapital)))
            rows.add(listOf("Capital", "Period Net Profit / (Loss)", r2(pnl.netProfit)))
            rows.add(listOf("Capital", "Total Owner Equity / Net Worth", r2(totalEquity)))
            base(
                kpis = listOf(
                    ReportKpi("Total Assets", rs(totalAssets), "#1565C0"),
                    ReportKpi("Liabilities", rs(totalLiab), "#EA580C"),
                    ReportKpi("Net Worth", rs(totalEquity), if (totalEquity >= 0) "#15803D" else "#E53935")
                ),
                headers = listOf("Section", "Account Head", "Amount (₹)"),
                rows = rows,
                totals = listOf("Balanced", "Assets = Liab + Equity", r2(totalAssets)),
                weights = listOf(1.1f, 2.5f, 1.3f),
                numCols = setOf(2),
                footnote = run {
                    val asOnLbl = if (asOn.isNotBlank()) formatDisplayDateSlash(asOn) else "Today"
                    val pnlPeriodLbl = if (filter.fromDate.isNotBlank()) "${formatDisplayDateSlash(filter.fromDate)}–$asOnLbl" else "All-time to $asOnLbl"
                    val bsDiff = abs(totalAssets - (totalLiab + totalEquity))
                    "Balances as on $asOnLbl (stock, loans & fixed assets adjusted historically; unbilled Delivery Challans included in stock). Period Net Profit reflects $pnlPeriodLbl; Opening Capital is residual equity. Total Liab + Equity = ₹%.2f (Diff ₹%.2f).".format(Locale.US, totalLiab + totalEquity, bsDiff)
                }
            )
        }

        "trial_balance" -> {
            val tb = AccountingEngine.computeTrialBalance(
                filter.fromDate, filter.toDate, parties, items, banks, loans, assets, txns, productions
            )
            base(
                kpis = listOf(
                    ReportKpi("Total Debit", rs(tb.totalDebit), "#1565C0"),
                    ReportKpi("Total Credit", rs(tb.totalCredit), "#15803D"),
                    ReportKpi("Opening Diff", rs(abs(tb.rawDiff)), "#0F172A")
                ),
                headers = listOf("Ledger Group", "Debit (₹)", "Credit (₹)"),
                rows = tb.entries.map { listOf(it.first, if (it.second > 0.005) r2(it.second) else "-", if (it.third > 0.005) r2(it.third) else "-") },
                totals = listOf("Grand Total", r2(tb.totalDebit), r2(tb.totalCredit)),
                weights = listOf(2.4f, 1.2f, 1.2f),
                numCols = setOf(1, 2),
                footnote = "Double-entry GST-exclusive Trial Balance. Closing Stock (Memo, outside Dr/Cr totals): ₹%.2f. Opening Diff reflects prior capital / opening balances.".format(tb.closingStockMemo)
            )
        }

        else -> null
    }
}

private fun ReportBuildContext.buildPartyReports(): ReportDataset? {
    return when (def.id) {
        // ---------- 2. PARTY REPORTS ----------
        "party_statement" -> {
            val p = partyById[filter.selectedPartyId]
            if (p == null) {
                base(
                    kpis = listOf(ReportKpi("Total Debit", "₹ 0", "#1565C0"), ReportKpi("Total Credit", "₹ 0", "#15803D"), ReportKpi("Closing Balance", "₹ 0", "#0F172A")),
                    headers = listOf("Date", "Txns Type", "Debit", "Credit", "Balance"),
                    rows = emptyList()
                )
            } else {
                val pTxnsAll = txns.filter { AccountingEngine.txnTouchesParty(it, p) }
                    .sortedWith(compareBy<TxnEntity> { it.date }.thenBy { it.id })
                // Exact opening balance before fromDate by reversing txns >= fromDate from live p.bal
                val afterOrInNet = pTxnsAll
                    .filter { filter.fromDate.isBlank() || it.date.isBlank() || it.date >= filter.fromDate }
                    .sumOf { val (dr, cr) = partyDebitCreditOf(it, p.id, p.name); dr - cr }
                val openingBal = p.bal - afterOrInNet
                val pTxns = pTxnsAll.filter { inRange(it.date, filter.fromDate, filter.toDate) }
                var run = openingBal
                var totDr = 0.0
                var totCr = 0.0
                val rows = mutableListOf<List<String>>()
                val openLabel = if (openingBal >= 0) "Receivable Beginning Balance" else "Payable Beginning Balance"
                rows.add(
                    if (filter.viewTheme == "Accounting View") {
                        listOf(
                            filter.fromDate.ifBlank { "-" },
                            openLabel,
                            if (openingBal > 0) r2(openingBal) else "-",
                            if (openingBal < 0) r2(-openingBal) else "-",
                            r2(openingBal)
                        )
                    } else {
                        listOf(filter.fromDate.ifBlank { "-" }, openLabel, r2(openingBal), "-")
                    }
                )
                pTxns.forEach { t ->
                    val (dr, cr) = partyDebitCreditOf(t, p.id, p.name)
                    totDr += dr; totCr += cr; run += (dr - cr)
                    val extraDetail = when (t.type) {
                        "Opening Adj" -> {
                            val rsn = AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote).removePrefix("Opening Adj:").trim()
                            val dirLbl = if (dr >= cr) "Dr" else "Cr"
                            if (rsn.isNotBlank()) " ($dirLbl • ${rsn.take(24)})" else " ($dirLbl)"
                        }
                        else -> {
                            val fTag = txnFreeSummaryLabel(t)
                            if (fTag.isNotBlank()) " • $fTag" else ""
                        }
                    }
                    val label = "${t.type}${if (t.no.isNotBlank()) " #${t.no}" else ""}$extraDetail"
                    if (filter.viewTheme == "Accounting View") {
                        rows.add(listOf(t.date, label, if (dr > 0) r2(dr) else "-", if (cr > 0) r2(cr) else "-", r2(run)))
                    } else {
                        val amt = if (dr > 0) dr else -cr
                        val prof = if (t.type == "Sale") r2(estimateTxnProfit(t, itemById)) else "-"
                        rows.add(listOf(t.date, label, r2(amt), prof))
                    }
                }
                val closing = openingBal + totDr - totCr
                if (filter.viewTheme == "Accounting View") {
                    base(
                        title = "Party Statement — ${p.name}",
                        kpis = listOf(ReportKpi("Total Debit", rs(totDr), "#0F172A"), ReportKpi("Total Credit", rs(totCr), "#0F172A"), ReportKpi("Closing balance", rs(closing), if (closing >= 0) "#15803D" else "#EA580C")),
                        headers = listOf("Date", "Txns Type", "Debit (₹)", "Credit (₹)", "Balance (₹)"),
                        rows = rows,
                        totals = listOf("Closing", "${pTxns.size} txns", r2(totDr), r2(totCr), r2(closing)),
                        weights = listOf(1.0f, 2.0f, 1.0f, 1.0f, 1.1f),
                        numCols = setOf(2, 3, 4),
                        extraFilter = "Party: ${p.name}"
                    )
                } else {
                    val totProf = pTxns.filter { it.type == "Sale" }.sumOf { estimateTxnProfit(it, itemById) }
                    base(
                        title = "Party Statement — ${p.name}",
                        kpis = listOf(ReportKpi("Total Debit", rs(totDr), "#0F172A"), ReportKpi("Total Credit", rs(totCr), "#0F172A"), ReportKpi("Closing balance", rs(closing), if (closing >= 0) "#15803D" else "#EA580C")),
                        headers = listOf("Date", "Txns Type", "Sale Amount", "Profit/Loss"),
                        rows = rows,
                        totals = listOf("Total", "${pTxns.size} txns", r2(totDr - totCr), r2(totProf)),
                        weights = listOf(1.0f, 2.2f, 1.2f, 1.1f),
                        numCols = setOf(2, 3),
                        extraFilter = "Party: ${p.name}"
                    )
                }
            }
        }

        "party_performance" -> {
            val asOn = filter.toDate.ifBlank { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
            val perfRows = AccountingEngine.computePartyPerformance(parties, items, txns, filter.fromDate, filter.toDate, asOn)
            val activeBuyers = perfRows.filter { it.billCount > 0 || it.returnCount > 0 || it.netSaleTaxable > 0.005 }
            val bestParty = activeBuyers.firstOrNull()
            val totSale = activeBuyers.sumOf { it.netSaleTaxable }
            val totProf = activeBuyers.sumOf { it.estProfit }
            val rows = perfRows.filter { it.billCount > 0 || it.returnCount > 0 || it.purchaseTaxable > 0.005 || it.badge == "Inactive" }
                .mapIndexed { idx, r ->
                    listOf(
                        "${idx + 1}",
                        r.partyName,
                        r.badge,
                        "${r.performanceScore}",
                        "${r.billCount}",
                        r2(r.netSaleTaxable),
                        r2(r.estProfit),
                        "${"%.1f".format(Locale.US, r.profitMarginPct)}%",
                        "${"%.1f".format(Locale.US, r.returnRatePct)}%",
                        r2(r.currentBalance),
                        r.topItemName.ifBlank { "-" }
                    )
                }
            base(
                kpis = listOf(
                    ReportKpi("Best Party", bestParty?.partyName?.take(18) ?: "-", "#B45309"),
                    ReportKpi("Net Sale", rs(totSale), "#15803D"),
                    ReportKpi("Est. Profit", rs(totProf), if (totProf >= 0) "#15803D" else "#E53935"),
                    ReportKpi("Active Buyers", "${activeBuyers.size}", "#1565C0")
                ),
                headers = listOf("#", "Party", "Status", "Score", "Bills", "Net Sale", "Est. Profit", "Margin", "Ret %", "Balance", "Top Item"),
                rows = rows,
                totals = listOf("", "Total (${activeBuyers.size} buyers)", "", "", "${activeBuyers.sumOf { it.billCount }}", r2(totSale), r2(totProf), if (totSale > 0.01) "${"%.1f".format(Locale.US, totProf / totSale * 100.0)}%" else "0%", "", "", ""),
                weights = listOf(0.4f, 1.8f, 0.95f, 0.6f, 0.55f, 1.0f, 0.95f, 0.7f, 0.65f, 0.95f, 1.3f),
                numCols = setOf(0, 3, 4, 5, 6, 9),
                footnote = if (activeBuyers.any { it.hasMissingCost }) "Note: Kuch items ka Purchase Cost ₹0 hone se profit estimate approximate hai." else "Score / 100: Sale 40%, Profit 25%, Repeat Bills 20%, Return & Overdue Health 15%."
            )
        }

        "party_wise_pl" -> {
            val map = linkedMapOf<String, Triple<Double, Double, Double>>() // Party -> (Sale, Purch, Profit)
            rangedTxns.forEach { t ->
                if (t.partyName.isBlank()) return@forEach
                val cur = map[t.partyName] ?: Triple(0.0, 0.0, 0.0)
                when (t.type) {
                    "Sale" -> map[t.partyName] = Triple(cur.first + AccountingEngine.effectiveBillTaxBreakdown(t).netTaxable, cur.second, cur.third + estimateTxnProfit(t, itemById))
                    "Sale Return" -> map[t.partyName] = Triple(cur.first - AccountingEngine.effectiveBillTaxBreakdown(t).netTaxable, cur.second, cur.third + estimateTxnProfit(t, itemById))
                    "Purchase" -> map[t.partyName] = Triple(cur.first, cur.second + AccountingEngine.effectiveBillTaxBreakdown(t).netTaxable, cur.third)
                    "Purchase Return" -> map[t.partyName] = Triple(cur.first, cur.second - AccountingEngine.effectiveBillTaxBreakdown(t).netTaxable, cur.third)
                }
            }
            val rows = map.entries.sortedByDescending { it.value.third }.map { (nm, v) ->
                listOf(nm, r2(v.first), r2(v.second), r2(v.third))
            }
            val totSale = map.values.sumOf { it.first }
            val totProf = map.values.sumOf { it.third }
            base(
                kpis = listOf(ReportKpi("Parties", "${rows.size}", "#1565C0"), ReportKpi("Total Sale", rs(totSale), "#15803D"), ReportKpi("Est. Profit", rs(totProf), if (totProf >= 0) "#15803D" else "#E53935")),
                headers = listOf("Party Name", "Sale Amt", "Purchase Amt", "Est. Profit"),
                rows = rows,
                totals = listOf("Total", r2(totSale), r2(map.values.sumOf { it.second }), r2(totProf)),
                weights = listOf(2.2f, 1.1f, 1.1f, 1.1f),
                numCols = setOf(1, 2, 3)
            )
        }

        "all_parties" -> {
            val recv = parties.filter { it.bal > 0 }.sumOf { it.bal }
            val pay = parties.filter { it.bal < 0 }.sumOf { abs(it.bal) }
            base(
                kpis = listOf(ReportKpi("Parties", "${parties.size}", "#1565C0"), ReportKpi("Receivable", rs(recv), "#15803D"), ReportKpi("Payable", rs(pay), "#EA580C")),
                headers = listOf("Party Name", "Group", "Phone", "GSTIN", "Balance", "Type"),
                rows = parties.sortedBy { it.name.lowercase() }.map { p ->
                    listOf(p.name, p.groupName, p.phone.ifBlank { "-" }, p.gstin.ifBlank { "-" }, r2(abs(p.bal)), if (p.bal >= 0) "Receivable" else "Payable")
                },
                totals = listOf("Total (${parties.size})", "", "", "", r2(recv - pay), if (recv >= pay) "Net Recv" else "Net Pay"),
                weights = listOf(2.0f, 1.0f, 1.1f, 1.4f, 1.0f, 0.9f),
                numCols = setOf(4)
            )
        }

        "receivable_ageing", "payable_ageing" -> {
            val isRec = def.id == "receivable_ageing"
            val asOn = filter.toDate.ifBlank { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
            val rows = mutableListOf<List<String>>()
            var tot0_30 = 0.0
            var tot31_60 = 0.0
            var tot61_90 = 0.0
            var tot90p = 0.0
            var grandDue = 0.0
            parties.sortedBy { it.name.lowercase() }.forEach { p ->
                val pbs = AccountingEngine.computePendingBills(p.id, isRec, txns, asOn)
                if (pbs.isNotEmpty()) {
                    var b0 = 0.0; var b30 = 0.0; var b60 = 0.0; var b90 = 0.0
                    var maxDays = 0L
                    pbs.forEach { pb ->
                        if (pb.ageDays > maxDays) maxDays = pb.ageDays
                        when {
                            pb.ageDays <= 30L -> b0 += pb.remainingDue
                            pb.ageDays <= 60L -> b30 += pb.remainingDue
                            pb.ageDays <= 90L -> b60 += pb.remainingDue
                            else -> b90 += pb.remainingDue
                        }
                    }
                    val rowTot = AccountingEngine.round2(b0 + b30 + b60 + b90)
                    if (rowTot > 0.005) {
                        tot0_30 += b0; tot31_60 += b30; tot61_90 += b60; tot90p += b90; grandDue += rowTot
                        rows.add(listOf(p.name, r2(b0), r2(b30), r2(b60), r2(b90), r2(rowTot), "${maxDays}d (${pbs.size})"))
                    }
                }
            }
            base(
                kpis = listOf(
                    ReportKpi(if (isRec) "Total Receivable" else "Total Payable", rs(grandDue), if (isRec) "#15803D" else "#D93025"),
                    ReportKpi("0–30 Days", rs(tot0_30), "#1565C0"),
                    ReportKpi("31–60 Days", rs(tot31_60), "#EA580C"),
                    ReportKpi("90+ Overdue", rs(tot90p), "#E53935")
                ),
                headers = listOf("Party Name", "0–30d", "31–60d", "61–90d", "90+d", "Total Due", "Oldest"),
                rows = rows,
                totals = listOf("TOTAL", r2(tot0_30), r2(tot31_60), r2(tot61_90), r2(tot90p), r2(grandDue), "${rows.size}"),
                weights = listOf(1.6f, 0.85f, 0.85f, 0.85f, 0.85f, 0.95f, 0.8f),
                numCols = setOf(1, 2, 3, 4, 5),
                footnote = "Bill-by-bill ageing computed as on $asOn using explicit bill allocations + FIFO fallback for unallocated payments."
            )
        }

        "party_by_items" -> {
            val map = linkedMapOf<Pair<String, String>, Triple<Double, Double, Double>>() // (Party, Item) -> (SaleQty, PurchQty, Amt)
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val k = t.partyName to l.name
                    val c = map[k] ?: Triple(0.0, 0.0, 0.0)
                    if (t.type == "Sale") map[k] = Triple(c.first + l.qty, c.second, c.third + l.total)
                    else map[k] = Triple(c.first, c.second + l.qty, c.third + l.total)
                }
            }
            val rows = map.entries.map { (k, v) ->
                listOf(k.first, k.second, r0(v.first), r0(v.second), r2(v.third))
            }
            base(
                kpis = listOf(ReportKpi("Rows", "${rows.size}", "#1565C0"), ReportKpi("Sale Qty", r0(map.values.sumOf { it.first }), "#15803D"), ReportKpi("Value", rs(map.values.sumOf { it.third }), "#0F172A")),
                headers = listOf("Party", "Item", "Sale Qty", "Purch Qty", "Total Value"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", r0(map.values.sumOf { it.first }), r0(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(1.6f, 1.8f, 0.8f, 0.8f, 1.1f),
                numCols = setOf(2, 3, 4)
            )
        }

        "sale_purch_by_party" -> {
            val map = linkedMapOf<String, Pair<Double, Double>>() // Party -> (Sale, Purch)
            rangedTxns.forEach { t ->
                if (t.partyName.isBlank()) return@forEach
                val c = map[t.partyName] ?: (0.0 to 0.0)
                when (t.type) {
                    "Sale" -> map[t.partyName] = (c.first + t.total) to c.second
                    "Sale Return" -> map[t.partyName] = (c.first - t.total) to c.second
                    "Purchase" -> map[t.partyName] = c.first to (c.second + t.total)
                    "Purchase Return" -> map[t.partyName] = c.first to (c.second - t.total)
                }
            }
            val totS = map.values.sumOf { it.first }
            val totP = map.values.sumOf { it.second }
            base(
                kpis = listOf(ReportKpi("Parties", "${map.size}", "#1565C0"), ReportKpi("Net Sale", rs(totS), "#15803D"), ReportKpi("Net Purchase", rs(totP), "#EA580C")),
                headers = listOf("Party Name", "Net Sale", "Net Purchase", "Difference"),
                rows = map.entries.sortedByDescending { it.value.first + it.value.second }.map { (nm, v) ->
                    listOf(nm, r2(v.first), r2(v.second), r2(v.first - v.second))
                },
                totals = listOf("Total", r2(totS), r2(totP), r2(totS - totP)),
                weights = listOf(2.2f, 1.1f, 1.1f, 1.1f),
                numCols = setOf(1, 2, 3)
            )
        }

        else -> null
    }
}

private fun ReportBuildContext.buildGstReports(): ReportDataset? {
    fun fmtHsnQty(q: Double): String {
        val clean = AccountingEngine.round2(q)
        return if (clean % 1.0 == 0.0) "%.0f".format(Locale.US, clean)
        else "%.2f".format(Locale.US, clean).trimEnd('0').trimEnd('.')
    }

    return when (def.id) {
        // ---------- 3. GST REPORTS ----------
        "gstr1_b2b" -> {
            val sales = rangedTxns.filter { it.type == "Sale" }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            sales.forEach { t ->
                val gstin = partyGstinOf(t)
                if (gstin.isNotBlank() && !AccountingEngine.isValidGstin(gstin)) invalidGstinCount += 1
                if (!AccountingEngine.isValidGstin(gstin)) return@forEach
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double
                val igst: Double
                val cgst: Double
                val sgst: Double
                val invVal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = bd.netTaxable
                    igst = bd.igst
                    cgst = bd.cgst
                    sgst = bd.sgst
                    invVal = t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; invVal = bd.netTaxable
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        invVal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += invVal
                rows.add(listOf(gstin, t.partyName, t.no.ifBlank { "-" }, t.date, if (t.isInterState) "Inter" else "Intra", r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(invVal)))
            }
            val fn = buildString {
                append("CA-ready GSTR-1 B2B table (strict 15-char valid GSTIN; deleted-party [PGSTIN] snapshots preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs invoice(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized invoice(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount sale(s) had invalid/incomplete GSTIN and moved to B2C summary.")
            }
            base(
                kpis = listOf(
                    ReportKpi("B2B Invoices", "${rows.size}", "#1565C0"),
                    ReportKpi("B2B Taxable", rs(totTxbl), "#0F172A"),
                    ReportKpi("B2B GST", rs(totIgst + totCgst + totSgst), "#E53935"),
                    ReportKpi("Invoice Value", rs(totVal), "#15803D")
                ),
                headers = listOf("GSTIN", "Receiver Name", "Inv No", "Date", "Type", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("TOTAL", "${rows.size} B2B", "", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(1.45f, 1.4f, 0.7f, 0.9f, 0.6f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(5, 6, 7, 8, 9),
                footnote = fn
            )
        }

        "gstr1_b2c" -> {
            val sales = rangedTxns.filter { it.type == "Sale" }
            data class B2cAcc(var count: Int = 0, var txbl: Double = 0.0, var igst: Double = 0.0, var cs: Double = 0.0)
            val map = sortedMapOf<String, B2cAcc>()
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            sales.forEach { t ->
                val gstin = partyGstinOf(t)
                if (AccountingEngine.isValidGstin(gstin)) return@forEach
                if (gstin.isNotBlank()) invalidGstinCount += 1
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val supplyType = if (t.isInterState) "Inter-State" else "Intra-State"
                if (rawLines.isEmpty()) {
                    if (filter.gstSlabFilter == "All" || gstSlabMatches(0.0, filter.gstSlabFilter)) {
                        emptyLineDocs += 1
                        val acc = map.getOrPut("$supplyType|0% (Unitemized)") { B2cAcc() }
                        acc.count += 1
                        acc.txbl += bd.netTaxable
                    }
                    return@forEach
                }
                val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                if (filter.gstSlabFilter != "All" && ls.isEmpty()) return@forEach
                ls.forEach { l ->
                    val key = "${supplyType}|${AccountingEngine.formatGstPct(l.gst)}"
                    val acc = map.getOrPut(key) { B2cAcc() }
                    acc.count += 1
                    acc.txbl += l.taxable * bd.discFactor
                    val lineTax = l.tax * bd.discFactor
                    if (t.isInterState) acc.igst += lineTax else acc.cs += lineTax
                }
                if (filter.gstSlabFilter == "All" && bd.billTaxExtra > 0.005) {
                    billTaxDocs += 1
                    val acc = map.getOrPut("$supplyType|Extra Bill Tax") { B2cAcc() }
                    acc.count += 1
                    if (t.isInterState) acc.igst += bd.billTaxExtra else acc.cs += bd.billTaxExtra
                }
            }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0
            val rows = map.entries.map { (k, a) ->
                val parts = k.split("|")
                val (cgst, sgst) = AccountingEngine.splitCgstSgst(a.cs)
                val igst = AccountingEngine.round2(a.igst)
                val txbl = AccountingEngine.round2(a.txbl)
                val tot = AccountingEngine.round2(txbl + igst + cgst + sgst)
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst
                listOf(parts[0], parts.getOrElse(1) { "0%" }, "${a.count}", r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(tot))
            }
            val grandVal = AccountingEngine.round2(totTxbl + totIgst + totCgst + totSgst)
            val fn = buildString {
                append("GSTR-1 B2CS summary (unregistered / invalid-GSTIN sales grouped by Supply Type & GST Slab).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs sale(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized sale(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount sale(s) had invalid/incomplete GSTIN.")
            }
            base(
                kpis = listOf(
                    ReportKpi("B2C Taxable", rs(totTxbl), "#1565C0"),
                    ReportKpi("B2C GST", rs(totIgst + totCgst + totSgst), "#E53935"),
                    ReportKpi("B2C Total", rs(grandVal), "#15803D")
                ),
                headers = listOf("Supply Type", "GST Rate", "Lines", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("TOTAL", "", "${rows.size} Slabs", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(grandVal)),
                weights = listOf(1.25f, 0.85f, 0.6f, 0.95f, 0.8f, 0.8f, 0.8f, 1.0f),
                numCols = setOf(2, 3, 4, 5, 6, 7),
                footnote = fn
            )
        }

        "gstr1_cdnr" -> {
            val notes = rangedTxns.filter { it.type == "Sale Return" }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            notes.forEach { t ->
                val gstin = partyGstinOf(t)
                val validGstin = AccountingEngine.isValidGstin(gstin)
                if (gstin.isNotBlank() && !validGstin) invalidGstinCount += 1
                val seg = if (validGstin) "CDNR" else "CDNUR"
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double; val noteVal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = bd.netTaxable; igst = bd.igst; cgst = bd.cgst; sgst = bd.sgst; noteVal = t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; noteVal = bd.netTaxable
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        noteVal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += noteVal
                rows.add(listOf(seg, gstin.ifBlank { "URD" }, t.partyName, t.no.ifBlank { "-" }, t.date, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(noteVal)))
            }
            val fn = buildString {
                append("GSTR-1 Credit Notes (CDNR for valid 15-char GSTIN; CDNUR for unregistered; [PGSTIN] snapshot preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs note(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized note(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount note(s) had invalid GSTIN (classified as CDNUR).")
            }
            base(
                kpis = listOf(
                    ReportKpi("Credit Notes", "${rows.size}", "#1565C0"),
                    ReportKpi("Taxable Return", rs(totTxbl), "#EA580C"),
                    ReportKpi("GST Reversal", rs(totIgst + totCgst + totSgst), "#E53935")
                ),
                headers = listOf("Type", "GSTIN", "Party", "Note No", "Date", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("TOTAL", "", "${rows.size}", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(0.7f, 1.35f, 1.4f, 0.7f, 0.9f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(5, 6, 7, 8, 9),
                footnote = fn
            )
        }

        "gstr_1" -> {
            val sales = rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
            var totTaxable = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            sales.forEach { t ->
                val gstin = partyGstinOf(t)
                val validGstin = AccountingEngine.isValidGstin(gstin)
                if (gstin.isNotBlank() && !validGstin) invalidGstinCount += 1
                val seg = if (validGstin) "B2B" else "B2C"
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double; val invTotal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = sign * bd.netTaxable
                    igst = sign * bd.igst
                    cgst = sign * bd.cgst
                    sgst = sign * bd.sgst
                    invTotal = sign * t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = sign * bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; invTotal = txbl
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(sign * ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(sign * ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        invTotal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTaxable += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += invTotal
                rows.add(listOf(seg, gstin.ifBlank { "URD" }, t.partyName, t.no.ifBlank { "-" }, t.date, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(invTotal)))
            }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                append("Reconciles with GSTR-3B & GSTR-9 (valid 15-char GSTIN; deleted-party [PGSTIN] snapshot preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized doc(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount doc(s) had invalid GSTIN (grouped as B2C).")
            }
            base(
                kpis = listOf(ReportKpi("Taxable Out", rs(totTaxable), "#1565C0"), ReportKpi("Output GST", rs(totTax), "#E53935"), ReportKpi("Invoice Value", rs(totVal), "#0F172A")),
                headers = listOf("Cat", "GSTIN", "Party", "Inv No", "Date", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("Tot", "", "${rows.size}", "", "", r2(totTaxable), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(0.55f, 1.35f, 1.4f, 0.7f, 0.9f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(5, 6, 7, 8, 9),
                footnote = fn
            )
        }

        "gstr_2" -> {
            val purch = rangedTxns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
            var totTaxable = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            purch.forEach { t ->
                val gstin = partyGstinOf(t)
                if (gstin.isNotBlank() && !AccountingEngine.isValidGstin(gstin)) invalidGstinCount += 1
                val sign = if (t.type == "Purchase Return") -1.0 else 1.0
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double; val invVal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = sign * bd.netTaxable
                    igst = sign * bd.igst
                    cgst = sign * bd.cgst
                    sgst = sign * bd.sgst
                    invVal = sign * t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = sign * bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; invVal = txbl
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(sign * ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(sign * ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        invVal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTaxable += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += invVal
                rows.add(listOf(gstin.ifBlank { "URD" }, t.partyName, t.no.ifBlank { "-" }, t.date, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(invVal)))
            }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                append("Reconciles with GSTR-3B ITC & GSTR-9 (deleted-party [PGSTIN] snapshot preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized doc(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount bill(s) had invalid/incomplete supplier GSTIN.")
            }
            base(
                kpis = listOf(ReportKpi("Taxable In", rs(totTaxable), "#1565C0"), ReportKpi("Input ITC", rs(totTax), "#15803D"), ReportKpi("Bill Value", rs(totVal), "#0F172A")),
                headers = listOf("GSTIN", "Supplier", "Bill No", "Date", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", "", r2(totTaxable), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(1.35f, 1.5f, 0.7f, 0.9f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(4, 5, 6, 7, 8),
                footnote = fn
            )
        }

        "gstr_3b", "gst_report" -> {
            val outTxns = rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
            val inTxns = rangedTxns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
            var billTaxDocs = 0; var emptyLineDocs = 0
            fun sumGst(list: List<TxnEntity>, negType: String): Triple<Double, Double, Double> {
                var txbl = 0.0; var igst = 0.0; var cs = 0.0
                list.forEach { t ->
                    val s = if (t.type == negType) -1.0 else 1.0
                    val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl += s * bd.netTaxable
                    val tax = s * bd.netTax
                    if (t.isInterState) igst += tax else cs += tax
                }
                return Triple(txbl, igst, cs)
            }
            val (outTxbl, outIgst, outCs) = sumGst(outTxns, "Sale Return")
            val (inTxbl, inIgst, inCs) = sumGst(inTxns, "Purchase Return")
            val (outCgst, outSgst) = AccountingEngine.splitCgstSgst(outCs)
            val (inCgst, inSgst) = AccountingEngine.splitCgstSgst(inCs)
            val netIgst = AccountingEngine.round2(outIgst - inIgst)
            val netCgst = AccountingEngine.round2(outCgst - inCgst)
            val netSgst = AccountingEngine.round2(outSgst - inSgst)
            val outTot = AccountingEngine.round2(outIgst + outCgst + outSgst)
            val inTot = AccountingEngine.round2(inIgst + inCgst + inSgst)
            val net = AccountingEngine.round2(outTot - inTot)
            var exemptOut = 0.0
            outTxns.forEach { t ->
                val s = if (t.type == "Sale Return") -1.0 else 1.0
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                if (rawLines.isEmpty()) {
                    emptyLineDocs += 1
                    exemptOut += s * bd.netTaxable
                } else {
                    rawLines.filter { it.gst <= 0.001 }.forEach { l ->
                        exemptOut += s * l.taxable * bd.discFactor
                    }
                }
            }
            val taxableOutOnly = outTxbl - exemptOut
            val rows = listOf(
                listOf("3.1(a) Outward Taxable Supplies", r2(taxableOutOnly), r2(outIgst), r2(outCgst), r2(outSgst), r2(outTot)),
                listOf("3.1(c) Nil-Rated / Exempt Outward", r2(exemptOut), "0.00", "0.00", "0.00", "0.00"),
                listOf("4(A) Eligible ITC (Purchases)", r2(inTxbl), r2(inIgst), r2(inCgst), r2(inSgst), r2(inTot)),
                listOf(if (net >= 0) "6.1 Net Tax Payable" else "Net ITC Carried Forward", "-", r2(netIgst), r2(netCgst), r2(netSgst), r2(net))
            )
            val fn = buildString {
                append("CGST/SGST split uses exact paise remainder rounding matching GSTR-1/GSTR-2.")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" $emptyLineDocs unitemized sale/return doc(s) placed in 3.1(c) Nil-Rated.")
            }
            base(
                kpis = listOf(ReportKpi("Output GST", rs(outTot), "#E53935"), ReportKpi("Input ITC", rs(inTot), "#15803D"), ReportKpi(if (net >= 0) "Net Payable" else "Net ITC", rs(abs(net)), "#1565C0")),
                headers = listOf("Section / Particulars", "Taxable", "IGST", "CGST", "SGST", "Total Tax"),
                rows = rows,
                totals = listOf("Summary", r2(outTxbl - inTxbl), r2(netIgst), r2(netCgst), r2(netSgst), r2(net)),
                weights = listOf(2.2f, 1.0f, 0.9f, 0.9f, 0.9f, 1.0f),
                numCols = setOf(1, 2, 3, 4, 5),
                footnote = fn
            )
        }

        "gst_txn_report" -> {
            val list = rangedTxns.filter {
                it.type in listOf("Sale", "Purchase", "Sale Return", "Purchase Return") &&
                    (filter.txnTypeFilter == "All" || it.type == filter.txnTypeFilter)
            }
            val rows = mutableListOf<List<String>>()
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0
            var billTaxDocs = 0; var emptyLineDocs = 0
            list.forEach { t ->
                val rawLines = safeParseLines(t.itemsJson)
                val sign = if (t.type == "Sale Return" || t.type == "Purchase Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = sign * bd.netTaxable
                    igst = sign * bd.igst
                    cgst = sign * bd.cgst
                    sgst = sign * bd.sgst
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = sign * bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(sign * ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(sign * ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                    }
                }
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst
                rows.add(listOf(t.date, t.type, t.no.ifBlank { "-" }, t.partyName, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(txbl + igst + cgst + sgst)))
            }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                if (billTaxDocs > 0) append("Includes extra bill-level tax on $billTaxDocs doc(s). ")
                if (emptyLineDocs > 0) append("Includes $emptyLineDocs unitemized doc(s).")
            }.trim()
            base(
                kpis = listOf(ReportKpi("Vouchers", "${rows.size}", "#1565C0"), ReportKpi("Taxable", rs(totTxbl), "#0F172A"), ReportKpi("Total Tax", rs(totTax), "#EA580C")),
                headers = listOf("Date", "Type", "No", "Party", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totTxbl + totTax)),
                weights = listOf(0.95f, 0.95f, 0.7f, 1.5f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(4, 5, 6, 7, 8),
                footnote = fn
            )
        }

        "gstr_9" -> {
            val sales = rangedTxns.filter { it.type == "Sale" }
            val sRet = rangedTxns.filter { it.type == "Sale Return" }
            val purch = rangedTxns.filter { it.type == "Purchase" }
            val pRet = rangedTxns.filter { it.type == "Purchase Return" }
            val sBd = sales.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val srBd = sRet.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val pBd = purch.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val prBd = pRet.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val rows = listOf(
                listOf("Pt. II (4)", "Outward Taxable Sales", "${sales.size}", r2(sBd.sumOf { it.netTaxable }), r2(sBd.sumOf { it.netTax })),
                listOf("Pt. II (4I)", "Less: Credit Notes (Sale Ret)", "${sRet.size}", r2(-srBd.sumOf { it.netTaxable }), r2(-srBd.sumOf { it.netTax })),
                listOf("Pt. III (6)", "Inward Supplies (Purchases)", "${purch.size}", r2(pBd.sumOf { it.netTaxable }), r2(pBd.sumOf { it.netTax })),
                listOf("Pt. III (7)", "Less: Debit Notes (Purch Ret)", "${pRet.size}", r2(-prBd.sumOf { it.netTaxable }), r2(-prBd.sumOf { it.netTax }))
            )
            val netOutTxbl = sBd.sumOf { it.netTaxable } - srBd.sumOf { it.netTaxable }
            val netOut = sBd.sumOf { it.netTax } - srBd.sumOf { it.netTax }
            val netIn = pBd.sumOf { it.netTax } - prBd.sumOf { it.netTax }
            val outIgst = sBd.sumOf { it.igst } - srBd.sumOf { it.igst }
            val outCs = (sBd.sumOf { it.cgst + it.sgst } - srBd.sumOf { it.cgst + it.sgst })
            val inIgst = pBd.sumOf { it.igst } - prBd.sumOf { it.igst }
            val inCs = (pBd.sumOf { it.cgst + it.sgst } - prBd.sumOf { it.cgst + it.sgst })
            val (nCgst, nSgst) = AccountingEngine.splitCgstSgst(outCs - inCs)
            val billTaxDocs = (sBd + srBd + pBd + prBd).count { it.billTaxExtra > 0.005 }
            val emptyDocs = (sales + sRet + purch + pRet).count { safeParseLines(it.itemsJson).isEmpty() }
            val totalDocs = sales.size + sRet.size + purch.size + pRet.size
            val fn = buildString {
                append("Select 'This FY' or 'Last FY' for full annual summary. ")
                append("Net IGST: ₹%.2f | CGST: ₹%.2f | SGST: ₹%.2f.".format(Locale.US, outIgst - inIgst, nCgst, nSgst))
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyDocs > 0) append(" Includes $emptyDocs unitemized doc(s).")
            }
            base(
                kpis = listOf(ReportKpi("Net Out GST", rs(netOut), "#E53935"), ReportKpi("Net ITC", rs(netIn), "#15803D"), ReportKpi("Net Liability", rs(netOut - netIn), "#1565C0")),
                headers = listOf("Table", "Particulars", "Docs", "Taxable Value", "Total Tax"),
                rows = rows,
                totals = listOf("Summary", "Annual Net GST", "$totalDocs", r2(netOutTxbl), r2(netOut - netIn)),
                weights = listOf(0.9f, 2.3f, 0.7f, 1.2f, 1.1f),
                numCols = setOf(2, 3, 4),
                footnote = fn
            )
        }

        "sale_summary_hsn", "sac_report" -> {
            val isSac = def.id == "sac_report"
            data class HsnKey(val code: String, val gst: Double, val unit: String)
            data class HsnAcc(var qty: Double = 0.0, var freeQty: Double = 0.0, var txbl: Double = 0.0, var igst: Double = 0.0, var cs: Double = 0.0)
            val map = linkedMapOf<HsnKey, HsnAcc>()
            var extraBillTaxDocs = 0
            var emptyLineDocs = 0
            rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }.forEach { t ->
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val rawLines = safeParseLines(t.itemsJson)
                if (rawLines.isEmpty()) {
                    if (!isSac && (filter.gstSlabFilter == "All" || gstSlabMatches(0.0, filter.gstSlabFilter))) {
                        emptyLineDocs += 1
                        val acc = map.getOrPut(HsnKey("UNITEMIZED", 0.0, "-")) { HsnAcc() }
                        acc.txbl += sign * bd.netTaxable
                    }
                    return@forEach
                }
                rawLines.forEach { l ->
                    if (!gstSlabMatches(l.gst, filter.gstSlabFilter)) return@forEach
                    val itm = itemById[l.itemId]
                    val hsnVal = l.hsn.ifBlank { itm?.hsn ?: "" }.trim()
                    val isService = (itm?.type?.equals("Service", true) == true) || hsnVal.startsWith("99")
                    if (isSac && !isService) return@forEach
                    val unitClean = l.unit.trim().ifBlank { itm?.unit?.trim().orEmpty() }.ifBlank { "Pcs" }
                    val key = HsnKey(hsnVal.ifBlank { if (isSac) "99" else "NA" }, l.gst, unitClean)
                    val acc = map.getOrPut(key) { HsnAcc() }
                    val fq = l.freeQty.coerceAtLeast(0.0)
                    acc.qty += sign * (l.qty + fq)
                    acc.freeQty += sign * fq
                    acc.txbl += sign * l.taxable * bd.discFactor
                    if (t.isInterState) acc.igst += sign * l.tax * bd.discFactor else acc.cs += sign * l.tax * bd.discFactor
                }
                if (!isSac && filter.gstSlabFilter == "All" && bd.billTaxExtra > 0.005) {
                    extraBillTaxDocs += 1
                    val acc = map.getOrPut(HsnKey("BILL-TAX", 0.0, "-")) { HsnAcc() }
                    if (t.isInterState) acc.igst += sign * bd.billTaxExtra else acc.cs += sign * bd.billTaxExtra
                }
            }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totFree = 0.0
            val rows = map.entries
                .sortedWith(compareBy<Map.Entry<HsnKey, HsnAcc>> { it.key.code }.thenBy { it.key.gst }.thenBy { it.key.unit.lowercase(Locale.US) })
                .map { (k, a) ->
                    val (c, s) = AccountingEngine.splitCgstSgst(a.cs)
                    val ig = AccountingEngine.round2(a.igst)
                    val tx = AccountingEngine.round2(a.txbl)
                    totTxbl += tx; totIgst += ig; totCgst += c; totSgst += s; totFree += a.freeQty
                    val qtyDisp = if (k.unit == "-") "-" else "${fmtHsnQty(a.qty)} ${k.unit}"
                    listOf(k.code, AccountingEngine.formatGstPct(k.gst), qtyDisp, r2(tx), r2(ig), r2(c), r2(s), r2(ig + c + s))
                }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                if (isSac) append("Lists items marked as Service or having SAC codes starting with 99. ")
                append("Grouped by (${if (isSac) "SAC" else "HSN"}, GST%, Unit) with exact CGST/SGST rounding.")
                if (abs(totFree) > 0.001) append(" Qty includes net free goods (${fmtHsnQty(totFree)} billing units).")
                if (extraBillTaxDocs > 0) append(" BILL-TAX row reconciles extra bill-level tax from $extraBillTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" UNITEMIZED row includes $emptyLineDocs bill(s) without line items.")
            }
            base(
                kpis = listOf(ReportKpi(if (isSac) "SAC Codes" else "HSN Groups", "${rows.size}", "#1565C0"), ReportKpi("Taxable", rs(totTxbl), "#0F172A"), ReportKpi("Total Tax", rs(totTax), "#EA580C")),
                headers = listOf(if (isSac) "SAC" else "HSN", "GST%", "Qty", "Taxable", "IGST", "CGST", "SGST", "Total Tax"),
                rows = rows,
                totals = listOf("Total", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totTax)),
                weights = listOf(1.1f, 0.7f, 0.95f, 1.0f, 0.85f, 0.85f, 0.85f, 0.95f),
                numCols = setOf(3, 4, 5, 6, 7),
                footnote = fn
            )
        }

        else -> null
    }
}

private fun ReportBuildContext.buildItemStockReports(): ReportDataset? {
    return when (def.id) {
        // ---------- 4. ITEM / STOCK REPORTS ----------
        "stock_summary" -> {
            val totQty = items.sumOf { it.stock }
            val totVal = items.sumOf { it.stock * itemCostRate(it) }
            data class GdnStockAcc(var itemIds: MutableSet<Long> = mutableSetOf(), var qty: Double = 0.0, var value: Double = 0.0)
            val gdnBuckets = linkedMapOf<String, GdnStockAcc>()
            val gdnCanonical = godowns.associate { it.name.trim().lowercase(Locale.US) to it.name.trim() }
            var hasAnyGodownData = godowns.isNotEmpty()
            items.forEach { itm ->
                val c = itemCostRate(itm)
                val gMap = AccountingEngine.parseGodownMap(itm.godownStocksJson)
                if (gMap.isNotEmpty()) {
                    hasAnyGodownData = true
                    var mappedSum = 0.0
                    gMap.forEach { (rawName, q) ->
                        if (abs(q) > 0.0001) {
                            val key = gdnCanonical[rawName.trim().lowercase(Locale.US)] ?: rawName.trim()
                            val acc = gdnBuckets.getOrPut(key) { GdnStockAcc() }
                            acc.itemIds.add(itm.id)
                            acc.qty += q
                            acc.value += q * c
                            mappedSum += q
                        }
                    }
                    val rem = AccountingEngine.round2(itm.stock - mappedSum)
                    if (abs(rem) > 0.01) {
                        val acc = gdnBuckets.getOrPut("Unassigned") { GdnStockAcc() }
                        acc.itemIds.add(itm.id)
                        acc.qty += rem
                        acc.value += rem * c
                    }
                } else if (abs(itm.stock) > 0.0001 && hasAnyGodownData) {
                    val acc = gdnBuckets.getOrPut("Unassigned") { GdnStockAcc() }
                    acc.itemIds.add(itm.id)
                    acc.qty += itm.stock
                    acc.value += itm.stock * c
                }
            }
            val dsStock = base(
                kpis = listOf(ReportKpi("Total Items", "${items.size}", "#1565C0"), ReportKpi("Total Qty", r0(totQty), "#0F172A"), ReportKpi("Stock Value", rs(totVal), "#15803D")),
                headers = listOf("Item Name", "HSN", "Stock", "Unit", "Cost/Unit", "Sale Rate", "Stock Value"),
                rows = items.sortedBy { it.name.lowercase(Locale.US) }.map { itm ->
                    val c = itemCostRate(itm)
                    listOf(itm.name, itm.hsn.ifBlank { "-" }, r2(itm.stock), itm.unit, r2(c), r2(itm.saleRate), r2(itm.stock * c))
                },
                totals = listOf("Total", "${items.size}", r2(totQty), "", "", "", r2(totVal)),
                weights = listOf(2.1f, 0.9f, 0.85f, 0.7f, 0.9f, 0.9f, 1.15f),
                numCols = setOf(2, 4, 5, 6)
            )
            if (hasAnyGodownData && gdnBuckets.isNotEmpty()) {
                dsStock.copy(
                    summaryTitle = "Godown-Wise Stock Summary",
                    summaryHeaders = listOf("Godown / Store", "Items", "Total Qty", "Stock Value (₹)"),
                    summaryRows = gdnBuckets.entries.map { (gName, acc) ->
                        listOf(gName, "${acc.itemIds.size}", r2(acc.qty), r2(acc.value))
                    },
                    summaryTotalsRow = listOf("TOTAL", "${items.size}", r2(totQty), r2(totVal)),
                    summaryNumericCols = setOf(1, 2, 3)
                )
            } else dsStock
        }

        "item_by_party" -> {
            val map = linkedMapOf<Pair<String, String>, Triple<Double, Double, Double>>() // (Item, Party) -> (SaleQty, PurchQty, Amt)
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val k = l.name to t.partyName
                    val c = map[k] ?: Triple(0.0, 0.0, 0.0)
                    if (t.type == "Sale") map[k] = Triple(c.first + l.qty, c.second, c.third + l.total)
                    else map[k] = Triple(c.first, c.second + l.qty, c.third + l.total)
                }
            }
            val rows = map.entries.map { (k, v) -> listOf(k.first, k.second, r0(v.first), r0(v.second), r2(v.third)) }
            base(
                kpis = listOf(ReportKpi("Entries", "${rows.size}", "#1565C0"), ReportKpi("Sale Qty", r0(map.values.sumOf { it.first }), "#15803D"), ReportKpi("Amount", rs(map.values.sumOf { it.third }), "#0F172A")),
                headers = listOf("Item", "Party", "Sale Qty", "Purch Qty", "Value"),
                rows = rows,
                totals = listOf("Total", "", r0(map.values.sumOf { it.first }), r0(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(1.8f, 1.6f, 0.8f, 0.8f, 1.1f),
                numCols = setOf(2, 3, 4)
            )
        }

        "item_performance" -> {
            val asOn = filter.toDate.ifBlank { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
            val perfRows = AccountingEngine.computeItemPerformance(items, txns, filter.fromDate, filter.toDate, asOn, includeZeroSale = true)
            val soldRows = perfRows.filter { it.invoiceCount > 0 || abs(it.soldQty) > 0.0001 }
            val bestItem = soldRows.firstOrNull()
            val totSale = soldRows.sumOf { it.netSaleTaxable }
            val totProf = soldRows.sumOf { it.estProfit }
            val deadCnt = perfRows.count { it.badge == "Dead Stock" }
            val rows = perfRows.mapIndexed { idx, r ->
                listOf(
                    "${idx + 1}",
                    r.itemName,
                    r.badge,
                    "${r.performanceScore}",
                    r2(r.soldQty),
                    r2(r.netSaleTaxable),
                    r2(r.estProfit),
                    "${"%.1f".format(Locale.US, r.marginPct)}%",
                    "${r.uniqueBuyerCount}",
                    "${"%.1f".format(Locale.US, r.returnRatePct)}%",
                    r2(r.currentStock),
                    r.topVariantName.ifBlank { "-" }
                )
            }
            base(
                kpis = listOf(
                    ReportKpi("Best Item", bestItem?.itemName?.take(18) ?: "-", "#15803D"),
                    ReportKpi("Net Sale", rs(totSale), "#1565C0"),
                    ReportKpi("Est. Profit", rs(totProf), if (totProf >= 0) "#15803D" else "#E53935"),
                    ReportKpi("Dead Stock", "$deadCnt", if (deadCnt > 0) "#E53935" else "#64748B")
                ),
                headers = listOf("#", "Item", "Status", "Score", "Qty", "Net Sale", "Est. Profit", "Margin", "Buyers", "Ret %", "Stock", "Top Size"),
                rows = rows,
                totals = listOf("", "Total (${soldRows.size} sold)", "", "", r2(soldRows.sumOf { it.soldQty }), r2(totSale), r2(totProf), if (totSale > 0.01) "${"%.1f".format(Locale.US, totProf / totSale * 100.0)}%" else "0%", "", "", "", ""),
                weights = listOf(0.4f, 1.85f, 0.95f, 0.55f, 0.7f, 0.95f, 0.95f, 0.65f, 0.6f, 0.6f, 0.75f, 0.85f),
                numCols = setOf(0, 3, 4, 5, 6, 8, 10),
                footnote = if (soldRows.any { it.hasMissingCost }) "Note: Kuch items ka Purchase Cost ₹0 hone se Margin % approximate hai." else "Score / 100: Sale 35%, Profit 30%, Demand & Buyers 20%, Low-Return Health 15%."
            )
        }

        "item_wise_pl" -> {
            data class Acc(var qty: Double = 0.0, var sale: Double = 0.0, var cost: Double = 0.0)
            val map = linkedMapOf<String, Acc>()
            rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }.forEach { t ->
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                safeParseLines(t.itemsJson).forEach { l ->
                    val acc = map.getOrPut(l.name) { Acc() }
                    val qBase = if (l.baseQty > 0) l.baseQty else l.qty
                    val uF = if (l.qty > 0.0) qBase / l.qty else 1.0
                    acc.qty += sign * l.qty
                    acc.sale += sign * (l.taxable * bd.discFactor)
                    acc.cost += sign * (itemById[l.itemId]?.purchRate ?: 0.0) * (qBase + l.freeQty.coerceAtLeast(0.0) * uF)
                }
            }
            val rows = map.entries.sortedByDescending { it.value.sale - it.value.cost }.map { (nm, a) ->
                val p = a.sale - a.cost
                val m = if (a.sale > 0) p / a.sale * 100.0 else 0.0
                listOf(nm, r0(a.qty), r2(a.sale), r2(a.cost), r2(p), "%.1f%%".format(m))
            }
            val totS = map.values.sumOf { it.sale }
            val totC = map.values.sumOf { it.cost }
            base(
                kpis = listOf(ReportKpi("Taxable Sale", rs(totS), "#1565C0"), ReportKpi("Est. Profit", rs(totS - totC), if (totS >= totC) "#15803D" else "#E53935"), ReportKpi("Items Sold", "${rows.size}", "#0F172A")),
                headers = listOf("Item", "Sold Qty", "Taxable Sale", "Est. Cost", "Profit", "Margin"),
                rows = rows,
                totals = listOf("Total", r0(map.values.sumOf { it.qty }), r2(totS), r2(totC), r2(totS - totC), if (totS > 0) "%.1f%%".format((totS - totC) / totS * 100.0) else "0%"),
                weights = listOf(2.0f, 0.8f, 1.0f, 1.0f, 1.0f, 0.8f),
                numCols = setOf(1, 2, 3, 4)
            )
        }

        "low_stock_summary" -> {
            val low = items.filter { it.stock <= 0.0 || (it.minStock > 0.0 && it.stock <= it.minStock) }
            base(
                kpis = listOf(ReportKpi("Low Stock Items", "${low.size}", "#E53935"), ReportKpi("Out of Stock", "${low.count { it.stock <= 0.0 }}", "#E53935"), ReportKpi("Est. Reorder Cost", rs(low.sumOf { (it.minStock - it.stock).coerceAtLeast(0.0) * itemCostRate(it) }), "#EA580C")),
                headers = listOf("Item Name", "Stock", "Min Level", "Shortfall", "Unit", "Est. Cost"),
                rows = low.map { itm ->
                    val short = (itm.minStock - itm.stock).coerceAtLeast(0.0)
                    listOf(itm.name, r2(itm.stock), r2(itm.minStock), r2(short), itm.unit, r2(short * itemCostRate(itm)))
                },
                totals = listOf("Total (${low.size})", "", "", "", "", r2(low.sumOf { (it.minStock - it.stock).coerceAtLeast(0.0) * itemCostRate(it) })),
                weights = listOf(2.2f, 0.85f, 0.85f, 0.85f, 0.7f, 1.05f),
                numCols = setOf(1, 2, 3, 5)
            )
        }

        "item_detail" -> {
            val rows = items.sortedBy { it.name.lowercase() }.map { itm ->
                val sz = parseVariants(itm.variantsJson).joinToString(",") { it.name }.ifBlank { "-" }
                listOf(itm.name, itm.hsn.ifBlank { "-" }, AccountingEngine.formatGstPct(itm.gst), itm.unit, r2(itm.saleRate), r2(itm.wholeRate), r2(itm.purchRate), r2(itm.stock), sz)
            }
            base(
                kpis = listOf(ReportKpi("Total Items", "${items.size}", "#1565C0"), ReportKpi("With Sizes", "${items.count { parseVariants(it.variantsJson).isNotEmpty() }}", "#0F172A"), ReportKpi("Stock Value", rs(items.sumOf { it.stock * itemCostRate(it) }), "#15803D")),
                headers = listOf("Item", "HSN", "GST", "Unit", "Sale", "Whole", "Cost", "Stock", "Sizes"),
                rows = rows,
                weights = listOf(1.9f, 0.8f, 0.55f, 0.6f, 0.75f, 0.75f, 0.75f, 0.75f, 1.1f),
                numCols = setOf(4, 5, 6, 7)
            )
        }

        "stock_detail" -> {
            val map = linkedMapOf<Long, Pair<Double, Double>>() // itemId -> (InQty, OutQty)
            rangedTxns.forEach { t ->
                if (t.type == "Stock Adjust") {
                    AccountingEngine.parseStockAdjLink(t.note)?.let { adj ->
                        val c = map[adj.itemId] ?: (0.0 to 0.0)
                        if (adj.signedDelta >= 0) map[adj.itemId] = (c.first + adj.signedDelta) to c.second
                        else map[adj.itemId] = c.first to (c.second + abs(adj.signedDelta))
                    }
                } else {
                    safeParseLines(t.itemsJson).forEach { l ->
                        if (l.itemId == 0L) return@forEach
                        val c = map[l.itemId] ?: (0.0 to 0.0)
                        val qBase = if (l.baseQty > 0) l.baseQty else l.qty
                        val uF = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val q = qBase + l.freeQty.coerceAtLeast(0.0) * uF
                        when (t.type) {
                            "Purchase", "Sale Return" -> map[l.itemId] = (c.first + q) to c.second
                            "Sale", "Delivery Challan", "Purchase Return" -> map[l.itemId] = c.first to (c.second + q)
                        }
                    }
                }
            }
            rangedProds.forEach { p ->
                val c = map[p.fgId] ?: (0.0 to 0.0)
                map[p.fgId] = (c.first + p.qtyProduced) to c.second
                AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg }.forEach { rm ->
                    val cr = map[rm.itemId] ?: (0.0 to 0.0)
                    map[rm.itemId] = cr.first to (cr.second + rm.qty)
                }
            }
            // Reverse movements strictly AFTER toDate for exact period-end Closing Stock
            val laterTxns = if (filter.toDate.isNotBlank()) txns.filter { it.date > filter.toDate } else emptyList()
            val laterProds = if (filter.toDate.isNotBlank()) productions.filter { it.date > filter.toDate } else emptyList()
            val rows = items.sortedBy { it.name.lowercase() }.map { itm ->
                val laterNetTx = laterTxns.sumOf { AccountingEngine.signedStockMovement(it, itm.id) }
                val laterNetPr = laterProds.sumOf { p ->
                    var d = 0.0
                    if (p.fgId == itm.id) d += p.qtyProduced
                    AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == itm.id }.forEach { u -> d -= u.qty }
                    d
                }
                val closingAsOn = itm.stock - laterNetTx - laterNetPr
                val (inQ, outQ) = map[itm.id] ?: (0.0 to 0.0)
                val opAsOn = closingAsOn - inQ + outQ
                listOf(itm.name, itm.unit, r2(opAsOn), r2(inQ), r2(outQ), r2(closingAsOn))
            }
            val totIn = map.values.sumOf { it.first }
            val totOut = map.values.sumOf { it.second }
            val totCl = rows.sumOf { AccountingEngine.parseFiniteDoubleOrNull(it[5]) ?: 0.0 }
            val freeRows = mutableListOf<List<String>>()
            var totFreeQty = 0.0
            rangedTxns.filter { it.type in setOf("Sale", "Purchase", "Sale Return", "Purchase Return", "Delivery Challan") }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    if (l.freeQty > 0.0) {
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        val uF = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val freeBase = l.freeQty.coerceAtLeast(0.0) * uF
                        val baseUnit = itemById[l.itemId]?.unit?.ifBlank { l.unit } ?: l.unit
                        totFreeQty += freeBase
                        val fVarBase = l.freeVariantName?.trim().orEmpty().ifBlank { "-" }
                        val varDisplay = if (abs(uF - 1.0) > 0.001) {
                            "$fVarBase (${r2(l.freeQty)} ${l.unit})"
                        } else {
                            "$fVarBase ($baseUnit)"
                        }
                        freeRows.add(listOf(t.date, "${t.type} #${t.no.ifBlank { "-" }}", l.name, r2(freeBase), varDisplay))
                    }
                }
            }
            val dsDetail = base(
                kpis = listOf(ReportKpi("Total In", r0(totIn), "#15803D"), ReportKpi("Total Out", r0(totOut), "#E53935"), ReportKpi("Closing Qty", r0(totCl), "#1565C0")),
                headers = listOf("Item Name", "Unit", "Opening", "In Qty", "Out Qty", "Closing Qty"),
                rows = rows,
                totals = listOf("Total", "", "", r2(totIn), r2(totOut), r2(totCl)),
                weights = listOf(2.2f, 0.7f, 0.9f, 0.9f, 0.9f, 1.0f),
                numCols = setOf(2, 3, 4, 5),
                footnote = if (freeRows.isNotEmpty()) "Free Qty (including variant sizes) is included in In/Out Qty." else ""
            )
            if (freeRows.isNotEmpty()) {
                dsDetail.copy(
                    summaryTitle = "Free Goods / Variant Breakdown (${freeRows.size})",
                    summaryHeaders = listOf("Date", "Voucher", "Item", "Free Qty", "Free Size/Variant"),
                    summaryRows = freeRows,
                    summaryTotalsRow = listOf("TOTAL", "${freeRows.size} lines", "", r2(totFreeQty), ""),
                    summaryNumericCols = setOf(3)
                )
            } else dsDetail
        }

        "sale_purch_by_cat" -> {
            val map = linkedMapOf<String, Pair<Double, Double>>() // Cat -> (Sale, Purch)
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val cat = itemCategoryOf(itemById[l.itemId])
                    val c = map[cat] ?: (0.0 to 0.0)
                    if (t.type == "Sale") map[cat] = (c.first + l.total) to c.second
                    else map[cat] = c.first to (c.second + l.total)
                }
            }
            val rows = map.entries.sortedByDescending { it.value.first }.map { (cat, v) ->
                listOf(cat, r2(v.first), r2(v.second), r2(v.first - v.second))
            }
            base(
                kpis = listOf(ReportKpi("Groups", "${rows.size}", "#1565C0"), ReportKpi("Total Sale", rs(map.values.sumOf { it.first }), "#15803D"), ReportKpi("Total Purch", rs(map.values.sumOf { it.second }), "#EA580C")),
                headers = listOf("Category / HSN Group", "Sale Value", "Purchase Value", "Difference"),
                rows = rows,
                totals = listOf("Total", r2(map.values.sumOf { it.first }), r2(map.values.sumOf { it.second }), r2(map.values.sumOf { it.first - it.second })),
                weights = listOf(2.0f, 1.1f, 1.1f, 1.1f),
                numCols = setOf(1, 2, 3),
                footnote = "Grouped automatically by Service type / 4-digit HSN prefix / unit."
            )
        }

        "stock_by_cat" -> {
            val map = linkedMapOf<String, Triple<Int, Double, Double>>() // Cat -> (count, qty, value)
            items.forEach { itm ->
                val cat = itemCategoryOf(itm)
                val c = map[cat] ?: Triple(0, 0.0, 0.0)
                map[cat] = Triple(c.first + 1, c.second + itm.stock, c.third + itm.stock * itemCostRate(itm))
            }
            base(
                kpis = listOf(ReportKpi("Categories", "${map.size}", "#1565C0"), ReportKpi("Total Qty", r0(map.values.sumOf { it.second }), "#0F172A"), ReportKpi("Stock Value", rs(map.values.sumOf { it.third }), "#15803D")),
                headers = listOf("Category / HSN Group", "Items", "Total Qty", "Stock Value"),
                rows = map.entries.sortedByDescending { it.value.third }.map { (k, v) -> listOf(k, "${v.first}", r2(v.second), r2(v.third)) },
                totals = listOf("Total", "${items.size}", r2(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(2.1f, 0.8f, 1.0f, 1.2f),
                numCols = setOf(1, 2, 3),
                footnote = "Grouped automatically by Service type / 4-digit HSN prefix / unit."
            )
        }

        "item_batch" -> {
            val rows = mutableListOf<List<String>>()
            var totQty = 0.0
            rangedTxns.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    if (!l.batchNo.isNullOrBlank() || !l.mfgDate.isNullOrBlank()) {
                        totQty += l.qty
                        rows.add(listOf(t.date, "${t.type} #${t.no}", l.name, l.batchNo.ifBlank { "-" }, l.mfgDate.ifBlank { "-" }, "${r0(l.qty)} ${l.unit}", r2(l.total)))
                    }
                }
            }
            base(
                kpis = listOf(ReportKpi("Batch Entries", "${rows.size}", "#1565C0"), ReportKpi("Total Qty", r0(totQty), "#15803D")),
                headers = listOf("Date", "Voucher", "Item", "Batch No", "Mfg Date", "Qty", "Value"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", "", "", r0(totQty), r2(rows.sumOf { AccountingEngine.parseFiniteDoubleOrNull(it[6]) ?: 0.0 })),
                weights = listOf(0.95f, 1.0f, 1.6f, 1.0f, 0.95f, 0.8f, 0.95f),
                numCols = setOf(6),
                footnote = "Shows all billed items that include Batch No. or Mfg. Date details."
            )
        }

        "item_serial" -> {
            val rows = mutableListOf<List<String>>()
            rangedTxns.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val hit = listOf(l.description, l.batchNo).firstOrNull { s ->
                        s.contains("S/N", true) || s.contains("Serial", true) || s.contains("IMEI", true)
                    }
                    if (hit != null) {
                        rows.add(listOf(t.date, "${t.type} #${t.no}", l.name, hit.take(28), r2(l.total)))
                    }
                }
            }
            base(
                kpis = listOf(ReportKpi("Serial Entries", "${rows.size}", "#1565C0")),
                headers = listOf("Date", "Voucher", "Item", "Serial / IMEI Ref", "Amount"),
                rows = rows,
                weights = listOf(1.0f, 1.1f, 1.7f, 1.8f, 1.0f),
                numCols = setOf(4),
                footnote = "Dedicated serial columns are not stored yet; entries containing 'Serial', 'S/N', or 'IMEI' in Batch/Description appear here."
            )
        }

        "item_wise_discount" -> {
            data class DiscAcc(var qty: Double = 0.0, var gross: Double = 0.0, var disc: Double = 0.0)
            val map = linkedMapOf<String, DiscAcc>()
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    if (l.discountAmt > 0.0 || l.discountPct > 0.0) {
                        val a = map.getOrPut(l.name) { DiscAcc() }
                        a.qty += l.qty; a.gross += l.qty * l.rate; a.disc += l.discountAmt
                    }
                }
            }
            val totD = map.values.sumOf { it.disc }
            base(
                kpis = listOf(ReportKpi("Items", "${map.size}", "#1565C0"), ReportKpi("Gross Value", rs(map.values.sumOf { it.gross }), "#0F172A"), ReportKpi("Total Discount", rs(totD), "#EA580C")),
                headers = listOf("Item", "Qty", "Gross Value", "Discount (₹)", "Avg Disc %"),
                rows = map.entries.sortedByDescending { it.value.disc }.map { (nm, a) ->
                    val pct = if (a.gross > 0) a.disc / a.gross * 100.0 else 0.0
                    listOf(nm, r0(a.qty), r2(a.gross), r2(a.disc), "%.1f%%".format(pct))
                },
                totals = listOf("Total", r0(map.values.sumOf { it.qty }), r2(map.values.sumOf { it.gross }), r2(totD), ""),
                weights = listOf(2.1f, 0.8f, 1.1f, 1.1f, 0.9f),
                numCols = setOf(1, 2, 3)
            )
        }

        "manufacturing_report" -> {
            val totQty = rangedProds.sumOf { it.qtyProduced }
            val totCost = rangedProds.sumOf { it.totalCost }
            val prodGdnMap = linkedMapOf<String, Triple<Int, Double, Double>>()
            val mfgRows = rangedProds.map { p ->
                val pv = AccountingEngine.parseProdVariant(p)
                val fgLabel = if (pv.isNotBlank()) "${p.fgName} ($pv)" else p.fgName
                val pm = AccountingEngine.parseProdPayMode(p)
                val gdn = AccountingEngine.parseProdGodownName(p.note)
                val gKey = gdn.ifBlank { "Untracked" }
                val prev = prodGdnMap[gKey] ?: Triple(0, 0.0, 0.0)
                prodGdnMap[gKey] = Triple(prev.first + 1, prev.second + p.qtyProduced, prev.third + p.totalCost)
                val userTxt = AccountingEngine.stripInternalTags(p.note).trim()
                val noteParts = buildList {
                    if (gdn.isNotBlank()) add("Gdn: $gdn")
                    if (pm != "Cost Only") add("OH: $pm")
                    if (userTxt.isNotBlank()) add(userTxt)
                }
                listOf(p.date, fgLabel, r2(p.qtyProduced), r2(p.unitCost), r2(p.totalCost), noteParts.joinToString(" • ").ifBlank { "-" })
            }
            val showProdGdnSum = prodGdnMap.keys.any { it != "Untracked" }
            val dsMfg = base(
                kpis = listOf(ReportKpi("Batches", "${rangedProds.size}", "#1565C0"), ReportKpi("Produced Qty", r0(totQty), "#15803D"), ReportKpi("Total Mfg Cost", rs(totCost), "#0F172A")),
                headers = listOf("Date", "Finished Good", "Qty Produced", "Unit Cost", "Batch Cost", "Note"),
                rows = mfgRows,
                totals = listOf("Total", "${rangedProds.size} batches", r2(totQty), "", r2(totCost), ""),
                weights = listOf(1.0f, 1.9f, 0.95f, 0.95f, 1.0f, 1.15f),
                numCols = setOf(2, 3, 4)
            )
            if (showProdGdnSum) {
                dsMfg.copy(
                    summaryTitle = "Godown-Wise Production Summary",
                    summaryHeaders = listOf("Godown / Store", "Batches", "Produced Qty", "Total Cost (₹)"),
                    summaryRows = prodGdnMap.entries.map { (g, v) -> listOf(g, "${v.first}", r2(v.second), r2(v.third)) },
                    summaryTotalsRow = listOf("TOTAL", "${rangedProds.size}", r2(totQty), r2(totCost)),
                    summaryNumericCols = setOf(1, 2, 3)
                )
            } else dsMfg
        }

        "consumption_report" -> {
            val bomById = boms.associateBy { it.id }
            data class RmAcc(var qty: Double = 0.0, var cost: Double = 0.0, var unit: String = "")
            val map = linkedMapOf<String, RmAcc>()
            rangedProds.forEach { p ->
                val matsSnap = AccountingEngine.parseProdMatsSnapshot(p)
                if (matsSnap.isNotEmpty()) {
                    matsSnap.forEach { m ->
                        val a = map.getOrPut(m.name) { RmAcc(unit = m.unit) }
                        a.qty += m.qty; a.cost += m.qty * m.rate
                    }
                } else {
                    val bom = bomById[p.bomId] ?: return@forEach
                    val factor = if (bom.outQty > 0) p.qtyProduced / bom.outQty else 1.0
                    parseBomMaterials(bom.materialsJson).forEach { m ->
                        val a = map.getOrPut(m.name) { RmAcc(unit = m.unit) }
                        val used = m.qty * factor
                        a.qty += used; a.cost += used * m.rate
                    }
                }
            }
            val totCost = map.values.sumOf { it.cost }
            base(
                kpis = listOf(ReportKpi("Raw Materials", "${map.size}", "#1565C0"), ReportKpi("Batches", "${rangedProds.size}", "#0F172A"), ReportKpi("Consumed Cost", rs(totCost), "#EA580C")),
                headers = listOf("Raw Material", "Unit", "Qty Consumed", "Avg Rate", "Total Cost"),
                rows = map.entries.sortedByDescending { it.value.cost }.map { (nm, a) ->
                    val rate = if (a.qty > 0) a.cost / a.qty else 0.0
                    listOf(nm, a.unit, r2(a.qty), r2(rate), r2(a.cost))
                },
                totals = listOf("Total", "", "", "", r2(totCost)),
                weights = listOf(2.2f, 0.7f, 1.0f, 1.0f, 1.1f),
                numCols = setOf(2, 3, 4)
            )
        }

        else -> null
    }
}

private fun ReportBuildContext.buildMiscReports(): ReportDataset? {
    return when (def.id) {
        // ---------- 5. BUSINESS STATUS ----------
        "bank_statement" -> {
            val targetBankName = filter.selectedBankName.ifBlank { banks.firstOrNull()?.name ?: "" }
            val selBank = banks.find { it.name.equals(targetBankName, true) }
            if (selBank == null) {
                base(
                    kpis = listOf(ReportKpi("Total In", "₹ 0", "#15803D"), ReportKpi("Total Out", "₹ 0", "#E53935"), ReportKpi("Closing Bal", "₹ 0", "#1565C0")),
                    headers = listOf("Date", "Type", "Party / Note", "Deposit", "Withdraw", "Balance"),
                    rows = emptyList(),
                    footnote = "Add a bank account first to view statements."
                )
            } else {
                val allBankTxns = txns.sortedWith(compareBy<TxnEntity> { it.date }.thenBy { it.id })
                val afterNet = allBankTxns
                    .filter { filter.fromDate.isBlank() || it.date.isBlank() || it.date >= filter.fromDate }
                    .sumOf { calcBankImpact(it, selBank.name) }
                val liveClosing = calcBankLiveBalance(selBank, txns)
                val opBal = liveClosing - afterNet
                var run = opBal; var totIn = 0.0; var totOut = 0.0
                val rows = mutableListOf<List<String>>()
                rows.add(listOf(filter.fromDate.ifBlank { "-" }, "Opening", "Beginning Balance", if (opBal > 0) r2(opBal) else "-", if (opBal < 0) r2(-opBal) else "-", r2(opBal)))
                rangedTxns.forEach { t ->
                    val imp = calcBankImpact(t, selBank.name)
                    if (imp != 0.0) {
                        if (imp > 0) totIn += imp else totOut += -imp
                        run += imp
                        rows.add(listOf(t.date, t.type, t.partyName.ifBlank { t.type }, if (imp > 0) r2(imp) else "-", if (imp < 0) r2(-imp) else "-", r2(run)))
                    }
                }
                base(
                    title = "Bank Statement — ${selBank.name}",
                    kpis = listOf(ReportKpi("Total Deposit", rs(totIn), "#15803D"), ReportKpi("Total Withdraw", rs(totOut), "#E53935"), ReportKpi("Closing Bal", rs(run), if (run >= 0) "#1565C0" else "#E53935")),
                    headers = listOf("Date", "Type", "Party / Ref", "Deposit", "Withdraw", "Balance"),
                    rows = rows,
                    totals = listOf("Closing", "${rows.size - 1} txns", "", r2(totIn), r2(totOut), r2(run)),
                    weights = listOf(0.95f, 1.0f, 1.8f, 1.0f, 1.0f, 1.1f),
                    numCols = setOf(3, 4, 5),
                    extraFilter = "Bank: ${selBank.name}"
                )
            }
        }

        "discount_report" -> {
            val rows = mutableListOf<List<String>>()
            var totItemDisc = 0.0; var totBillDisc = 0.0
            rangedTxns.filter { it.type in listOf("Sale", "Purchase", "Payment-In", "Payment-Out") }.forEach { t ->
                val m = parseTxnMeta(t.note, "")
                val iDisc = if (t.type == "Sale" || t.type == "Purchase") safeParseLines(t.itemsJson).sumOf { it.discountAmt } else 0.0
                val bDisc = if (t.type == "Sale" || t.type == "Purchase") m.billDiscAmt else m.paymentDiscount
                if (iDisc > 0.0 || bDisc > 0.0) {
                    totItemDisc += iDisc; totBillDisc += bDisc
                    rows.add(listOf(t.date, "${t.type} #${t.no.ifBlank { "-" }}", t.partyName, r2(iDisc), r2(bDisc), r2(iDisc + bDisc)))
                }
            }
            base(
                kpis = listOf(ReportKpi("Item Disc", rs(totItemDisc), "#EA580C"), ReportKpi("Bill Disc", rs(totBillDisc), "#EA580C"), ReportKpi("Total Disc", rs(totItemDisc + totBillDisc), "#E53935")),
                headers = listOf("Date", "Voucher", "Party", "Item Disc", "Bill Disc", "Total Disc"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", r2(totItemDisc), r2(totBillDisc), r2(totItemDisc + totBillDisc)),
                weights = listOf(0.95f, 1.0f, 1.8f, 1.0f, 1.0f, 1.05f),
                numCols = setOf(3, 4, 5)
            )
        }

        // ---------- 6. TAXES ----------
        "gst_rate_report" -> {
            data class RateAcc(var outTxbl: Double = 0.0, var outTax: Double = 0.0, var inTxbl: Double = 0.0, var inTax: Double = 0.0)
            val map = sortedMapOf<Double, RateAcc>()
            var extraOutTax = 0.0; var extraInTax = 0.0
            var emptyLineDocs = 0
            rangedTxns.filter { it.type in listOf("Sale", "Purchase", "Sale Return", "Purchase Return") }.forEach { t ->
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val rawLines = safeParseLines(t.itemsJson)
                if (rawLines.isEmpty()) {
                    if (filter.gstSlabFilter == "All" || gstSlabMatches(0.0, filter.gstSlabFilter)) {
                        emptyLineDocs += 1
                        val a = map.getOrPut(0.0) { RateAcc() }
                        when (t.type) {
                            "Sale" -> a.outTxbl += bd.netTaxable
                            "Sale Return" -> a.outTxbl -= bd.netTaxable
                            "Purchase" -> a.inTxbl += bd.netTaxable
                            "Purchase Return" -> a.inTxbl -= bd.netTaxable
                        }
                    }
                    return@forEach
                }
                rawLines.forEach { l ->
                    if (!gstSlabMatches(l.gst, filter.gstSlabFilter)) return@forEach
                    val a = map.getOrPut(l.gst) { RateAcc() }
                    when (t.type) {
                        "Sale" -> { a.outTxbl += l.taxable * bd.discFactor; a.outTax += l.tax * bd.discFactor }
                        "Sale Return" -> { a.outTxbl -= l.taxable * bd.discFactor; a.outTax -= l.tax * bd.discFactor }
                        "Purchase" -> { a.inTxbl += l.taxable * bd.discFactor; a.inTax += l.tax * bd.discFactor }
                        "Purchase Return" -> { a.inTxbl -= l.taxable * bd.discFactor; a.inTax -= l.tax * bd.discFactor }
                    }
                }
                if (filter.gstSlabFilter == "All" && bd.billTaxExtra > 0.005) {
                    when (t.type) {
                        "Sale" -> extraOutTax += bd.billTaxExtra
                        "Sale Return" -> extraOutTax -= bd.billTaxExtra
                        "Purchase" -> extraInTax += bd.billTaxExtra
                        "Purchase Return" -> extraInTax -= bd.billTaxExtra
                    }
                }
            }
            val rows = map.entries.map { (r, a) ->
                listOf(AccountingEngine.formatGstPct(r), r2(a.outTxbl), r2(a.outTax), r2(a.inTxbl), r2(a.inTax), r2(a.outTax - a.inTax))
            }.toMutableList()
            if (abs(extraOutTax) > 0.005 || abs(extraInTax) > 0.005) {
                rows.add(listOf("Bill Tax", "0.00", r2(extraOutTax), "0.00", r2(extraInTax), r2(extraOutTax - extraInTax)))
            }
            val totOutTxbl = map.values.sumOf { it.outTxbl }
            val totInTxbl = map.values.sumOf { it.inTxbl }
            val totOut = map.values.sumOf { it.outTax } + extraOutTax
            val totIn = map.values.sumOf { it.inTax } + extraInTax
            val fn = buildString {
                if (abs(extraOutTax) > 0.005 || abs(extraInTax) > 0.005) append("Bill Tax row reconciles extra bill-level tax with GSTR-3B & GSTR-9. ")
                if (emptyLineDocs > 0) append("Unitemized bills ($emptyLineDocs) included under 0%.")
            }.trim()
            base(
                kpis = listOf(ReportKpi("GST Slabs", "${map.size}", "#1565C0"), ReportKpi("Output Tax", rs(totOut), "#E53935"), ReportKpi("Input ITC", rs(totIn), "#15803D")),
                headers = listOf("GST Slab", "Sale Taxable", "Output Tax", "Purch Taxable", "Input ITC", "Net Tax"),
                rows = rows,
                totals = listOf("Total", r2(totOutTxbl), r2(totOut), r2(totInTxbl), r2(totIn), r2(totOut - totIn)),
                weights = listOf(0.85f, 1.05f, 1.0f, 1.05f, 1.0f, 1.0f),
                numCols = setOf(1, 2, 3, 4, 5),
                footnote = fn
            )
        }

        "form_27eq", "tcs_receivable", "tds_payable", "tds_receivable" -> {
            val isTcs = def.id == "form_27eq" || def.id == "tcs_receivable"
            val kw = if (isTcs) "TCS" else "TDS"
            val rowsData = mutableListOf<Triple<TxnEntity, Double, Double>>()
            rangedTxns.forEach { t ->
                val m = parseTxnMeta(t.note, "")
                val matchesDir = when (def.id) {
                    "tds_payable" -> t.type in listOf("Purchase", "Purchase Return", "Expense", "Payment-Out")
                    "tds_receivable", "form_27eq" -> t.type in listOf("Sale", "Sale Return", "Payment-In")
                    "tcs_receivable" -> t.type in listOf("Sale", "Sale Return", "Purchase", "Purchase Return")
                    else -> true
                }
                if (!matchesDir) return@forEach
                val pct = if (isTcs) m.tcsPct else m.tdsPct
                val amtRaw = if (isTcs) m.tcsAmt else m.tdsAmt
                val sign = if (t.type == "Sale Return" || t.type == "Purchase Return") -1.0 else 1.0
                if (amtRaw > 0.005 || AccountingEngine.stripInternalTags(m.userNote).contains(kw, ignoreCase = true)) {
                    rowsData.add(Triple(t, pct, sign * amtRaw))
                }
            }
            val totBill = rowsData.sumOf { it.first.total }
            val totTaxAmt = rowsData.sumOf { it.third }
            base(
                kpis = listOf(
                    ReportKpi("Matched Docs", "${rowsData.size}", "#1565C0"),
                    ReportKpi("Bill Total", rs(totBill), "#0F172A"),
                    ReportKpi("$kw Amount", rs(totTaxAmt), if (isTcs) "#15803D" else "#EA580C")
                ),
                headers = listOf("Date", "Type / No", "Party", "GSTIN", "Rate %", "$kw Amt", "Bill Value"),
                rows = rowsData.map { (t, pct, amt) ->
                    listOf(
                        t.date,
                        "${t.type} #${t.no.ifBlank { "-" }}",
                        t.partyName,
                        partyGstinOf(t).ifBlank { "-" },
                        if (pct > 0.0) "%.2f%%".format(pct) else "-",
                        r2(amt),
                        r2(t.total)
                    )
                },
                totals = listOf("Total", "${rowsData.size}", "", "", "", r2(totTaxAmt), r2(totBill)),
                weights = listOf(0.9f, 1.05f, 1.45f, 1.15f, 0.7f, 0.9f, 0.95f),
                numCols = setOf(5, 6),
                footnote = "Reflects actual $kw collected/deducted on invoices (plus any bill mentioning '$kw' in Note)."
            )
        }

        // ---------- 7. EXPENSE REPORTS ----------
        "expense_txn" -> {
            val exps = rangedTxns.filter { (it.type == "Expense" && !it.partyName.startsWith("Cash Adjust") && !it.partyName.startsWith("Bank Adjust") && !AccountingEngine.isLegacyLoanEmiExpense(it)) || (it.type == "Loan EMI" && AccountingEngine.parseLoanEmiSplit(it).interest > 0.01) }
            val tot = exps.sumOf { if (it.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(it).interest else it.total }
            val cashSpent = exps.sumOf { t ->
                val expAmt = if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total
                when (t.payMode) {
                    "Cash" -> expAmt
                    "Split" -> {
                        val spCash = AccountingEngine.parseSplitPayment(t.note)?.cashAmt ?: 0.0
                        if (t.type == "Loan EMI" && t.total > 0.005) spCash * (expAmt / t.total) else spCash
                    }
                    else -> 0.0
                }
            }
            base(
                kpis = listOf(ReportKpi("Expenses", "${exps.size}", "#1565C0"), ReportKpi("Total Spent", rs(tot), "#E53935"), ReportKpi("Cash Spent", rs(cashSpent), "#EA580C")),
                headers = listOf("Date", "Category / Title", "Mode", "Bank", "Note", "Amount"),
                rows = exps.map { t ->
                    val dispBank = if (t.payMode == "Split") {
                        AccountingEngine.parseSplitPayment(t.note)?.bankName.orEmpty().ifBlank { t.bankName.ifBlank { "-" } }
                    } else t.bankName.ifBlank { "-" }
                    listOf(t.date, if (t.type == "Loan EMI") "Loan Interest" else extractExpenseCategory(t), AccountingEngine.formatPayModeDisplay(t, "₹", includeBankName = false), dispBank, AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote).ifBlank { "-" }, r2(if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total))
                },
                totals = listOf("Total", "${exps.size} entries", "", "", "", r2(tot)),
                weights = listOf(0.95f, 1.6f, 0.85f, 1.0f, 1.3f, 1.0f),
                numCols = setOf(5)
            )
        }

        "expense_category" -> {
            val exps = rangedTxns.filter { (it.type == "Expense" && !it.partyName.startsWith("Cash Adjust") && !it.partyName.startsWith("Bank Adjust") && !AccountingEngine.isLegacyLoanEmiExpense(it)) || (it.type == "Loan EMI" && AccountingEngine.parseLoanEmiSplit(it).interest > 0.01) }
            val map = linkedMapOf<String, Pair<Int, Double>>()
            exps.forEach { t ->
                val cat = extractExpenseCategory(t)
                val c = map[cat] ?: (0 to 0.0)
                map[cat] = (c.first + 1) to (c.second + if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total)
            }
            val tot = map.values.sumOf { it.second }
            base(
                kpis = listOf(ReportKpi("Categories", "${map.size}", "#1565C0"), ReportKpi("Total Spent", rs(tot), "#E53935")),
                headers = listOf("Expense Category", "Entries", "Total Amount", "Share %"),
                rows = map.entries.sortedByDescending { it.value.second }.map { (k, v) ->
                    val share = if (tot > 0) v.second / tot * 100.0 else 0.0
                    listOf(k, "${v.first}", r2(v.second), "%.1f%%".format(share))
                },
                totals = listOf("Total", "${exps.size}", r2(tot), "100%"),
                weights = listOf(2.4f, 0.8f, 1.2f, 0.9f),
                numCols = setOf(1, 2)
            )
        }

        "expense_item" -> {
            val exps = rangedTxns.filter { (it.type == "Expense" && !it.partyName.startsWith("Cash Adjust") && !it.partyName.startsWith("Bank Adjust") && !AccountingEngine.isLegacyLoanEmiExpense(it)) || (it.type == "Loan EMI" && AccountingEngine.parseLoanEmiSplit(it).interest > 0.01) }
            val map = linkedMapOf<String, Pair<Int, Double>>()
            exps.forEach { t ->
                val nm = AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote).ifBlank { t.partyName.ifBlank { "Misc Expense" } }
                val c = map[nm] ?: (0 to 0.0)
                map[nm] = (c.first + 1) to (c.second + if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total)
            }
            val tot = map.values.sumOf { it.second }
            base(
                kpis = listOf(ReportKpi("Expense Items", "${map.size}", "#1565C0"), ReportKpi("Total Spent", rs(tot), "#E53935")),
                headers = listOf("Expense Item / Detail", "Count", "Amount"),
                rows = map.entries.sortedByDescending { it.value.second }.map { (k, v) -> listOf(k, "${v.first}", r2(v.second)) },
                totals = listOf("Total", "${exps.size}", r2(tot)),
                weights = listOf(2.5f, 0.8f, 1.2f),
                numCols = setOf(1, 2)
            )
        }

        // ---------- 8. SALE / PURCHASE ORDER REPORTS ----------
        "order_txn" -> {
            val orders = rangedTxns.filter { it.type == "Sale Order" || it.type == "Purchase Order" || it.type == "Quotation" || it.type == "Proforma Invoice" }
            val sAmt = orders.filter { it.type == "Sale Order" }.sumOf { it.total }
            val pAmt = orders.filter { it.type == "Purchase Order" }.sumOf { it.total }
            base(
                kpis = listOf(ReportKpi("Orders/Quotes", "${orders.size}", "#1565C0"), ReportKpi("Sale Orders", rs(sAmt), "#15803D"), ReportKpi("Purch Orders", rs(pAmt), "#EA580C")),
                headers = listOf("Date", "Order Type", "No", "Party", "Due Date", "Total"),
                rows = orders.map { t -> listOf(t.date, t.type, t.no.ifBlank { "-" }, t.partyName, t.dueDate.ifBlank { "-" }, r2(t.total)) },
                totals = listOf("Total", "${orders.size}", "", "", "", r2(orders.sumOf { it.total })),
                weights = listOf(0.95f, 1.2f, 0.7f, 1.8f, 0.95f, 1.0f),
                numCols = setOf(5)
            )
        }

        "order_item" -> {
            val orders = rangedTxns.filter { it.type == "Sale Order" || it.type == "Purchase Order" || it.type == "Quotation" || it.type == "Proforma Invoice" }
            val map = linkedMapOf<String, Triple<Double, Double, Double>>() // Item -> (SO Qty, PO Qty, Value)
            orders.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val c = map[l.name] ?: Triple(0.0, 0.0, 0.0)
                    when (t.type) {
                        "Sale Order", "Quotation", "Proforma Invoice" -> map[l.name] = Triple(c.first + l.qty, c.second, c.third + l.total)
                        "Purchase Order" -> map[l.name] = Triple(c.first, c.second + l.qty, c.third + l.total)
                    }
                }
            }
            base(
                kpis = listOf(ReportKpi("Unique Items", "${map.size}", "#1565C0"), ReportKpi("SO/Quote Qty", r0(map.values.sumOf { it.first }), "#15803D"), ReportKpi("PO Qty", r0(map.values.sumOf { it.second }), "#EA580C")),
                headers = listOf("Item Name", "SO/Quote Qty", "PO Qty", "Total Value"),
                rows = map.entries.map { (k, v) -> listOf(k, r0(v.first), r0(v.second), r2(v.third)) },
                totals = listOf("Total", r0(map.values.sumOf { it.first }), r0(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(2.2f, 1.0f, 0.9f, 1.1f),
                numCols = setOf(1, 2, 3)
            )
        }

        // ---------- 9. LOAN REPORTS ----------
        "loan_statement" -> {
            val selLoan = filter.selectedLoanId?.let { id -> loans.find { it.id == id } }
            val targetLoans = if (selLoan != null) listOf(selLoan) else loans
            val totPrincipal = targetLoans.sumOf { it.principal }
            val totBal = targetLoans.sumOf { it.balance }
            val loanTxns = rangedTxns.filter { t ->
                val isLoanRow = t.type == "Loan EMI" || t.type == "Loan Receipt" || AccountingEngine.isLegacyLoanEmiExpense(t)
                if (!isLoanRow) false
                else if (selLoan == null) true
                else AccountingEngine.matchesLoanStatementTxn(t, selLoan)
            }
            val emiTxns = loanTxns.filter { AccountingEngine.isLoanEmiTxn(it) }
            val disbursedCount = loanTxns.count { it.type == "Loan Receipt" }
            val totEmi = emiTxns.sumOf { it.total }
            val rows = mutableListOf<List<String>>()
            targetLoans.forEach { l ->
                rows.add(listOf(l.date.ifBlank { "-" }, "Loan A/C", "${l.title} (${l.lender})", "%.1f%%".format(l.rate), r2(l.principal), r2(l.balance)))
            }
            loanTxns.forEach { t ->
                val tag = if (t.type == "Loan Receipt") "Disbursed" else "EMI (P+I)"
                val detail = if (t.type == "Loan EMI") {
                    val sp = AccountingEngine.parseLoanEmiSplit(t)
                    "${t.partyName} [P:${r0(sp.principal)} I:${r0(sp.interest)}]"
                } else t.partyName
                rows.add(listOf(t.date, tag, detail, AccountingEngine.formatPayModeDisplay(t, "₹"), r2(t.total), "-"))
            }
            val countSummary = if (disbursedCount > 0) "${emiTxns.size} EMIs, $disbursedCount disb." else "${emiTxns.size} EMIs"
            base(
                title = if (selLoan != null) "Loan Statement — ${selLoan.title}" else "Loan Statement",
                kpis = listOf(ReportKpi("Principal", rs(totPrincipal), "#1565C0"), ReportKpi("EMI Paid", rs(totEmi), "#15803D"), ReportKpi("Balance Due", rs(totBal), "#E53935")),
                headers = listOf("Date", "Entry", "Loan / Lender", "Rate/Mode", "Amount", "Balance"),
                rows = rows,
                totals = listOf("Summary", "${targetLoans.size} loans", countSummary, "", r2(totEmi), r2(totBal)),
                weights = listOf(0.95f, 0.9f, 1.9f, 0.85f, 1.0f, 1.0f),
                numCols = setOf(4, 5),
                extraFilter = if (selLoan != null) "Loan: ${selLoan.title}" else ""
            )
        }
        else -> null
    }
}

fun buildGstr1ExcelSheets(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    filter: ReportFilterState
): List<Pair<String, ReportDataset>> {
    val specs = listOf(
        "B2B" to "gstr1_b2b",
        "B2C" to "gstr1_b2c",
        "CDNR" to "gstr1_cdnr",
        "HSN" to "sale_summary_hsn"
    )
    return specs.mapNotNull { (tabName, repId) ->
        val def = ALL_REPORT_DEFS.find { it.id == repId } ?: return@mapNotNull null
        tabName to buildReportDataset(
            def = def,
            firm = firm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            filter = filter
        )
    }
}

fun buildGstr2ExcelSheets(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    filter: ReportFilterState
): List<Pair<String, ReportDataset>> {
    val specs = listOf(
        "GSTR-2" to "gstr_2",
        "GSTR-3B" to "gstr_3b",
        "GST-Rates" to "gst_rate_report"
    )
    return specs.mapNotNull { (tabName, repId) ->
        val def = ALL_REPORT_DEFS.find { it.id == repId } ?: return@mapNotNull null
        tabName to buildReportDataset(
            def = def,
            firm = firm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            filter = filter
        )
    }
}
