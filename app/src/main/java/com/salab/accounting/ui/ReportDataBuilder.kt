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

internal fun safeParseLines(itemsJson: String): List<BillLine> {
    if (itemsJson.isBlank() || itemsJson == "[]") return emptyList()
    return try {
        gsonInstance.fromJson<List<BillLine>>(itemsJson, billLineListType) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun r2(v: Double): String = "%.2f".format(Locale.US, v)
internal fun r0(v: Double): String = "%.0f".format(Locale.US, v)
internal fun rs(v: Double): String = "₹ %.0f".format(Locale.US, v)
private fun rs2(v: Double): String = "₹ %.2f".format(Locale.US, v)

private fun formatFreeLineTag(l: BillLine): String {
    if (l.freeQty <= 0.0) return ""
    val qStr = if (l.freeQty % 1.0 == 0.0) "%.0f".format(Locale.US, l.freeQty)
    else "%.2f".format(Locale.US, l.freeQty).trimEnd('0').trimEnd('.')
    val fVar = l.freeVariantName?.trim().orEmpty()
    return if (fVar.isNotBlank()) "$qStr ($fVar)" else qStr
}

internal fun txnFreeSummaryLabel(t: TxnEntity): String {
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

internal fun inRange(date: String, from: String, to: String): Boolean {
    if (from.isNotBlank() && date.isNotBlank() && date < from) return false
    if (to.isNotBlank() && date.isNotBlank() && date > to) return false
    return true
}

internal fun itemCategoryOf(itm: ItemEntity?): String {
    if (itm == null) return "Uncategorized"
    val hsnGroup = itm.hsn.trim().take(4)
    return when {
        itm.type.equals("Service", ignoreCase = true) -> "Services"
        hsnGroup.isNotBlank() -> "HSN $hsnGroup"
        else -> itm.unit.ifBlank { "General" }
    }
}

internal fun itemCostRate(itm: ItemEntity?): Double {
    if (itm == null) return 0.0
    return if (itm.purchRate > 0.0) itm.purchRate else itm.saleRate
}

internal fun estimateTxnProfit(t: TxnEntity, itemsById: Map<Long, ItemEntity>): Double {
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

internal fun partyDebitCreditOf(t: TxnEntity, partyId: Long = 0L, partyName: String = ""): Pair<Double, Double> =
    AccountingEngine.partyDebitCreditOf(t, partyId, partyName)

internal fun gstSlabMatches(gstPct: Double, filter: String): Boolean {
    if (filter == "All") return true
    val target = AccountingEngine.parseFiniteDoubleOrNull(filter.removeSuffix("%")) ?: return true
    return abs(gstPct - target) < 0.05
}

internal fun extractExpenseCategory(t: TxnEntity): String {
    val meta = parseTxnMeta(t.note, "")
    val base = t.partyName.ifBlank { AccountingEngine.stripInternalTags(meta.userNote) }.trim()
    return when {
        base.startsWith("Loan EMI:", ignoreCase = true) -> "Loan EMI"
        base.contains(":") -> base.substringBefore(":").trim().ifBlank { "General Expense" }
        base.isNotBlank() -> base.take(26)
        else -> "General Expense"
    }
}


internal class ReportBuildContext(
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

