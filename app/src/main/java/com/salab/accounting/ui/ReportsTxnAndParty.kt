package com.salab.accounting.ui

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

internal fun ReportBuildContext.buildTxnReports(): ReportDataset? {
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

internal fun ReportBuildContext.buildPartyReports(): ReportDataset? {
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

